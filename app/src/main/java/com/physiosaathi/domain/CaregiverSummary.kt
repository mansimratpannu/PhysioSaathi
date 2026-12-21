package com.physiosaathi.domain

import com.physiosaathi.data.db.BackupSnapshot
import java.time.LocalDate

/**
 * What a family member is shown about a patient, worked out from their backup snapshot.
 *
 * Pure Kotlin over the parsed snapshot, reusing the same [Progress] rules the patient's
 * own screens use, so the family member and the patient are never told two different
 * stories about the same day. "Today" is the family member's today; the snapshot's days
 * are the patient's epoch days, and the two phones are assumed to share a timezone --
 * a family following from another country may see "today" start a few hours early or
 * late, which the "as of last backup" label on the dashboard already covers honestly.
 *
 * Nothing here writes anything. The snapshot it reads was parsed in memory and is
 * dropped when the screen closes (see sync/PatientSnapshot).
 */
data class CaregiverSummary(
    /** Planned exercise sessions today, and how many were completed (capped at the plan). */
    val exercisesTodayPlanned: Int,
    val exercisesTodayDone: Int,
    /** Medicine doses scheduled today, and how many were marked taken. */
    val medicinesTodayPlanned: Int,
    val medicinesTodayTaken: Int,
    /** The last seven days including today: exercises and medicines, planned and done. */
    val exercisesWeekPlanned: Int,
    val exercisesWeekDone: Int,
    val medicinesWeekPlanned: Int,
    val medicinesWeekTaken: Int,
    /** Complete days in a row, by the same rule as the patient's own streak. */
    val streakDays: Int,
    /** Epoch day of the most recent exercise session, or null if there has never been one. */
    val lastSessionDay: Long?,
    /** The most recently reported pain score (0-10), or null if none was ever reported. */
    val latestPainScore: Int?,
    /** Mean pain score over the last seven days including today, or null if none reported. */
    val painAverageWeek: Double?,
    /** Mean pain score over the seven days before that, or null if none reported. */
    val painAveragePreviousWeek: Double?,
    /** Exercise sessions in the last seven days including today, finished or not. */
    val sessionsWeek: Int = 0,
    /** Exercise sessions in the last thirty days including today. */
    val sessionsMonth: Int = 0,
    /**
     * Range-of-motion trend per exercise, for the doctor's dashboard: the best angle at
     * the most recent measured session against the average of the earlier ones.
     * Only exercises measured at least twice appear; one angle is not a trend.
     */
    val romTrends: List<CaregiverRomTrend> = emptyList(),
) {
    /** Medicine adherence over the last seven days, 0-100, or null if none were scheduled. */
    val medicineAdherenceWeekPercent: Int?
        get() = if (medicinesWeekPlanned == 0) null
        else (medicinesWeekTaken * 100 + medicinesWeekPlanned / 2) / medicinesWeekPlanned

    companion object {

        /**
         * How old a backup may be before the dashboard warns about it.
         * Automatic backup runs about daily, so two days of silence means the phone is
         * off, out of signal, or backup has stopped -- all worth a family member knowing.
         */
        const val STALE_AFTER_MILLIS: Long = 48L * 60 * 60 * 1000

        /** Whether a backup written at [backupUpdatedAtMillis] is stale at [nowMillis]. */
        fun isStale(backupUpdatedAtMillis: Long?, nowMillis: Long): Boolean =
            backupUpdatedAtMillis != null && nowMillis - backupUpdatedAtMillis > STALE_AFTER_MILLIS

        fun from(snapshot: BackupSnapshot, today: LocalDate): CaregiverSummary {
            val todayDay = today.toEpochDay()
            val plan = snapshot.planExercises
            val sessions = snapshot.sessions
            val medicines = snapshot.medicines
            val doses = snapshot.doseLogs

            fun exerciseCounts(day: Long): Pair<Int, Int> {
                val rows = Progress.exerciseProgress(day, plan, sessions)
                return rows.sumOf { it.item.timesPerDay } to
                    rows.sumOf { minOf(it.done, it.item.timesPerDay) }
            }

            fun medicineCounts(day: Long): Pair<Int, Int> {
                val slots = Progress.doseSlots(day, medicines, doses)
                return slots.size to slots.count { it.taken }
            }

            val (exTodayPlanned, exTodayDone) = exerciseCounts(todayDay)
            val (medTodayPlanned, medTodayTaken) = medicineCounts(todayDay)

            var exWeekPlanned = 0
            var exWeekDone = 0
            var medWeekPlanned = 0
            var medWeekTaken = 0
            for (day in todayDay - 6..todayDay) {
                val (ep, ed) = exerciseCounts(day)
                val (mp, mt) = medicineCounts(day)
                exWeekPlanned += ep; exWeekDone += ed
                medWeekPlanned += mp; medWeekTaken += mt
            }

            // The streak rule walks backwards while days are complete. Bound the walk:
            // two years of unbroken completeness is beyond any plan this app will hold,
            // and an unbounded walk over a crafted snapshot would hang the screen.
            val statuses = Progress.dayStatuses(
                fromDay = todayDay - STREAK_WINDOW_DAYS,
                toDay = todayDay,
                exercises = plan,
                sessions = sessions,
                medicines = medicines,
                doses = doses,
            )
            val streak = Progress.streak(todayDay) { day -> statuses[day] }

            val painScores = sessions
                .filter { it.painScore != null }
                .sortedBy { it.startedAtMillis }
            fun painAverage(fromDay: Long, toDay: Long): Double? {
                val scores = painScores.filter { it.day in fromDay..toDay }.map { it.painScore!! }
                return if (scores.isEmpty()) null else scores.average()
            }

            val romTrends = sessions
                .filter { it.bestAngle != null }
                .groupBy { it.exerciseId }
                .mapNotNull { (exerciseId, measured) ->
                    if (measured.size < 2) return@mapNotNull null
                    val ordered = measured.sortedBy { it.startedAtMillis }
                    val latest = ordered.last()
                    CaregiverRomTrend(
                        exerciseId = exerciseId,
                        latestAngle = latest.bestAngle!!,
                        earlierAverageAngle = ordered.dropLast(1)
                            .map { it.bestAngle!!.toDouble() }.average().toFloat(),
                        latestDay = latest.day,
                        measuredSessions = ordered.size,
                    )
                }
                .sortedBy { it.exerciseId }

            return CaregiverSummary(
                exercisesTodayPlanned = exTodayPlanned,
                exercisesTodayDone = exTodayDone,
                medicinesTodayPlanned = medTodayPlanned,
                medicinesTodayTaken = medTodayTaken,
                exercisesWeekPlanned = exWeekPlanned,
                exercisesWeekDone = exWeekDone,
                medicinesWeekPlanned = medWeekPlanned,
                medicinesWeekTaken = medWeekTaken,
                streakDays = streak,
                lastSessionDay = sessions.maxOfOrNull { it.day },
                latestPainScore = painScores.lastOrNull()?.painScore,
                painAverageWeek = painAverage(todayDay - 6, todayDay),
                painAveragePreviousWeek = painAverage(todayDay - 13, todayDay - 7),
                sessionsWeek = sessions.count { it.day in todayDay - 6..todayDay },
                sessionsMonth = sessions.count { it.day in todayDay - 29..todayDay },
                romTrends = romTrends,
            )
        }

        private const val STREAK_WINDOW_DAYS = 730L
    }
}

/** One exercise's range of motion: latest measured best angle against earlier ones. */
data class CaregiverRomTrend(
    val exerciseId: String,
    val latestAngle: Float,
    val earlierAverageAngle: Float,
    val latestDay: Long,
    val measuredSessions: Int,
) {
    /**
     * Latest minus earlier average, in degrees. Which sign is progress depends on the
     * exercise (a bending joint improves downwards), so the dashboard shows the two
     * angles and lets the doctor read them; it does not label this better or worse.
     */
    val changeDegrees: Float get() = latestAngle - earlierAverageAngle
}
