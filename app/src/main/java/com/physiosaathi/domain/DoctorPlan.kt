package com.physiosaathi.domain

import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side

/**
 * The plan a doctor gives a patient: a note, the exercises, and the medicines.
 *
 * Always the whole plan, never a list of changes to make. The patient's phone compares it
 * with what it has and changes only what differs, so a message that is lost, late or read
 * twice cannot leave the two out of step.
 *
 * It starts on the patient's phone without asking again: accepting the doctor was the yes.
 * That is why [problem] is checked on both phones, and why a plan that fails it on the
 * patient's changes nothing at all. A medicine must never stop because a message was garbled.
 */
data class DoctorPlan(
    val note: String = "",
    val exercises: List<PlanExercise> = emptyList(),
    val medicines: List<PlanMedicine> = emptyList(),
) {
    /** Why this plan cannot be sent or used, or null when it can. */
    fun problem(): PlanProblem? = when {
        note.isBlank() && exercises.isEmpty() && medicines.isEmpty() -> PlanProblem.EMPTY
        note.length > MAX_NOTE_LENGTH -> PlanProblem.NOTE_TOO_LONG
        medicines.size > MAX_MEDICINES -> PlanProblem.TOO_MANY_MEDICINES
        exercises.distinctBy { it.exerciseId to it.side }.size < exercises.size -> PlanProblem.SAME_EXERCISE_TWICE
        medicines.distinctBy { it.name.key() to it.dose.key() }.size < medicines.size ->
            PlanProblem.SAME_MEDICINE_TWICE
        !exercises.all { it.isUsable } -> PlanProblem.EXERCISE_UNUSABLE
        !medicines.all { it.isUsable } -> PlanProblem.MEDICINE_UNUSABLE
        else -> null
    }

    /** The plan without the exercises this app has deleted, which nobody can do any more. */
    fun withoutDeleted(): DoctorPlan = copy(exercises = exercises.filterNot { it.exerciseId in Exercises.DELETED })

    companion object {
        const val MAX_NOTE_LENGTH = 1000
        const val MAX_MEDICINES = 20
        const val MAX_MEDICINE_TEXT = 100
        val SETS_RANGE = 1..10
        val REPS_RANGE = 1..100
        val TIMES_RANGE = 1..6
        val MEDICINE_TIMES_RANGE = 1..8

        /** Seconds. [HOLD_STEP] is how far one press moves it: nobody prescribes 37 seconds. */
        val HOLD_RANGE = 5..120
        const val HOLD_STEP = 5

        /** The plan as the patient's phone has it today, for a doctor to start from. */
        fun from(exercises: List<PlanExerciseEntity>, medicines: List<MedicineEntity>, today: Long) = DoctorPlan(
            exercises = exercises.filter { it.activeOn(today) }.map {
                PlanExercise(it.exerciseId, it.side, it.sets, it.repsPerSet, it.timesPerDay, it.holdSeconds)
            }.distinctBy { it.exerciseId to it.side },
            medicines = medicines.filter { it.activeOn(today) }.map {
                PlanMedicine(it.name, it.dose, it.timesOfDay)
            }.distinctBy { it.name.key() to it.dose.key() },
        )
    }
}

enum class PlanProblem {
    EMPTY,
    NOTE_TOO_LONG,
    TOO_MANY_MEDICINES,
    SAME_EXERCISE_TWICE,
    SAME_MEDICINE_TWICE,
    EXERCISE_UNUSABLE,
    MEDICINE_UNUSABLE,
}

data class PlanExercise(
    val exerciseId: String,
    val side: Side = Side.EITHER,
    val sets: Int = 2,
    val reps: Int = 10,
    val timesPerDay: Int = 2,
    /** How long each hold lasts, for a timed exercise. Null leaves it to the app. */
    val holdSeconds: Int? = null,
) {
    val isUsable: Boolean
        get() = exerciseId.isNotBlank() && sets in DoctorPlan.SETS_RANGE &&
            reps in DoctorPlan.REPS_RANGE && timesPerDay in DoctorPlan.TIMES_RANGE &&
            (holdSeconds == null || holdSeconds in DoctorPlan.HOLD_RANGE)
}

