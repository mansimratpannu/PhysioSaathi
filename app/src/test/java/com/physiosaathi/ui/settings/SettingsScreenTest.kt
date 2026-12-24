package com.physiosaathi.ui.settings

import android.app.Application
import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.GoogleSignInResult
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.BackupServer
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.sync.SyncRepository
import com.physiosaathi.testing.FakeBackupServer
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.testing.googleIdentity
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.theme.PhysioTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The main Settings page as a patient uses it: what [SettingsBackupViewModelTest] cannot see. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class SettingsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val server = FakeBackupServer(session = "server-token")
    private val made = mutableListOf<SettingsViewModel>()
    private val connection = CompletableDeferred<Unit>()
    private val saving = CompletableDeferred<Unit>()
    private var timesLeft = 0
    private lateinit var back: OnBackPressedDispatcher

    /** Raised to replace the page with a new one, as turning the phone round does. */
    private var page by mutableIntStateOf(0)

    /** The page that asked for the login page, each time one did. */
    private val signedOutFrom = mutableListOf<Int>()

    /** A connection too slow to finish the last save until [connection] is completed. */
    private val slowServer = object : BackupServer by server {
        override suspend fun upload(token: String, snapshot: JSONObject): ApiResult<Long> {
            saving.complete(Unit)
            connection.await()
            return server.upload(token, snapshot)
        }
    }

    private val logOut
        get() = rule.onNode(hasText(context.getString(R.string.auth_sign_out)) and hasClickAction())

    /** What a ViewModel does after a save is queued for the main thread, and runs only when that is idled. */
    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(10_000) {
        rule.waitForIdle()
        condition()
    }

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    /** Opens the page for a signed-in patient with one exercise in their plan. */
    private fun show(online: BackupServer = server, section: SettingsSection? = null) {
        runBlocking {
            settings.setOwnerUid("server-token")
            settings.setSession(AccountRole.PATIENT)
            database.planDao().insertExercise(
                PlanExerciseEntity(exerciseId = "mini_squat", side = Side.LEFT, sets = 3, repsPerSet = 12, timesPerDay = 2, startDay = 20_000),
            )
        }
        val viewModel = SettingsViewModel(
            context,
            settings,
            database,
            AccountRepository(MemoryAccountDao(accountRow(googleSubject = "g-mansi")), settings, cloud = { online }),
            SyncRepository(database.backupDao(), settings, apiFactory = { online }),
            FakeGoogleAccounts(context, results = List(2) { GoogleSignInResult.Ok(googleIdentity()) }),
        ).also { made += it }
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            BackHandler { timesLeft++ }
            PhysioTheme(animationsOn = false) {
                key(page) {
                    val shown = page
                    if (section == null) SettingsScreen(
                        onBack = {}, onOpen = {}, onDataCleared = {},
                        onSignedOut = { signedOutFrom += shown },
                        viewModel = viewModel,
                    )
                    else SettingsDetailScreen(
                        section, onBack = {},
                        onSignedOut = { signedOutFrom += shown },
                        viewModel = viewModel,
                    )
                }
            }
        }
    }

    @Test
    fun `logging out ends the login, leaves the page once and keeps the plan`() {
        show()
        logOut.performScrollTo().performClick()

        waitFor { signedOutFrom.isNotEmpty() }
        rule.waitForIdle()
        assertEquals(listOf(0), signedOutFrom)
        assertNull(server.session)
        assertFalse(runBlocking { settings.isSignedIn() })
        assertEquals(1, runBlocking { database.backupDao().planExercises() }.size)
    }

    @Test
    fun `Back cannot call the logout off while the last save is still going`() {
        show(slowServer)
        rule.runOnUiThread { back.onBackPressed() }
        assertEquals("Back leaves Settings until then", 1, timesLeft)
        logOut.performScrollTo().performClick()

        waitFor { saving.isCompleted }
        rule.onNodeWithText(context.getString(R.string.auth_signing_out)).assertIsDisplayed()
        logOut.assertDoesNotExist()
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        assertEquals(1, timesLeft)
        assertEquals("not before the save is done", emptyList<Int>(), signedOutFrom)

        connection.complete(Unit)
        waitFor { signedOutFrom.isNotEmpty() }
        assertNull(server.session)
        assertEquals(1, server.uploads.size)
    }

    @Test
    fun `turning the phone round while logging out still ends on the login page`() {
        show(slowServer)
        logOut.performScrollTo().performClick()
        waitFor { saving.isCompleted }
        page = 1
        rule.waitForIdle()

        connection.complete(Unit)
        waitFor { signedOutFrom.isNotEmpty() }
        rule.waitForIdle()
        assertEquals("only the page on screen can go there", listOf(1), signedOutFrom)
    }

    @Test
    fun `deleting the account holds Back until it is done, and says so when it was not`() {
        show(section = SettingsSection.BACKUP)
        val deletingPage = rule.onNodeWithText(context.getString(R.string.caregiver_deleting_account))
        fun confirmDeleting() {
            rule.onNodeWithText(context.getString(R.string.backup_delete_account)).performScrollTo().performClick()
            rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        }

        server.deleteAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        confirmDeleting()
        val reason = rule.onNodeWithText(context.getString(R.string.err_delete_unfinished))
        waitFor { reason.isDisplayed() }
        assertEquals(emptyList<Int>(), signedOutFrom)

        server.deleteAnswer = ApiResult.Ok(Unit)
        server.deleteGate = connection
        confirmDeleting()
        waitFor { deletingPage.isDisplayed() }
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        assertEquals(0, timesLeft)
        page = 1

        connection.complete(Unit)
        waitFor { signedOutFrom.isNotEmpty() }
        rule.waitForIdle()
        assertEquals("only the page on screen goes to the login page", listOf(1), signedOutFrom)
        assertFalse(runBlocking { settings.isSignedIn() })
    }
}
