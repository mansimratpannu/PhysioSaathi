package com.physiosaathi.domain

import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DemoMedicinesTest {

    private val today = 20_000L
    private val zone = ZoneId.of("Asia/Kolkata")
    private val slotsPerDay = DemoMedicines.SAMPLES.sumOf { it.timesOfDay.size }

    @Test
    fun `sample medicines start two weeks back so the history has room`() {
        val meds = DemoMedicines.medicines(today)
        assertEquals(DemoMedicines.SAMPLES.size, meds.size)
        meds.forEach {
            assertEquals(today - DemoMedicines.HISTORY_DAYS, it.startDay)
            assertEquals(null, it.endDay)
            assertTrue(it.timesOfDay.isNotEmpty())
            assertEquals(it.timesOfDay.sorted(), it.timesOfDay)
            assertEquals(0L, it.id)   // ids come from the database
        }
    }

    @Test
    fun `history has mostly taken doses, some missed, and no day missed entirely`() {
        val doses = DemoMedicines.takenDoses(today, nowMinuteOfDay = 0, zone = zone)
        val past = doses.filter { it.day < today }
        val pastSlots = DemoMedicines.HISTORY_DAYS * slotsPerDay
        assertTrue("some doses missed", past.size < pastSlots)
        assertTrue("most doses taken", past.size >= pastSlots * 0.75)
        for (day in (today - DemoMedicines.HISTORY_DAYS) until today) {
            assertTrue("day $day has a dose", past.any { it.day == day })
        }
        assertTrue(doses.all { it.day in (today - DemoMedicines.HISTORY_DAYS)..today })
    }

    @Test
    fun `every taken dose matches a real time of its medicine and is ticked after that time`() {
        val doses = DemoMedicines.takenDoses(today, nowMinuteOfDay = 24 * 60, zone = zone)
        doses.forEach { d ->
            val sample = DemoMedicines.SAMPLES[d.sampleIndex]
            assertTrue(d.timeOfDay in sample.timesOfDay)
            val dueAt = java.time.LocalDate.ofEpochDay(d.day).atStartOfDay(zone)
                .plusMinutes(d.timeOfDay.toLong()).toInstant().toEpochMilli()
            assertTrue(d.takenAtMillis > dueAt)
        }
        // No slot is ticked twice (the table allows one row per medicine, day and time).
        assertEquals(doses.size, doses.map { Triple(it.sampleIndex, it.day, it.timeOfDay) }.toSet().size)
    }

    @Test
    fun `today only the doses whose time has passed are taken`() {
        val early = DemoMedicines.takenDoses(today, nowMinuteOfDay = 6 * 60, zone = zone)
        assertTrue(early.none { it.day == today })

        val late = DemoMedicines.takenDoses(today, nowMinuteOfDay = 23 * 60 + 59, zone = zone)
        assertEquals(slotsPerDay, late.count { it.day == today })

        val noon = DemoMedicines.takenDoses(today, nowMinuteOfDay = 12 * 60, zone = zone)
        assertTrue(noon.filter { it.day == today }.all { it.timeOfDay < 12 * 60 })
    }

    @Test
    fun `the same demo every time`() {
        assertEquals(
            DemoMedicines.takenDoses(today, 600, zone),
            DemoMedicines.takenDoses(today, 600, zone),
        )
    }

    @Test
    fun `dose rows point at the ids the database gave the medicines`() {
        val doses = DemoMedicines.takenDoses(today, 24 * 60, zone)
        val ids = listOf(41L, 42L, 43L)
        val logs = DemoMedicines.doseLogs(doses, ids)
        assertEquals(doses.size, logs.size)
        logs.zip(doses).forEach { (log, dose) ->
            assertEquals(ids[dose.sampleIndex], log.medicineId)
            assertEquals(dose.day, log.day)
            assertEquals(dose.timeOfDay, log.timeOfDay)
        }
    }

    @Test
    fun `sample medicines are left out of reminders but the patient's own stay`() {
        val own = MedicineEntity(id = 1, name = "Own", dose = "", timesOfDay = listOf(480), startDay = 0)
        val sample = own.copy(id = 7, name = "Sample")
        assertEquals(listOf(own), DemoMedicines.withoutDemo(listOf(own, sample), setOf(7L)))
        assertEquals(listOf(own, sample), DemoMedicines.withoutDemo(listOf(own, sample), emptySet()))
    }

    @Test
    fun `a backup never carries the sample medicines or their doses`() {
        val own = MedicineEntity(id = 1, name = "Own", dose = "", timesOfDay = listOf(480), startDay = 0)
        val sample = own.copy(id = 7, name = "Sample")
        val exercise = PlanExerciseEntity(id = 3, exerciseId = "knee", side = Side.LEFT, sets = 2, repsPerSet = 10, timesPerDay = 2, startDay = 0)
        val snapshot = BackupSnapshot(
            planExercises = listOf(exercise),
            medicines = listOf(own, sample),
            doseLogs = listOf(
                DoseLogEntity(id = 1, medicineId = 1, day = 5, timeOfDay = 480, takenAtMillis = 1),
                DoseLogEntity(id = 2, medicineId = 7, day = 5, timeOfDay = 480, takenAtMillis = 1),
            ),
        )
        val cleaned = DemoMedicines.withoutDemo(snapshot, setOf(7L))
        assertEquals(listOf(own), cleaned.medicines)
        assertEquals(listOf(1L), cleaned.doseLogs.map { it.medicineId })
        assertEquals(listOf(exercise), cleaned.planExercises)
        assertEquals(snapshot, DemoMedicines.withoutDemo(snapshot, emptySet()))
    }

    @Test
    fun `sample doses read like a sheet, not a prescription with strengths`() {
        DemoMedicines.SAMPLES.forEach {
            assertFalse(it.name.contains("mg", ignoreCase = true))
            assertFalse(it.dose.contains("mg", ignoreCase = true))
        }
    }
}
