package com.physiosaathi.domain

import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Sample medicines with two weeks of taken and missed doses, for showing the app to someone
 * (a judge, a screenshot) without a real patient's records.
 *
 * Opt-in only: nothing here runs unless somebody taps "Load sample medicines" in Settings, and
 * "Remove sample medicines" takes it all away again. The app still never prescribes: these are
 * stand-ins for what a doctor might have written on a sheet, not advice.
 *
 * While loaded, sample medicines are kept apart from the patient's own in two places:
 *  - they ring no reminders ([withoutDemo] on the plan before alarms are worked out), so a
 *    phone used for a demo does not start buzzing about tablets nobody takes;
 *  - they are left out of backups ([withoutDemo] on the snapshot), so a demo never ends up on
 *    the server as if it were somebody's history.
 */
object DemoMedicines {

    /** One sample medicine, as a patient would copy it from the doctor's sheet. */
    data class Sample(val name: String, val dose: String, val timesOfDay: List<Int>)

    /** Common after an injury or an operation. Doses are written the way a sheet says them. */
    val SAMPLES: List<Sample> = listOf(
        Sample("Paracetamol", "1 tablet after food", listOf(8 * 60 + 30, 20 * 60 + 30)),
        Sample("Calcium + Vitamin D3", "1 tablet after lunch", listOf(14 * 60)),
        Sample("Pantoprazole", "1 tablet before breakfast", listOf(7 * 60 + 30)),
    )

    /** Days of history before today. The medicine screen shows the 13 days before today. */
    const val HISTORY_DAYS = 13

    /** About one dose in eight is missed, which is what a real fortnight looks like. */
    private const val MISS_CHANCE = 0.12

    /** Fixed, so the same demo looks the same on every phone and in every screenshot. */
    private const val SEED = 2027

    /** A dose to mark as taken: which sample (index into [SAMPLES]), when, and when it was ticked. */
    data class DemoDose(val sampleIndex: Int, val day: Long, val timeOfDay: Int, val takenAtMillis: Long)

    /** The medicine rows to insert. They start [HISTORY_DAYS] days ago so the history has room. */
    fun medicines(today: Long): List<MedicineEntity> = SAMPLES.map {
        MedicineEntity(name = it.name, dose = it.dose, timesOfDay = it.timesOfDay.sorted(), startDay = today - HISTORY_DAYS)
    }

    /**
     * Doses taken, from [HISTORY_DAYS] days ago up to and including today.
     *
     * Past days: most doses taken, a few missed, and never a whole day missed (that reads as a
     * patient who stopped, not one who forgets now and then). Today: doses whose time has
     * already gone by ([nowMinuteOfDay]) are taken, later ones are still to come.
     */
    fun takenDoses(today: Long, nowMinuteOfDay: Int, zone: ZoneId): List<DemoDose> {
        val random = Random(SEED)
        val out = mutableListOf<DemoDose>()
        for (day in (today - HISTORY_DAYS) until today) {
            val dayDoses = mutableListOf<DemoDose>()
            var missedToday = 0
            val slotsToday = SAMPLES.sumOf { it.timesOfDay.size }
            SAMPLES.forEachIndexed { index, sample ->
                sample.timesOfDay.sorted().forEach { time ->
                    val miss = random.nextDouble() < MISS_CHANCE && missedToday < slotsToday - 1
                    // Ticked a little after the time, the way people do: 2 to 40 minutes late.
                    val lateBy = 2 + random.nextInt(39)
                    if (miss) {
                        missedToday++
                    } else {
                        dayDoses.add(DemoDose(index, day, time, millisAt(day, time + lateBy, zone)))
                    }
                }
            }
            out.addAll(dayDoses)
        }
        SAMPLES.forEachIndexed { index, sample ->
            sample.timesOfDay.sorted().filter { it + 5 <= nowMinuteOfDay }.forEach { time ->
                out.add(DemoDose(index, today, time, millisAt(today, time + 5, zone)))
            }
        }
        return out
    }

    /** The dose rows for [doses], once the inserted medicines have their ids ([idsBySample], same order as [SAMPLES]). */
    fun doseLogs(doses: List<DemoDose>, idsBySample: List<Long>): List<DoseLogEntity> = doses.map {
        DoseLogEntity(medicineId = idsBySample[it.sampleIndex], day = it.day, timeOfDay = it.timeOfDay, takenAtMillis = it.takenAtMillis)
    }

    /** The patient's own medicines only: drops every row whose id is in [demoIds]. */
    fun withoutDemo(medicines: List<MedicineEntity>, demoIds: Set<Long>): List<MedicineEntity> =
        if (demoIds.isEmpty()) medicines else medicines.filterNot { it.id in demoIds }

    /** A backup with the sample medicines and their doses taken out. Everything else is kept. */
    fun withoutDemo(snapshot: BackupSnapshot, demoIds: Set<Long>): BackupSnapshot =
        if (demoIds.isEmpty()) snapshot else snapshot.copy(
            medicines = snapshot.medicines.filterNot { it.id in demoIds },
            doseLogs = snapshot.doseLogs.filterNot { it.medicineId in demoIds },
        )

    private fun millisAt(day: Long, minuteOfDay: Int, zone: ZoneId): Long =
        LocalDate.ofEpochDay(day).atStartOfDay(zone).plusMinutes(minuteOfDay.toLong()).toInstant().toEpochMilli()
}
