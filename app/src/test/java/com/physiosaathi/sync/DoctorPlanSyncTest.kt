@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.sync

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.PlanNews
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.testing.MemoryPreferences
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.ui.caregiver.ScriptedCaregiverCache
import com.physiosaathi.ui.caregiver.ScriptedCaregiverServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The doctor's plan arriving on the patient's phone, with the real database underneath. It
 * starts by itself, so what matters most is what must NOT happen: nothing stops because a
 * message was lost, garbled or read twice.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DoctorPlanSyncTest {

    private val database = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val settings = SettingsRepository(MemoryPreferences())
    private val server = ScriptedCaregiverServer()
    private val repo = CaregiverRepository(
        settings = settings,
        cache = ScriptedCaregiverCache(),
        apiFactory = { server },
        encryptToken = { "enc:$it" },
        decryptToken = { it.removePrefix("enc:").takeIf { plain -> plain != it } },
    )
    private val today = 20_000L
    private var clock = 1_000_000_000L
    private val told = mutableListOf<Int>()
    private val sync = DoctorPlanSync(repo, PlanRepository(database), settings, { today }, { clock }, { told += it.rev })

    private val calcium = PlanMedicine("Calcium", "1 tablet", listOf(480))
    private val squat = PlanExercise("mini_squat", Side.LEFT, sets = 3, reps = 12, timesPerDay = 2)
    private val plan = DoctorPlan("Slowly", listOf(squat), listOf(calcium))

    @After
    fun tearDown() = database.close()

    private suspend fun loggedIn() {
        settings.setCloudConnected(true)
        server.session = "stored-token"
    }

    private fun sends(rev: Int, plan: DoctorPlan?) {
        server.ownPlanAnswer = ApiResult.Ok(StoredPlan(rev, plan, doctorName = "Dr Rao", updatedAtMillis = 5_000))
    }

    private suspend fun exercises() = database.planDao().getExercises().filter { it.activeOn(today) }
    private suspend fun medicines() = database.planDao().getMedicines().filter { it.activeOn(today) }

    @Test
    fun `a new plan takes the place of what was here, keeps history, and the doctor is told it arrived`() = runTest {
        loggedIn()
        database.planDao().insertExercise(PlanExerciseEntity(exerciseId = "ankle_pump", side = Side.EITHER, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 10))
        sends(1, plan)
        sync.check()

        assertEquals(listOf("mini_squat"), exercises().map { it.exerciseId })
        assertEquals(12, exercises().single().repsPerSet)
        assertEquals(listOf("Calcium"), medicines().map { it.name })
        assertEquals("what was done before still counts", today - 1, database.planDao().getExercises().single { it.exerciseId == "ankle_pump" }.endDay)
        assertEquals(PlanNews(addedExercises = listOf("mini_squat"), stoppedExercises = listOf("ankle_pump"), addedMedicines = listOf("Calcium")), sync.news.first())
        assertEquals(listOf(1), told)
        assertTrue("confirmPlan:1" in server.calls)
        assertEquals("Dr Rao", settings.storedDoctorPlan.first()?.doctorName)
    }

    @Test
    fun `reading the same plan again changes nothing and says nothing`() = runTest {
        loggedIn()
        sends(1, plan)
        sync.check()
        sync.newsSeen()
        val rows = database.planDao().getExercises() to database.planDao().getMedicines()
        sync.check()

        assertEquals(rows, database.planDao().getExercises() to database.planDao().getMedicines())
        assertNull(sync.news.first())
        assertEquals(listOf(1), told)
    }

    @Test
    fun `a changed dose keeps today's tick and the tablet count`() = runTest {
        loggedIn()
        database.planDao().insertMedicine(MedicineEntity(name = "Calcium", dose = "1 tablet", timesOfDay = listOf(480), startDay = today - 5))
        val old = medicines().single()
        sends(1, plan.copy(medicines = listOf(calcium.copy(dose = "2 tablets"))))
        sync.check()

        val now = medicines().single()
        assertEquals("2 tablets", now.dose)
        assertEquals(old.copy(id = now.id, dose = "2 tablets", startDay = today), now)
        assertEquals(listOf("Calcium"), sync.news.first()?.changedMedicines)
    }

    @Test
    fun `no connection, no plan or an unreadable one all leave the plan here in force`() = runTest {
        loggedIn()
        sends(1, plan)
        sync.check()
        sync.newsSeen()
        server.calls.clear()

        server.ownPlanAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        sync.check()
        server.ownPlanAnswer = ApiResult.Ok(null)
        sync.check()
        sends(2, null)
        sync.check()

        assertEquals(1, exercises().size)
        assertEquals(1, medicines().size)
        assertNull(sync.news.first())
        assertTrue("the doctor goes on seeing it has not arrived", server.calls.none { it.startsWith("confirmPlan") })
    }

    @Test
    fun `nobody logged in means nothing is asked`() = runTest {
        sync.check()
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a new note alone is news too`() = runTest {
        loggedIn()
        sends(1, plan)
        sync.check()
        sync.newsSeen()
        sends(2, plan.copy(note = "Faster now"))
        sync.check()
        assertEquals(PlanNews(), sync.news.first())
        assertEquals(listOf(1, 2), told)
    }

    @Test
    fun `in the background it looks every couple of hours, not every time`() = runTest {
        loggedIn()
        fun looks() = server.calls.count { it == "ownPlan" }
        sync.checkIfDue()
        clock += 30 * 60 * 1000
        sync.checkIfDue()
        assertEquals(1, looks())
        clock += DoctorPlanSync.CHECK_EVERY_MILLIS
        sync.checkIfDue()
        assertEquals(2, looks())
        clock -= 24L * 60 * 60 * 1000 // the phone's clock was put back
        sync.checkIfDue()
        assertEquals(3, looks())
    }

    @Test
    fun `the hold time the doctor chose reaches the patient's plan, and so does a new one`() = runTest {
        loggedIn()
        val plank = PlanExercise("plank_hold", sets = 2, reps = 3, timesPerDay = 1, holdSeconds = 30)
        sends(1, DoctorPlan(exercises = listOf(plank)))
        sync.check()
        assertEquals(30, exercises().single().holdSeconds)

        sends(2, DoctorPlan(exercises = listOf(plank.copy(holdSeconds = 45))))
        sync.check()
        assertEquals(45, exercises().single().holdSeconds)
        assertEquals(listOf(1, 2), told)
    }

    // ----- the format --------------------------------------------------------------------------

    @Test
    fun `a deleted exercise leaves the plan even with no connection, and past days keep it`() = runTest {
        val clamshell = PlanExerciseEntity(exerciseId = "clamshell_band", side = Side.LEFT, sets = 1, repsPerSet = 10, timesPerDay = 1, startDay = today - 10)
        Exercises.DELETED.keys.forEach { database.planDao().insertExercise(clamshell.copy(exerciseId = it)) }
        database.planDao().insertExercise(clamshell.copy(exerciseId = "mini_squat"))
        server.ownPlanAnswer = ApiResult.Failed(SyncErrorKind.OFFLINE)
        sync.check()

        assertEquals(listOf("mini_squat"), exercises().map { it.exerciseId })
        Exercises.DELETED.keys.forEach { id ->
            assertEquals(id, today - 1, database.planDao().getExercises().single { it.exerciseId == id }.endDay)
        }
    }

    @Test
    fun `a plan that still names a deleted exercise is used without it, and asks for no update`() = runTest {
        val old = plan.copy(exercises = listOf(squat) + Exercises.DELETED.keys.map { squat.copy(exerciseId = it) })
        assertEquals(plan, PlanJson.read(PlanJson.write(old)))
        assertEquals("a plan with nothing else can still be read", 0, PlanJson.read(PlanJson.write(DoctorPlan("", listOf(squat.copy(exerciseId = "clamshell_band")))))?.exercises?.size)

        loggedIn()
        sends(1, PlanJson.read(PlanJson.write(old)))
        sync.check()
        assertEquals(listOf("mini_squat"), exercises().map { it.exerciseId })
        assertEquals(0, DoctorPlanSync.unknownIn(settings.storedDoctorPlan.first()))
    }

    @Test
    fun `a plan survives being written and read`() {
        assertEquals(plan, PlanJson.read(PlanJson.write(plan)))
        val stored = StoredPlan(7, plan, "Dr Rao", 5_000, receivedRev = 6)
        assertEquals(stored, PlanJson.readStored(PlanJson.writeStored(stored)))
        assertEquals(stored.copy(plan = null), PlanJson.readStored(PlanJson.writeStored(stored.copy(plan = null))))
    }

    @Test
    fun `a hold time survives being written and read, and a plan from an older app has none`() {
        val held = DoctorPlan(exercises = listOf(PlanExercise("plank_hold", holdSeconds = 45), squat))
        assertEquals(held, PlanJson.read(PlanJson.write(held)))
        assertTrue("older apps get what they always got", "holdSeconds" !in PlanJson.write(plan))
        listOf("0", "9999", "\"long\"", "null").forEach {
            assertNull(it, PlanJson.read(PlanJson.write(held).replace("\"holdSeconds\":45", "\"holdSeconds\":$it")))
        }
    }

    @Test
    fun `one bad line makes the whole plan unreadable rather than one medicine shorter`() {
        val good = PlanJson.write(plan)
        listOf(
            "", "{}", "[]",
            good.replace("\"LEFT\"", "\"MIDDLE\""),
            good.replace("\"dose\"", "\"amount\""),
            good.replace("[480]", "[]"),
            good.replace("[480]", "[9999]"),
            good.replace("\"sets\":3", "\"sets\":300"),
        ).forEach { assertNull(it, PlanJson.read(it)) }
    }
}
