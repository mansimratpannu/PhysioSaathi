package com.physiosaathi.ui.caregiver

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import com.physiosaathi.account.AccountRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.sync.ApiResult
import com.physiosaathi.sync.CaregiverLinks
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.LinkRequest
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.sync.LinkedViewer
import com.physiosaathi.sync.ShareId
import com.physiosaathi.testing.FakeGoogleAccounts
import com.physiosaathi.testing.MemoryAccountDao
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.accountRow
import com.physiosaathi.ui.theme.PhysioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Settings -> My doctor, as the patient sees it: who is asking, and who has been let in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class PatientDoctorScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = ScriptedCaregiverServer()

    private fun count(words: String) = rule.onAllNodes(hasText(words)).fetchSemanticsNodes().size

    private fun assertDoctorShown() =
        listOf("Dr Rao", "rao@example.com", "DR-2222-2222").forEach { assertEquals(it, 1, count(it)) }

    @Test
    fun `the doctor's name, email and ID are there before a yes and after it`() {
        server.session = "stored-token"
        server.shareIdAnswer = ApiResult.Ok(ShareId.EXAMPLE)
        server.waitingAnswer = ApiResult.Ok(
            listOf(LinkRequest("doctor-uid", "DR-2222-2222", "Dr Rao", "rao@example.com", "patient-uid", ShareId.EXAMPLE, 1_800_000_000_000)),
        )
        val settings = SettingsRepository(MemoryPreferences())
        runBlocking { settings.setCloudConnected(true) }
        val repo = CaregiverRepository(settings, ScriptedCaregiverCache(), { server }, { "enc:$it" }, { it })
        val viewModel = FamilyViewModel(
            repo,
            AccountRepository(MemoryAccountDao(accountRow()), settings, cloud = { server }),
            FakeGoogleAccounts(context),
        )
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FamilySection(LinkRole.DOCTOR, onOpenBackup = {}, viewModel = viewModel)
                }
            }
        }
        val accept = context.getString(R.string.request_accept)
        rule.waitUntil(10_000) { count(accept) > 0 }
        assertDoctorShown()

        server.waitingAnswer = ApiResult.Ok(emptyList())
        server.linksAnswer = ApiResult.Ok(
            CaregiverLinks(listOf(LinkedViewer("rao@example.com", 1_800_000_000_000, LinkRole.DOCTOR, "Dr Rao", "DR-2222-2222"))),
        )
        rule.onNode(hasText(accept)).performScrollTo().performClick()
        rule.waitUntil(10_000) { count(accept) == 0 && count("Dr Rao") > 0 }
        assertDoctorShown()
    }
}
