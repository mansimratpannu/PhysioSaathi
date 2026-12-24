@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.CaregiverLinks
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.DoctorPlanSync
import com.physiosaathi.sync.FoundPatient
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.LinkedViewer
import com.physiosaathi.sync.ShareId
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.inMemoryDatabase
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A doctor asking to add a patient by email address or ID, and the patient's answer, from both phones. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LinkRequestTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val dao = MemoryAccountDao()
    private val server = ScriptedCaregiverServer()
    private val repo = CaregiverRepository(
        settings = settings,
        cache = ScriptedCaregiverCache(),
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )
    private val made = mutableListOf<ViewModel>()
    private val now = System.currentTimeMillis()

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun request(sent: Long = now, declined: Long? = null, uid: String = "patient-uid") = LinkRequest(
        doctorUid = "doctor-uid",
        doctorShareId = "DR-2222-2222",
        doctorName = "Dr Rao",
        doctorEmail = "rao@example.com",
        patientUid = uid,
        patientShareId = ShareId.EXAMPLE,
        sentAtMillis = sent,
        declinedAtMillis = declined,
    )

    private suspend fun TestScope.doctor(role: LinkRole = LinkRole.DOCTOR): CaregiverViewModel {
        settings.setCaregiverSession("rao@example.com", "enc:server-token")
        return CaregiverViewModel(repo, FakeGoogleAccounts(context), role).also {
            made += it
            advanceUntilIdle()
        }
    }

    private suspend fun TestScope.patient(): FamilyViewModel {
        dao.put(accountRow())
        settings.setCloudConnected(true)
        server.session = "stored-token"
        val accounts = AccountRepository(dao, settings, cloud = { server })
        return FamilyViewModel(repo, accounts, FakeGoogleAccounts(context)).also {
            made += it
            advanceUntilIdle()
        }
    }

    // ----- the doctor's phone ---------------------------------------------------------------

    @Test
    fun `a patient is found by email address, and asked only when the doctor says so`() =
        runTest(main.dispatcher.scheduler) {
            val vm = doctor()
            vm.setPatientQuery("Mansi@Example.com")
            vm.sendRequest()
            vm.findPatient()
            advanceUntilIdle()

            assertEquals(FoundPatient(ShareId.EXAMPLE, "mansi@example.com"), vm.state.value.found)
            assertTrue("only looked up so far", server.calls.none { it.startsWith("sendRequest") })

            vm.sendRequest()
            advanceUntilIdle()
            assertTrue(server.calls.contains("sendRequest:${ShareId.EXAMPLE}:mansi@example.com"))
            assertNull(vm.state.value.found)
            assertEquals("mansi@example.com", vm.state.value.noticeEmail)
        }

    @Test
    fun `whoever was found goes away when something else is typed`() = runTest(main.dispatcher.scheduler) {
        val vm = doctor()
        vm.setPatientQuery("mansi@example.com")
        vm.findPatient()
        advanceUntilIdle()
        vm.setPatientQuery("ravi@example.com")
        assertNull(vm.state.value.found)

        // And an answer that comes after the box has changed is not shown as the answer to it.
        vm.findPatient()
        vm.setPatientQuery("asha@example.com")
        advanceUntilIdle()
        assertNull(vm.state.value.found)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `an email address nobody can be found by says so and stays in the box`() =
        runTest(main.dispatcher.scheduler) {
            val vm = doctor()
            server.findAnswer = ApiResult.Failed(SyncErrorKind.PATIENT_EMAIL_NOT_FOUND)
            vm.setPatientQuery("nobody@example.com")
            vm.findPatient()
            advanceUntilIdle()

            assertEquals(SyncErrorKind.PATIENT_EMAIL_NOT_FOUND, vm.state.value.error)
            assertNull(vm.state.value.found)
            assertEquals("nobody@example.com", vm.state.value.patientQuery)
            assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
        }

    @Test
    fun `sending a request clears the box and shows it waiting`() = runTest(main.dispatcher.scheduler) {
        server.shareIdAnswer = ApiResult.Ok("DR-2222-2222")
        val vm = doctor()
        assertEquals("DR-2222-2222", vm.state.value.shareId)

        server.sentRequestsAnswer = ApiResult.Ok(listOf(request()))
        vm.setPatientQuery("pt7k4m2qxx")
        vm.findPatient()
        advanceUntilIdle()
        vm.sendRequest()
        advanceUntilIdle()

        val s = vm.state.value
        assertTrue(server.calls.contains("sendRequest:${ShareId.EXAMPLE}:null"))
        assertEquals("", s.patientQuery)
        assertEquals(R.string.doctor_request_sent, s.notice)
        assertEquals(1, s.requestsWaiting)
        assertFalse(s.busy)
    }

    @Test
    fun `a mistyped ID is caught on the phone and stays in the box`() = runTest(main.dispatcher.scheduler) {
        val vm = doctor()
        vm.setPatientQuery("PT-7K4M-2QXY")
        vm.findPatient()
        advanceUntilIdle()

        assertTrue(vm.state.value.patientQueryInvalid)
        assertEquals("PT-7K4M-2QXY", vm.state.value.patientQuery)
        assertTrue(server.calls.none { it.startsWith("findPatient") })

        vm.setPatientQuery("PT-7K4M-2QX")
        assertFalse(vm.state.value.patientQueryInvalid)
    }

    @Test
    fun `a refused request says why and leaves the doctor signed in`() = runTest(main.dispatcher.scheduler) {
        val vm = doctor()
        listOf(
            SyncErrorKind.SHARE_ID_NOT_FOUND, SyncErrorKind.REQUEST_WAITING,
            SyncErrorKind.REQUEST_DECLINED, SyncErrorKind.REQUEST_TOO_SOON,
            SyncErrorKind.EMAIL_NOT_VERIFIED, SyncErrorKind.VERIFY_EMAIL_NOT_SENT,
        ).forEach { kind ->
            server.sendAnswer = ApiResult.Failed(kind)
            vm.setPatientQuery(ShareId.EXAMPLE)
            vm.findPatient()
            advanceUntilIdle()
            vm.sendRequest()
            advanceUntilIdle()
            assertEquals(kind, vm.state.value.error)
            assertEquals(CaregiverPhase.DASHBOARD, vm.state.value.phase)
            assertEquals(ShareId.EXAMPLE, vm.state.value.patientQuery)
        }
    }

    @Test
    fun `an accepted request turns into a patient on the list`() = runTest(main.dispatcher.scheduler) {
        server.sentRequestsAnswer = ApiResult.Ok(listOf(request()))
        val vm = doctor()
        assertEquals(1, vm.state.value.requestsWaiting)

        server.sentRequestsAnswer = ApiResult.Ok(emptyList())
        server.patientsAnswer = ApiResult.Ok(
            listOf(
                LinkedPatient("old@example.com", 1),
                LinkedPatient("mansi@example.com", 2, role = LinkRole.DOCTOR, name = "Mansi", shareId = ShareId.EXAMPLE),
            ),
        )
        vm.refresh()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf("old@example.com", "mansi@example.com"), s.patients.map { it.email })
        assertNull("the doctor opens whom they want", s.selectedEmail)
        assertEquals(R.string.doctor_request_accepted, s.notice)
        assertEquals("Mansi", s.noticeEmail)
        assertEquals(0, s.requestsWaiting)

        vm.refresh()
        advanceUntilIdle()
        assertNull("said once", vm.state.value.notice)
    }

    @Test
    fun `an old no is not kept on the list`() = runTest(main.dispatcher.scheduler) {
        val day = 24L * 60 * 60 * 1000
        server.sentRequestsAnswer = ApiResult.Ok(
            listOf(
                request(declined = now - day, uid = "yesterday"),
                request(declined = now - 8 * day, uid = "last-week"),
                request(sent = now - 30 * day, uid = "still-waiting"),
            ),
        )
        val s = doctor().state.value
        assertEquals(listOf("yesterday", "still-waiting"), s.requests.map { it.patientUid })
        assertEquals(1, s.requestsWaiting)
    }

    @Test
    fun `taking back a request the patient has just accepted shows the patient`() =
        runTest(main.dispatcher.scheduler) {
            server.sentRequestsAnswer = ApiResult.Ok(listOf(request()))
            val vm = doctor()
            server.withdrawAnswer = ApiResult.Failed(SyncErrorKind.REQUEST_GONE)
            server.sentRequestsAnswer = ApiResult.Ok(emptyList())
            server.patientsAnswer = ApiResult.Ok(
                listOf(LinkedPatient("mansi@example.com", 2, name = "Mansi", shareId = ShareId.EXAMPLE)),
            )
            vm.withdrawRequest(request())
            advanceUntilIdle()

            assertEquals(R.string.doctor_request_accepted, vm.state.value.notice)
            assertNull(vm.state.value.error)
            assertFalse(vm.state.value.busy)
        }

    @Test
    fun `a family member has no ID and no requests`() = runTest(main.dispatcher.scheduler) {
        val vm = doctor(LinkRole.CAREGIVER)
        assertNull(vm.state.value.shareId)
        assertTrue(server.calls.none { it.startsWith("shareId") || it.startsWith("sentRequests") })
    }

    // ----- the patient's phone --------------------------------------------------------------

    @Test
    fun `accepting removes the request and shows the doctor as linked`() = runTest(main.dispatcher.scheduler) {
        server.shareIdAnswer = ApiResult.Ok(ShareId.EXAMPLE)
        server.waitingAnswer = ApiResult.Ok(listOf(request()))
        val vm = patient()
        assertEquals(ShareId.EXAMPLE, vm.state.value.shareId)
        assertEquals(listOf("Dr Rao"), vm.state.value.requests.map { it.doctorName })

        server.linksAnswer = ApiResult.Ok(
            CaregiverLinks(links = listOf(LinkedViewer("rao@example.com", now, LinkRole.DOCTOR, "Dr Rao", "DR-2222-2222"))),
        )
        vm.acceptRequest(context, request())
        advanceUntilIdle()

        val s = vm.state.value
        assertTrue(server.calls.contains("acceptRequest:doctor-uid"))
        assertTrue(s.requests.isEmpty())
        assertEquals(R.string.request_accepted, s.notice)
        assertEquals(listOf("Dr Rao"), s.links?.links?.map { it.name })
    }

    @Test
    fun `declining removes the request and links nobody`() = runTest(main.dispatcher.scheduler) {
        server.waitingAnswer = ApiResult.Ok(listOf(request()))
        val vm = patient()
        vm.declineRequest(context, request())
        advanceUntilIdle()

        assertTrue(server.calls.contains("declineRequest:doctor-uid"))
        assertTrue(server.calls.none { it.startsWith("acceptRequest") })
        assertTrue(vm.state.value.requests.isEmpty())
        assertEquals(R.string.request_declined, vm.state.value.notice)
    }

    @Test
    fun `accepting a request the doctor took back says so, and a lost connection keeps it`() =
        runTest(main.dispatcher.scheduler) {
            server.waitingAnswer = ApiResult.Ok(listOf(request()))
            val vm = patient()

            server.acceptRequestAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
            vm.acceptRequest(context, request())
            advanceUntilIdle()
            assertEquals(1, vm.state.value.requests.size)
            assertEquals(SyncErrorKind.OFFLINE, vm.state.value.error)

            server.acceptRequestAnswer = ApiResult.Failed(SyncErrorKind.REQUEST_GONE)
            vm.acceptRequest(context, request())
            advanceUntilIdle()
            assertTrue(vm.state.value.requests.isEmpty())
            assertEquals(R.string.err_request_gone, vm.state.value.notice)
        }

    @Test
    fun `Home counts what is waiting, and looks again when it comes back`() = runTest(main.dispatcher.scheduler) {
        settings.setCloudConnected(true)
        server.session = "stored-token"
        val sync = DoctorPlanSync(repo, PlanRepository(database), settings)
        val vm = HomeNoticesViewModel(repo, sync).also { made += it }
        vm.check()
        advanceUntilIdle()
        assertEquals(0, vm.requests.value)

        server.waitingAnswer = ApiResult.Ok(listOf(request()))
        vm.check()
        advanceUntilIdle()
        assertEquals(1, vm.requests.value)

        server.waitingAnswer = ApiResult.Ok(emptyList())
        vm.check()
        advanceUntilIdle()
        assertEquals(0, vm.requests.value)
        assertEquals("the plan is looked for each time too", 3, server.calls.count { it == "ownPlan" })
        assertEquals("a doctor can find them by email", 1, server.calls.count { it.startsWith("listEmail") })
    }

    @Test
    fun `Home asks the cloud nothing while nobody is logged in`() = runTest(main.dispatcher.scheduler) {
        val vm = HomeNoticesViewModel(repo, DoctorPlanSync(repo, PlanRepository(database), settings)).also { made += it }
        vm.check()
        advanceUntilIdle()
        assertTrue(server.calls.isEmpty())
    }
}
