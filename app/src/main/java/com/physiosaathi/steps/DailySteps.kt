package com.physiosaathi.steps

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.physiosaathi.data.db.DayStepsDao
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DaySteps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Keeps a running step total for each day without watching the phone all day.
 *
 * The phone's own counter never stops, so this only has to read it now and then and keep the
 * differences. Reading happens when the app is opened, while a walk is being recorded, and on
 * a repeating alarm every half hour. There is no foreground service and no permanent
 * notification: that costs battery, and people swipe such notifications away, which would
 * silently stop the counting altogether.
 *
 * Steps are credited to the day the reading is taken. The maths and the honest limits of that
 * are in [DaySteps].
 */
class DailyStepRecorder(
    private val sensor: StepSensor,
    private val dao: DayStepsDao,
    private val settings: SettingsRepository,
    private val today: () -> Long = { LocalDate.now().toEpochDay() },
) {

    /**
     * Reads the counter and adds whatever is new to today's total.
     *
     * Safe to call as often as we like: two samples a second apart simply means the second one
     * adds nothing. Returns the day's total afterwards, or null if there was nothing to read.
     */
    suspend fun sample(): Int? {
        val raw = sensor.currentTotal() ?: return null
        val last = settings.lastStepRaw()
        val added = DaySteps.delta(raw, last)
        settings.setLastStepRaw(raw)

        val day = today()
        val existing = dao.get(day)?.steps ?: 0
        val total = existing + added.toInt()
        // Written even when nothing was added, so the day exists and the screen can show a
        // confident zero rather than an empty space that might mean "we do not know".
        dao.put(DayStepsEntity(day = day, steps = total))
        return total
    }

    fun observe(day: Long): Flow<Int> = dao.observe(day).map { it?.steps ?: 0 }

    fun observeBetween(from: Long, to: Long): Flow<List<DayStepsEntity>> = dao.observeBetween(from, to)

    suspend fun getBetween(from: Long, to: Long): List<DayStepsEntity> = dao.getBetween(from, to)
}

/**
 * The repeating alarm that takes a reading every half hour.
 *
 * Inexact and non-waking on purpose. The steps are counted by the phone whether or not we are
 * listening, so there is nothing to miss by waiting until it is awake anyway — and waking a
 * phone every half hour to read a number it is already keeping would be a waste of a battery.
 */
object StepSampling {

    /** Half an hour: small enough that few steps land on the wrong day, cheap enough to ignore. */
    val INTERVAL_MS: Long = AlarmManager.INTERVAL_HALF_HOUR

    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + INTERVAL_MS,
            INTERVAL_MS,
            pending(context),
        )
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context))
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, StepSampleReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private const val REQUEST_CODE = 9_201
}
