@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.report

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.domain.ReportPeriod
import com.physiosaathi.engine.Side
import com.physiosaathi.report.OwnReportSource
import com.physiosaathi.report.ReportBasis
import com.physiosaathi.report.ReportSource
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * The report screen's period and state logic. The PDF itself is Android machinery
 * (PdfDocument/PdfRenderer) and is faked at the seam; the figures in it are
 * ReportBuilder's, tested in ReportBuilderTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ReportViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database: PhysioDatabase = inMemoryDatabase(context)
    private val settings = SettingsRepository(MemoryPreferences())
    private val history = HistoryRepository(database)
    private val made = mutableListOf<ReportViewModel>()
    private val today = todayEpochDay()

    /** Every period the builder was asked for, in order. */
    private val asked = mutableListOf<Pair<Long, Long>>()
    private var failBuild = false
    private var gate: CompletableDeferred<Unit>? = null

    @After
    fun tearDown() {
        made.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private suspend fun TestScope.viewModel(): ReportViewModel = ReportViewModel(
        appContext = context,
        settings = settings,
        source = OwnReportSource(settings, history),
        buildReport = { from, to ->
            asked += from to to
            gate?.await()
            if (failBuild) error("pdf machinery broke")
            BuiltReport(
                history.buildReport("Mansi", "Dr Kaur", from, to, today),
                File("report-$from-$to.pdf"),
                listOf(Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)),
            )
        },
    ).also { made += it; it.settled() }

    /** Waits until the initial period has been built (init reads Room/settings). */
    private suspend fun ReportViewModel.settled(): ReportUiState =
        state.first { it.report != null || it.error }

    @Test
    fun `with no visit and no plan the report covers the last week`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        val s = vm.state.value
        assertEquals(today - 6, s.fromDay)
        assertEquals(today, s.toDay)
        assertEquals(ReportPeriod.WEEK, s.period)
        assertFalse(s.error)
        assertNotNull(s.report)
        assertEquals(listOf(today - 6 to today), asked)
    }

    @Test
    fun `the report starts at the last doctor visit when there was one`() =
        runTest(main.dispatcher.scheduler) {
            settings.restorePatientDetails(
                patientName = "Mansi", doctorName = "Dr Kaur",
                nextVisitEpochDay = today + 14, lastVisitEpochDay = today - 30,
                profile = PatientProfile(),
            )
            val vm = viewModel()
            assertEquals(today - 30, vm.state.value.fromDay)
            assertEquals(ReportPeriod.SINCE_VISIT, vm.state.value.period)
            assertEquals(today, vm.state.value.toDay)
        }

    @Test
    fun `without a visit the report starts when the plan did, at most ninety days back`() =
        runTest(main.dispatcher.scheduler) {
            database.planDao().insertExercise(
                PlanExerciseEntity(
                    exerciseId = "mini_squat", side = Side.EITHER, sets = 1, repsPerSet = 10,
                    timesPerDay = 1, startDay = today - 200,
                ),
            )
            val vm = viewModel()
            assertEquals(today - 89, vm.state.value.fromDay)
            assertEquals(ReportPeriod.QUARTER, vm.state.value.period)
        }

    @Test
    fun `a ready-made period is one tap, and the old figures are not shown under the new dates`() =
        runTest(main.dispatcher.scheduler) {
            val vm = viewModel()
            gate = CompletableDeferred()
            vm.choose(vm.state.value.choices.single { it.period == ReportPeriod.MONTH })
            runCurrent()
            var s = vm.state.value
            assertEquals(ReportPeriod.MONTH, s.period)
            assertEquals(today - 29, s.fromDay)
            assertEquals(today, s.toDay)
            assertNull(s.report)
            assertFalse(s.error)

            gate?.complete(Unit)
            s = vm.settled()
            assertEquals("report-${today - 29}-$today.pdf", s.report?.file?.name)
        }

    @Test
    fun `other dates keeps the report until a date is picked`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.chooseOther()
        runCurrent()
        assertEquals(ReportPeriod.OTHER, vm.state.value.period)
        assertEquals(today - 6, vm.state.value.fromDay)
        assertNotNull(vm.state.value.report)
        assertEquals("nothing was built again", 1, asked.size)

        vm.setDates(today - 13, today - 1)
        assertEquals("report-${today - 13}-${today - 1}.pdf", vm.settled().report?.file?.name)
        assertEquals(ReportPeriod.OTHER, vm.state.value.period)
        assertEquals(today - 1, vm.state.value.toDay)
    }

    @Test
    fun `a build that fails leaves nothing to send, and can be tried again`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        assertNotNull(vm.state.value.report)

        failBuild = true
        vm.setDates(today - 13, today)
        val s = vm.settled()
        assertTrue(s.error)
        assertNull(s.report)

        failBuild = false
        vm.tryAgain()
        val again = vm.settled()
        assertFalse(again.error)
        assertEquals("report-${today - 13}-$today.pdf", again.report?.file?.name)
        assertEquals(ReportPeriod.OTHER, again.period)
    }

    @Test
    fun `records that cannot be read are an error, and can be tried again`() = runTest(main.dispatcher.scheduler) {
        val own = OwnReportSource(settings, history)
        var readable = false
        val vm = ReportViewModel(
            context, settings,
            object : ReportSource by own {
                override suspend fun basis(): ReportBasis = if (readable) own.basis() else error("nothing saved")
            },
            { from, to -> BuiltReport(own.report(from, to), File("report.pdf"), emptyList()) },
        ).also { made += it }
        val s = vm.settled()
        assertTrue(s.error)
        assertNull(s.fromDay)

        readable = true
        vm.tryAgain()
        val again = vm.state.first { it.report != null }
        assertFalse(again.error)
        assertEquals(today, again.lastDay)
    }

    @Test
    fun `a superseded build never overwrites the newer period`() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        gate = CompletableDeferred()
        vm.setDates(today - 30, today)
        runCurrent()
        // The patient changes their mind before the first build finishes.
        vm.setDates(today - 5, today)
        runCurrent()
        gate?.complete(Unit)
        val s = vm.settled()
        assertEquals(today - 5, s.fromDay)
        assertEquals("report-${today - 5}-$today.pdf", s.report?.file?.name)
        assertFalse(s.error)
    }

    @Test
    fun `the default period rules themselves`() {
        assertEquals(90L, ReportBuilder.defaultFromDay(today = 100, lastVisit = 90, planStartDays = listOf(10)))
        assertEquals(
            "a future last visit is not a start",
            50L, ReportBuilder.defaultFromDay(today = 100, lastVisit = 110, planStartDays = listOf(50)),
        )
        assertEquals(50L, ReportBuilder.defaultFromDay(today = 100, lastVisit = null, planStartDays = listOf(80, 50)))
        assertEquals(11L, ReportBuilder.defaultFromDay(today = 100, lastVisit = null, planStartDays = listOf(0)))
        assertEquals(94L, ReportBuilder.defaultFromDay(today = 100, lastVisit = null, planStartDays = emptyList()))
    }
}
