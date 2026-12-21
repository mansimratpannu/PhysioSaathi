@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.physiosaathi.ui.medicines

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PhysioDatabase
import com.physiosaathi.domain.DoseSlot
import com.physiosaathi.domain.MedicineStock
import com.physiosaathi.testing.MainDispatcherRule
import com.physiosaathi.testing.inMemoryDatabase
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

/**
 * The medicines screen: today's doses, tapping one taken (and the tablet count
 * that follows it), and the last fortnight. Real database throughout.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MedicinesViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val database: PhysioDatabase = inMemoryDatabase(ApplicationProvider.getApplicationContext())
    private val vm by lazy { MedicinesViewModel(HistoryRepository(database)) }
    private val today = todayEpochDay()

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        database.close()
    }

    private suspend fun medicine(
        name: String = "Calcium",
        times: List<Int> = listOf(480, 1_260),
        tabletsLeft: Int? = null,
        startDay: Long = today - 20,
        endDay: Long? = null,
    ): MedicineEntity {
        val row = MedicineEntity(
            name = name, dose = "1 tablet", timesOfDay = times,
            startDay = startDay, endDay = endDay, tabletsLeft = tabletsLeft,
        )
        return row.copy(id = database.planDao().insertMedicine(row))
    }

    @Test
    fun `today's doses are every active medicine at each of its times`() =
        runTest(main.dispatcher.scheduler) {
            medicine()
            medicine(name = "Old", times = listOf(600), endDay = today - 1)
            medicine(name = "Future", times = listOf(600), startDay = today + 1)

            val doses = vm.todayDoses.first { it != null }!!
            assertEquals(listOf(480, 1_260), doses.map { it.timeOfDay })
            assertTrue(doses.all { it.medicine.name == "Calcium" && !it.taken })
        }

    @Test
    fun `no medicines is an empty list, not loading forever`() = runTest(main.dispatcher.scheduler) {
        assertEquals(emptyList<DoseSlot>(), vm.todayDoses.first { it != null })
    }

    @Test
    fun `tapping a dose marks it taken, tapping again unmarks it`() = runTest(main.dispatcher.scheduler) {
        medicine()
        val slot = vm.todayDoses.first { !it.isNullOrEmpty() }!!.first { it.timeOfDay == 480 }

        vm.toggle(slot).join()
        val taken = vm.todayDoses.first { doses -> doses?.any { it.timeOfDay == 480 && it.taken } == true }!!
        assertFalse("the evening dose is untouched", taken.first { it.timeOfDay == 1_260 }.taken)

        vm.toggle(taken.first { it.timeOfDay == 480 }).join()
        vm.todayDoses.first { doses -> doses?.none { it.taken } == true }
    }

    @Test
    fun `marking taken counts a tablet down, unmarking puts it back, twice counts once`() =
        runTest(main.dispatcher.scheduler) {
            val med = medicine(tabletsLeft = 20)
            val slot = vm.todayDoses.first { !it.isNullOrEmpty() }!!.first()

            vm.toggle(slot).join()
            vm.todayDoses.first { doses -> doses?.any { it.taken } == true }
            assertEquals(19, database.planDao().getMedicine(med.id)?.tabletsLeft)

            // Marking the same dose taken again (a notification button, say) must
            // not eat a second tablet.
            HistoryRepository(database).setDoseTaken(med.id, today, 480, taken = true, nowMillis = 1)
            assertEquals(19, database.planDao().getMedicine(med.id)?.tabletsLeft)

            val takenSlot = vm.todayDoses.value!!.first { it.taken }
            vm.toggle(takenSlot).join()
            vm.todayDoses.first { doses -> doses?.none { it.taken } == true }
            assertEquals(20, database.planDao().getMedicine(med.id)?.tabletsLeft)
        }

    @Test
    fun `the tablet count never goes below zero`() = runTest(main.dispatcher.scheduler) {
        val med = medicine(tabletsLeft = 0)
        val slot = vm.todayDoses.first { !it.isNullOrEmpty() }!!.first()
        vm.toggle(slot).join()
        vm.todayDoses.first { doses -> doses?.any { it.taken } == true }
        assertEquals(0, database.planDao().getMedicine(med.id)?.tabletsLeft)
    }

    @Test
    fun `setting and clearing the tablet count`() = runTest(main.dispatcher.scheduler) {
        val med = medicine()
        vm.setTabletsLeft(med.id, 30).join()
        assertEquals(30, database.planDao().getMedicine(med.id)?.tabletsLeft)

        vm.setTabletsLeft(med.id, null).join()
        assertNull(database.planDao().getMedicine(med.id)?.tabletsLeft)

        // A negative count is a slip, stored as zero rather than as nonsense.
        vm.setTabletsLeft(med.id, -5).join()
        assertEquals(0, database.planDao().getMedicine(med.id)?.tabletsLeft)
    }

    @Test
    fun `the past fortnight is newest first and skips days with no medicines`() =
        runTest(main.dispatcher.scheduler) {
            val med = medicine(startDay = today - 3)
            database.doseDao().insert(DoseLogEntity(medicineId = med.id, day = today - 1, timeOfDay = 480, takenAtMillis = 1))
            database.doseDao().insert(DoseLogEntity(medicineId = med.id, day = today - 1, timeOfDay = 1_260, takenAtMillis = 2))
            database.doseDao().insert(DoseLogEntity(medicineId = med.id, day = today - 3, timeOfDay = 480, takenAtMillis = 3))

            val past = vm.pastDays.first { it.isNotEmpty() }
            assertEquals(listOf(today - 1, today - 2, today - 3), past.map { it.day })
            assertEquals(2, past[0].taken)
            assertEquals(2, past[0].slots.size)
            assertEquals(0, past[1].taken)
            assertEquals(1, past[2].taken)
        }

    @Test
    fun `medicines due today are listed once each for the tablet count`() {
        val calcium = MedicineEntity(id = 1, name = "Calcium", dose = "1", timesOfDay = listOf(480, 1_260), startDay = today)
        val iron = MedicineEntity(id = 2, name = "Iron", dose = "1", timesOfDay = listOf(480), startDay = today)
        val doses = listOf(
            DoseSlot(calcium, 480, taken = true),
            DoseSlot(iron, 480, taken = false),
            DoseSlot(calcium, 1_260, taken = false),
        )
        assertEquals(listOf("Calcium", "Iron"), medicinesDueToday(doses).map { it.name })
        assertTrue(medicinesDueToday(emptyList()).isEmpty())
    }

    @Test
    fun `the tablet-count field keeps digits only, four at most`() {
        assertEquals("30", tabletCountInput("30"))
        assertEquals("30", tabletCountInput(" 3a0 "))
        assertEquals("1234", tabletCountInput("12345"))
        assertEquals("", tabletCountInput("none"))
        assertEquals(30, tabletCount("30"))
        assertNull(tabletCount(""))
    }

    @Test
    fun `a low strip warns about a week before it runs out`() {
        // Two doses a day: 14 tablets is a week, 16 is not low yet.
        assertEquals(7, MedicineStock.daysLeft(tabletsLeft = 14, dosesPerDay = 2))
        assertTrue(MedicineStock.isLow(tabletsLeft = 14, dosesPerDay = 2))
        assertFalse(MedicineStock.isLow(tabletsLeft = 16, dosesPerDay = 2))
        assertFalse("not counting never warns", MedicineStock.isLow(tabletsLeft = null, dosesPerDay = 2))
        assertTrue(MedicineStock.isLow(tabletsLeft = 0, dosesPerDay = 2))
        assertEquals(Int.MAX_VALUE, MedicineStock.daysLeft(tabletsLeft = 5, dosesPerDay = 0))
        assertFalse(MedicineStock.isLow(tabletsLeft = 5, dosesPerDay = 0))
    }
}
