package com.physiosaathi.steps

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.callbackFlow

/**
 * The phone's own pedometer.
 *
 * Counting steps from the accelerometer ourselves would drain the battery and get it wrong;
 * every phone that can do this at all has a low-power chip that counts steps whether or not the
 * screen is on. We read that chip and nothing else — no location, no network, no third-party
 * fitness service.
 *
 * Two sensors can do the job:
 *  - STEP_COUNTER gives a running total since the phone started. This is the one we want: if
 *    Android stops delivering events for a moment, the next reading still contains the steps
 *    taken in between.
 *  - STEP_DETECTOR fires once per step and counts nothing. Used only when the first is absent,
 *    and it loses any step taken while the app is asleep.
 *
 * Plenty of cheap phones have neither, which is why [availability] exists: the walk screen says
 * so plainly instead of showing a counter stuck at zero.
 */
class StepSensor(private val context: Context) {

    private val manager: SensorManager? =
        ContextCompat.getSystemService(context, SensorManager::class.java)

    private val counter: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val detector: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    /** Why the step screen cannot work, or that it can. */
    enum class Availability {
        READY,

        /** The phone has no pedometer at all. Nothing we can do about it. */
        NO_SENSOR,

        /** The phone can, but the patient has not allowed activity recognition yet. */
        NEEDS_PERMISSION,
    }

    val hasSensor: Boolean get() = counter != null || detector != null

    /**
     * Android 10 and later put the step counter behind a permission, because a step count says
     * something about a person's movements. Older versions need nothing.
     */
    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun availability(): Availability = when {
        !hasSensor -> Availability.NO_SENSOR
        !hasPermission() -> Availability.NEEDS_PERMISSION
        else -> Availability.READY
    }

    /**
     * Readings from the phone, as a running total of steps since it started.
     *
     * With only a detector to work with, we count the events ourselves and present the same
     * shape, so [com.physiosaathi.domain.StepTally] does not care which sensor is underneath.
     *
     * The listener is unregistered as soon as nobody is collecting, so a forgotten walk screen
     * cannot keep a sensor awake.
     */
    fun totals(): Flow<Long> = callbackFlow {
        val sensorManager = manager
        val sensor = counter ?: detector
        if (sensorManager == null || sensor == null) {
            close()
            return@callbackFlow
        }
        var detected = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val value = when (event.sensor.type) {
                    Sensor.TYPE_STEP_COUNTER -> event.values.firstOrNull()?.toLong() ?: return
                    Sensor.TYPE_STEP_DETECTOR -> {
                        // One event can stand for more than one step after a gap.
                        detected += (event.values.firstOrNull() ?: 1f).toLong().coerceAtLeast(1L)
                        detected
                    }
                    else -> return
                }
                trySend(value)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }

    /**
     * One reading of the running total, or null if none arrives.
     *
     * The counter reports only when it feels like it, so a listener can sit quiet for a while
     * on a phone that is not moving; the wait is bounded rather than open-ended because this
     * is called from a background sample that must not hang.
     */
    suspend fun currentTotal(): Long? =
        if (availability() != Availability.READY) {
            null
        } else {
            withTimeoutOrNull(SAMPLE_TIMEOUT_MS) { totals().firstOrNull() }
        }

    companion object {
        /** Long enough for a sleepy sensor, short enough not to hold up a background job. */
        private const val SAMPLE_TIMEOUT_MS = 5_000L

        /**
         * Held in a constant so the screen and the manifest cannot drift apart.
         *
         * Written out rather than taken from `Manifest.permission`, because that field only
         * exists from API 29 and this app runs from API 26. The value is a string that has
         * never changed, and [hasPermission] already treats anything older than 29 as allowed.
         */
        const val PERMISSION = "android.permission.ACTIVITY_RECOGNITION"
    }
}
