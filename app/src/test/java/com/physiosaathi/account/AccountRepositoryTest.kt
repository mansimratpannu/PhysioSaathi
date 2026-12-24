package com.physiosaathi.account

import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.ServerCredential
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logging in and signing up: when an entry is made in Firestore, and who is let in as what. */
class AccountRepositoryTest {

    private val patients = FakeBackupServer()
    private val doctors = FakeBackupServer()
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val accounts = AccountRepository(
        dao, settings, cloud = { if (it == AccountRole.PATIENT) patients else doctors },
    )
    private val password = ServerCredential.Password("mansi@example.com", "chardikala7")

    private suspend fun enter(
        role: AccountRole = AccountRole.PATIENT,
        name: String = "",
        createAccount: Boolean = false,
        email: String = "mansi@example.com",
    ) = accounts.enter(role, password, email, name, createAccount)

    private fun entries(server: FakeBackupServer) = server.calls.filter { it.startsWith("entry") }

    @Test
    fun `a new account gets its entry in Firestore`() = runTest {
        val result = enter(name = " Mansi ", createAccount = true, email = " Mansi@Example.com ")

        assertEquals(
            EnterResult.Entered("server-token", AccountRole.PATIENT, "mansi@example.com", "Mansi", null),
            result,
        )
        assertEquals(listOf("entry:server-token:PATIENT:Mansi"), entries(patients))
    }

    @Test
    fun `everybody who logs in has their ID made, and is let in even if that fails`() = runTest {
        patients.shareIdAnswer = ApiResult.Failed(SyncErrorKind.SERVER_PROBLEM)
        assertTrue(enter(name = "Mansi", createAccount = true) is EnterResult.Entered)
        assertTrue(enter() is EnterResult.Entered)
        assertEquals(listOf("server-token", "server-token"), patients.shareIdAsks)

        patients.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)
        enter()
        assertEquals("not for somebody who was refused", 2, patients.shareIdAsks.size)
    }

    @Test
    fun `an account that already has an entry just logs in`() = runTest {
        patients.entries["server-token"] = AccountEntry(AccountRole.PATIENT, "Mansi")

        assertEquals("Mansi", (enter() as EnterResult.Entered).name)
        assertTrue("nothing is written", entries(patients).isEmpty())
    }

    @Test
    fun `signing up with an email that has an account logs in to it when the password is right`() = runTest {
        patients.registerAnswer = ApiResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER)
        patients.entries["server-token"] = AccountEntry(AccountRole.PATIENT, "Mansi")

        assertTrue(enter(name = "Someone", createAccount = true) is EnterResult.Entered)
        assertTrue(entries(patients).isEmpty())
    }

    @Test
    fun `signing up with a taken email and the wrong password says the account exists`() = runTest {
        patients.registerAnswer = ApiResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER)
        patients.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(EnterResult.Failed(SyncErrorKind.ACCOUNT_EXISTS_ON_SERVER), enter(createAccount = true))
    }

    @Test
    fun `logging in never makes an account`() = runTest {
        patients.passwordAnswer = ApiResult.Failed(SyncErrorKind.SIGN_IN_REFUSED)

        assertEquals(EnterResult.Failed(SyncErrorKind.SIGN_IN_REFUSED), enter())
        assertTrue(patients.calls.none { it.startsWith("register") })
    }

    @Test
    fun `a doctor's account is not let in as a patient, and is signed out again`() = runTest {
        patients.entries["server-token"] = AccountEntry(AccountRole.DOCTOR, "Dr Singh")

        assertEquals(EnterResult.WrongRole(AccountRole.DOCTOR), enter())
        assertNull(patients.session)
        assertEquals("the entry is left alone", AccountRole.DOCTOR, patients.entries["server-token"]?.role)
    }

    @Test
    fun `a doctor uses the doctors' sign-in, not the patient's`() = runTest {
        assertTrue(enter(AccountRole.DOCTOR, name = "Dr Singh", createAccount = true) is EnterResult.Entered)
        assertEquals(listOf("entry:server-token:DOCTOR:Dr Singh"), entries(doctors))
        assertTrue(patients.calls.isEmpty())
    }

    @Test
    fun `an account from before roles, or a family member's, takes the role chosen`() = runTest {
        for (before in listOf(null, AccountRole.FAMILY)) {
            patients.entries["server-token"] = AccountEntry(before, "Mansi")
            assertTrue(enter() is EnterResult.Entered)
            assertEquals(AccountEntry(AccountRole.PATIENT, "Mansi"), patients.entries["server-token"])
        }
    }

    @Test
    fun `without its entry an account is not let in, and no sign-in is left behind`() = runTest {
        patients.saveEntryAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(EnterResult.Failed(SyncErrorKind.OFFLINE), enter(createAccount = true))
        assertNull(patients.session)

        patients.entryAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        assertEquals(EnterResult.Failed(SyncErrorKind.OFFLINE), enter())
        assertNull(patients.session)
    }

    @Test
    fun `the login page is skipped only while Firebase still holds the sign-in`() = runTest {
        assertNull(accounts.session())
        accounts.open(AccountRole.PATIENT)
        assertNull("a phone from before Firebase was the login", accounts.session())

        patients.session = "uid-1"
        assertEquals(AccountRole.PATIENT, accounts.session())
        assertEquals("uid-1", settings.ownerUid())

        patients.session = "uid-2"
        assertNull("somebody else's records", accounts.session())

        accounts.signOut()
        patients.session = "uid-1"
        assertNull(accounts.session())
    }

    @Test
    fun `the phone's records stay with the person they belong to`() = runTest {
        val me = enter() as EnterResult.Entered
        assertNull("an empty phone is anybody's", accounts.otherOwner(me))

        dao.put(accountRow())
        assertNull("made on this phone before accounts were online", accounts.otherOwner(me))
        dao.put(accountRow(email = "bibi@example.com"))
        assertEquals("bibi@example.com", accounts.otherOwner(me))

        accounts.claimPhone(me)
        assertNull(accounts.otherOwner(me))
        assertEquals("mansi@example.com", accounts.otherOwner(me.copy(uid = "uid-2")))
    }

    @Test
    fun `after the account is deleted the records still are not anybody's to take`() = runTest {
        val me = enter() as EnterResult.Entered
        accounts.claimPhone(me)
        accounts.open(AccountRole.PATIENT)
        accounts.forgetOwner()

        assertFalse(settings.isSignedIn())
        assertNull("the same email picks them up", accounts.otherOwner(me.copy(uid = "uid-new")))
        assertEquals(
            "mansi@example.com",
            accounts.otherOwner(me.copy(uid = "uid-2", email = "bibi@example.com")),
        )
    }

    @Test
    fun `changing the password is checked here first and decided by Firebase`() = runTest {
        assertEquals(
            PasswordResult.Failed(SyncErrorKind.SIGNED_OUT),
            accounts.changePassword("chardikala7", "chardikala8", "chardikala8"),
        )
        patients.session = "server-token"
        assertTrue(accounts.changePassword("chardikala7", "abc", "abd") is PasswordResult.Invalid)
        assertTrue(patients.calls.isEmpty())

        assertEquals(PasswordResult.Changed, accounts.changePassword("chardikala7", "chardikala8", "chardikala8"))
        assertEquals(listOf("password:chardikala7:chardikala8"), patients.calls)
    }
}
