package com.physiosaathi.domain

import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What may be sent, and exactly what a new plan changes on the patient's phone. */
class DoctorPlanTest {

    private val today = 20_000L
    private val known = setOf("mini_squat", "ankle_pump", "heel_slide")

    private fun row(id: String, side: Side = Side.EITHER, reps: Int = 10, end: Long? = null, key: Long = 1) =
        PlanExerciseEntity(id = key, exerciseId = id, side = side, sets = 2, repsPerSet = reps, timesPerDay = 2, startDay = today - 10, endDay = end)

    private fun pill(name: String, dose: String = "500 mg", times: List<Int> = listOf(480), key: Long = 1, end: Long? = null) =
        MedicineEntity(id = key, name = name, dose = dose, timesOfDay = times, startDay = today - 10, endDay = end)

    private fun changes(
        plan: DoctorPlan,
        exercises: List<PlanExerciseEntity> = emptyList(),
        medicines: List<MedicineEntity> = emptyList(),
    ) = PlanChanges.between(exercises, medicines, plan, today, known)

    // ----- what may be sent ---------------------------------------------------------------------

    @Test
    fun `a sensible plan has no problem, and a note alone is a plan`() {
        assertNull(DoctorPlan(note = "Rest this week").problem())
        assertNull(
            DoctorPlan(
                exercises = listOf(PlanExercise("mini_squat", Side.LEFT), PlanExercise("mini_squat", Side.RIGHT)),
                medicines = listOf(PlanMedicine("Thyroxine", "50 mcg", listOf(420)), PlanMedicine("Thyroxine", "75 mcg", listOf(480))),
            ).problem(),
        )
    }

    @Test
    fun `each thing that makes a plan unusable is named`() {
        val squat = PlanExercise("mini_squat")
        val calcium = PlanMedicine("Calcium", "1 tablet", listOf(480))
        mapOf(
            DoctorPlan(note = "  ") to PlanProblem.EMPTY,
            DoctorPlan(note = "x".repeat(1001)) to PlanProblem.NOTE_TOO_LONG,
            DoctorPlan(medicines = (1..21).map { calcium.copy(name = "m$it") }) to PlanProblem.TOO_MANY_MEDICINES,
            DoctorPlan(exercises = listOf(squat, squat.copy(reps = 5))) to PlanProblem.SAME_EXERCISE_TWICE,
            DoctorPlan(medicines = listOf(calcium, calcium.copy(name = " calcium "))) to PlanProblem.SAME_MEDICINE_TWICE,
            DoctorPlan(exercises = listOf(squat.copy(sets = 0))) to PlanProblem.EXERCISE_UNUSABLE,
            DoctorPlan(exercises = listOf(squat.copy(reps = 101))) to PlanProblem.EXERCISE_UNUSABLE,
            DoctorPlan(exercises = listOf(squat.copy(timesPerDay = 7))) to PlanProblem.EXERCISE_UNUSABLE,
            DoctorPlan(medicines = listOf(calcium.copy(times = emptyList()))) to PlanProblem.MEDICINE_UNUSABLE,
            DoctorPlan(medicines = listOf(calcium.copy(times = listOf(480, 480)))) to PlanProblem.MEDICINE_UNUSABLE,
            DoctorPlan(medicines = listOf(calcium.copy(times = listOf(1440)))) to PlanProblem.MEDICINE_UNUSABLE,
        ).forEach { (plan, problem) -> assertEquals("$plan", problem, plan.problem()) }
    }

    @Test
    fun `a doctor can add as many exercises as they like`() {
        assertEquals(null, DoctorPlan(exercises = (1..60).map { PlanExercise("e$it") }).problem())
    }

    @Test
    fun `starting from the patient's phone takes only what is in force today`() {
        val plan = DoctorPlan.from(
            listOf(row("mini_squat", Side.LEFT), row("ankle_pump", end = today - 1)),
            listOf(pill("Calcium"), pill("Old", end = today - 1)),
            today,
        )
        assertEquals(listOf(PlanExercise("mini_squat", Side.LEFT, 2, 10, 2)), plan.exercises)
        assertEquals(listOf(PlanMedicine("Calcium", "500 mg", listOf(480))), plan.medicines)
        assertTrue("sending it straight back changes nothing", changes(plan, listOf(row("mini_squat", Side.LEFT)), listOf(pill("Calcium"))).isEmpty)
    }

    // ----- what changes -------------------------------------------------------------------------

    @Test
    fun `a new plan adds, changes and ends exactly what differs`() {
        val c = changes(
            DoctorPlan(exercises = listOf(PlanExercise("mini_squat", Side.LEFT, reps = 15), PlanExercise("heel_slide", Side.LEFT))),
            exercises = listOf(row("mini_squat", Side.LEFT), row("ankle_pump", key = 2), row("heel_slide", Side.LEFT, end = today - 3, key = 3)),
        )
        assertEquals(listOf("heel_slide"), c.addExercises.map { it.exerciseId })
        assertEquals(listOf(15), c.changeExercises.map { it.second.reps })
        assertEquals(listOf("ankle_pump"), c.endExercises.map { it.exerciseId })
    }