/** [times] are minutes after midnight, as everywhere else in the app. */
data class PlanMedicine(val name: String, val dose: String = "", val times: List<Int>) {
    val isUsable: Boolean
        get() = name.isNotBlank() && name.length <= DoctorPlan.MAX_MEDICINE_TEXT &&
            dose.length <= DoctorPlan.MAX_MEDICINE_TEXT &&
            times.size in DoctorPlan.MEDICINE_TIMES_RANGE &&
            times.distinct().size == times.size && times.all { it in 0 until MINUTES_IN_A_DAY }

    private companion object {
        const val MINUTES_IN_A_DAY = 24 * 60
    }
}

/** What has to change on the phone for it to match a plan. Empty when it already does. */
data class PlanChanges(
    val addExercises: List<PlanExercise> = emptyList(),
    val changeExercises: List<Pair<PlanExerciseEntity, PlanExercise>> = emptyList(),
    val endExercises: List<PlanExerciseEntity> = emptyList(),
    val addMedicines: List<PlanMedicine> = emptyList(),
    val changeMedicines: List<Pair<MedicineEntity, PlanMedicine>> = emptyList(),
    val endMedicines: List<MedicineEntity> = emptyList(),
) {
    val isEmpty: Boolean get() = this == PlanChanges()

    companion object {
        /**
         * Compares [plan] with the rows in force on [today].
         *
         * An exercise is the same one when it is the same movement on the same side. A
         * medicine is the same one when it has the same name, so a new dose or time carries on
         * its tablet count and today's ticks. Where a name is there twice at two doses, the
         * one with the matching dose is preferred.
         *
         * An exercise this build has never heard of is left out: the doctor's phone may be
         * newer. [unknownExercises] says which, so that the patient can be told.
         */
        fun between(
            exercises: List<PlanExerciseEntity>,
            medicines: List<MedicineEntity>,
            plan: DoctorPlan,
            today: Long,
            knownExerciseIds: Set<String>,
        ): PlanChanges {
            val oldExercises = exercises.filter { it.activeOn(today) }.toMutableList()
            val addExercises = mutableListOf<PlanExercise>()
            val changeExercises = mutableListOf<Pair<PlanExerciseEntity, PlanExercise>>()
            plan.exercises.filter { isKnown(it.exerciseId, knownExerciseIds) }.forEach { wanted ->
                val old = oldExercises.firstOrNull { it.exerciseId == wanted.exerciseId && it.side == wanted.side }
                if (old == null) {
                    addExercises += wanted
                } else {
                    oldExercises -= old
                    val same = old.sets == wanted.sets && old.repsPerSet == wanted.reps &&
                        old.timesPerDay == wanted.timesPerDay &&
                        // Compared as what they come to: leaving it to the app is not a change
                        // from the same number of seconds written out.
                        Exercises.holdSeconds(old.exerciseId, old.holdSeconds) ==
                        Exercises.holdSeconds(wanted.exerciseId, wanted.holdSeconds)
                    if (!same) changeExercises += old to wanted
                }
            }

            val oldMedicines = medicines.filter { it.activeOn(today) }.toMutableList()
            val addMedicines = mutableListOf<PlanMedicine>()
            val changeMedicines = mutableListOf<Pair<MedicineEntity, PlanMedicine>>()
            val (exact, rest) = plan.medicines.partition { wanted -> oldMedicines.any { it.matches(wanted) } }
            (exact + rest).forEach { wanted ->
                val old = oldMedicines.firstOrNull { it.matches(wanted) }
                    ?: oldMedicines.firstOrNull { it.name.key() == wanted.name.key() }
                if (old == null) {
                    addMedicines += wanted
                } else {
                    oldMedicines -= old
                    val same = old.name == wanted.name.trim() && old.dose == wanted.dose.trim() &&
                        old.timesOfDay.sorted() == wanted.times.sorted()
                    if (!same) changeMedicines += old to wanted
                }
            }
            return PlanChanges(
                addExercises, changeExercises, oldExercises, addMedicines, changeMedicines, oldMedicines,
            )
        }

        /** What [before] has and [after] does not, matched the way [between] matches it. */
        fun stoppedExercises(before: DoctorPlan, after: DoctorPlan): List<PlanExercise> =
            before.exercises.filter { old ->
                after.exercises.none { it.exerciseId == old.exerciseId && it.side == old.side }
            }

        fun stoppedMedicines(before: DoctorPlan, after: DoctorPlan): List<PlanMedicine> {
            val left = before.medicines.toMutableList()
            val (exact, rest) = after.medicines.partition { wanted -> left.any { it.sameAs(wanted) } }
            (exact + rest).forEach { wanted ->
                left -= left.firstOrNull { it.sameAs(wanted) }
                    ?: left.firstOrNull { it.name.key() == wanted.name.key() }
                    ?: return@forEach
            }
            return left
        }

        private fun PlanMedicine.sameAs(other: PlanMedicine) =
            name.key() == other.name.key() && dose.key() == other.dose.key()

        fun unknownExercises(plan: DoctorPlan, knownExerciseIds: Set<String>): List<PlanExercise> =
            plan.exercises.filterNot { isKnown(it.exerciseId, knownExerciseIds) }

        private fun isKnown(id: String, known: Set<String>) = id in known || CustomExercise.isCustom(id)

        private fun MedicineEntity.matches(wanted: PlanMedicine) =
            name.key() == wanted.name.key() && dose.key() == wanted.dose.key()
    }
}

private fun String.key() = trim().lowercase()

/** A plan as Firestore holds it. */
data class StoredPlan(
    /** Goes up by one each time a doctor sends the plan again. */
    val rev: Int,
    /** Null when it could not be read: written by a newer app, or damaged. */
    val plan: DoctorPlan?,
    val doctorName: String = "",
    val updatedAtMillis: Long = 0,
    /** The latest version the patient's phone says it has. */
    val receivedRev: Int = 0,
) {
    val isReceived: Boolean get() = receivedRev == rev
}

/**
 * What a new plan changed, kept until the patient has looked. Exercises are ids and medicines
 * are names, so it reads right in whatever language the phone is in by then.
 */
data class PlanNews(
    val addedExercises: List<String> = emptyList(),
    val changedExercises: List<String> = emptyList(),
    val stoppedExercises: List<String> = emptyList(),
    val addedMedicines: List<String> = emptyList(),
    val changedMedicines: List<String> = emptyList(),
    val stoppedMedicines: List<String> = emptyList(),
) {
    /** Two plans in a row before the patient looked: whatever happened last to each thing. */
    fun then(later: PlanNews): PlanNews {
        val exercises = with(later) { addedExercises + changedExercises + stoppedExercises }.toSet()
        val medicines = with(later) { addedMedicines + changedMedicines + stoppedMedicines }.toSet()
        return PlanNews(
            addedExercises - exercises + later.addedExercises,
            changedExercises - exercises + later.changedExercises,
            stoppedExercises - exercises + later.stoppedExercises,
            addedMedicines - medicines + later.addedMedicines,
            changedMedicines - medicines + later.changedMedicines,
            stoppedMedicines - medicines + later.stoppedMedicines,
        )
    }

    companion object {
        fun from(changes: PlanChanges) = PlanNews(
            addedExercises = changes.addExercises.map { it.exerciseId }.distinct(),
            changedExercises = changes.changeExercises.map { it.second.exerciseId }.distinct(),
            stoppedExercises = changes.endExercises.map { it.exerciseId }.distinct(),
            addedMedicines = changes.addMedicines.map { it.name }.distinct(),
            changedMedicines = changes.changeMedicines.map { it.second.name }.distinct(),
            stoppedMedicines = changes.endMedicines.map { it.name }.distinct(),
        )
    }
}