    @Test
    fun `a new hold time is a change, but writing out the app's own time is not`() {
        fun plank(seconds: Int?) = PlanExercise("plank_hold", holdSeconds = seconds)
        fun has(seconds: Int?) = listOf(row("plank_hold").copy(holdSeconds = seconds))
        fun changed(from: Int?, to: Int?) = PlanChanges
            .between(has(from), emptyList(), DoctorPlan(exercises = listOf(plank(to))), today, known + "plank_hold")
            .changeExercises.map { it.second.holdSeconds }

        assertEquals(listOf(30), changed(null, 30))
        assertEquals(listOf(30), changed(20, 30))
        assertEquals("back to the app's own time", listOf(null), changed(30, null))
        assertTrue(changed(null, 10).isEmpty())
        assertTrue(changed(30, 30).isEmpty())
    }

    @Test
    fun `a hold time has to be a sensible one`() {
        fun problem(seconds: Int?) = DoctorPlan(exercises = listOf(PlanExercise("plank_hold", holdSeconds = seconds))).problem()
        listOf(null, 5, 45, 120).forEach { assertNull("$it", problem(it)) }
        listOf(0, -10, 4, 121, 3600).forEach { assertEquals("$it", PlanProblem.EXERCISE_UNUSABLE, problem(it)) }
    }

    @Test
    fun `the other side is another exercise`() {
        val c = changes(DoctorPlan(exercises = listOf(PlanExercise("mini_squat", Side.RIGHT))), listOf(row("mini_squat", Side.LEFT)))
        assertEquals(1, c.addExercises.size)
        assertEquals(1, c.endExercises.size)
    }

    @Test
    fun `a new dose is the same medicine changed, whatever the capitals`() {
        val c = changes(
            DoctorPlan(medicines = listOf(PlanMedicine("CALCIUM", "1000 mg", listOf(480, 1200)))),
            medicines = listOf(pill("Calcium")),
        )
        assertEquals(1, c.changeMedicines.size)
        assertTrue(c.addMedicines.isEmpty() && c.endMedicines.isEmpty())
    }

    @Test
    fun `with one name at two doses, the matching dose stays and the other one changes`() {
        val low = pill("Thyroxine", "50 mcg", key = 1)
        val high = pill("Thyroxine", "75 mcg", key = 2)
        val c = changes(
            DoctorPlan(medicines = listOf(PlanMedicine("Thyroxine", "100 mcg", listOf(480)), PlanMedicine("Thyroxine", "50 mcg", listOf(480)))),
            medicines = listOf(low, high),
        )
        assertEquals(listOf(high.id to "100 mcg"), c.changeMedicines.map { it.first.id to it.second.dose })
        assertTrue(c.endMedicines.isEmpty())
    }

    @Test
    fun `an exercise this app does not know is left out and counted, one written by name is kept`() {
        val own = CustomExercise.idFor("Towel stretch")!!
        val plan = DoctorPlan(exercises = listOf(PlanExercise("from_the_future"), PlanExercise(own)))
        assertEquals(listOf(own), changes(plan).addExercises.map { it.exerciseId })
        assertEquals(listOf("from_the_future"), PlanChanges.unknownExercises(plan, known).map { it.exerciseId })
    }

    @Test
    fun `what stops is worked out the same way for the doctor to confirm`() {
        val before = DoctorPlan(
            exercises = listOf(PlanExercise("mini_squat"), PlanExercise("ankle_pump")),
            medicines = listOf(PlanMedicine("Thyroxine", "50 mcg", listOf(420)), PlanMedicine("Thyroxine", "75 mcg", listOf(480)), PlanMedicine("Calcium", "x", listOf(480))),
        )
        val after = DoctorPlan(
            exercises = listOf(PlanExercise("mini_squat", reps = 20)),
            medicines = listOf(PlanMedicine("thyroxine", "75 mcg", listOf(480)), PlanMedicine("Calcium", "y", listOf(480))),
        )
        assertEquals(listOf("ankle_pump"), PlanChanges.stoppedExercises(before, after).map { it.exerciseId })
        assertEquals(listOf("50 mcg"), PlanChanges.stoppedMedicines(before, after).map { it.dose })
    }

    // ----- what the patient is told -------------------------------------------------------------

    @Test
    fun `two plans before the patient looks are told as one, the last word on each`() {
        val first = PlanNews(addedExercises = listOf("mini_squat", "ankle_pump"), changedMedicines = listOf("Calcium"))
        val second = PlanNews(stoppedExercises = listOf("mini_squat"), stoppedMedicines = listOf("Calcium"))
        assertEquals(
            PlanNews(addedExercises = listOf("ankle_pump"), stoppedExercises = listOf("mini_squat"), stoppedMedicines = listOf("Calcium")),
            first.then(second),
        )
    }
}
