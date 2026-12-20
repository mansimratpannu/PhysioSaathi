package com.physiosaathi.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the app knows about the distance of the activity being recorded right now.
 *
 * One of these exists for the whole app, held by AppContainer, because the thing doing the
 * measuring is a service and the thing showing it is a screen, and neither owns the other.
 *
 * It deliberately reports [measuring] separately from [metres]. Zero metres while measuring
 * means "you have not moved yet"; zero metres while not measuring means "nobody is counting",
 * and a screen that showed both as a plain 0 km would be lying in the second case.
 */
class RideTracker(private val context: Context) {

    private val tally = RideTally()

    private val _metres = MutableStateFlow(0)
    val metres: StateFlow<Int> = _metres.asStateFlow()

    private val _measuring = MutableStateFlow(false)
    val measuring: StateFlow<Boolean> = _measuring.asStateFlow()

    /** True once a usable fix has arrived, so the screen can say "looking for a signal". */
    private val _hasFix = MutableStateFlow(false)
    val hasFix: StateFlow<Boolean> = _hasFix.asStateFlow()

    private val manager get() = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val listener = LocationListener { location -> onLocation(location) }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** True when the phone has a satellite receiver switched on at all. */
    fun isAvailable(): Boolean = manager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true

    /**
     * Begin measuring. Does nothing without permission, so a caller cannot start it by
     * mistake and quietly produce no distance while believing it is counting.
     */
    @SuppressLint("MissingPermission")   // checked on the line above
    fun start() {
        if (_measuring.value) return
        if (!hasPermission()) return
        val m = manager ?: return
        tally.reset()
        _metres.value = 0
        _hasFix.value = false
        _measuring.value = true
        // One second and nothing on distance: the filtering in RideTally decides what counts,
        // and a minimum distance here would hide the standing-still case from it.
        runCatching {
            m.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, UPDATE_MS, 0f, listener, Looper.getMainLooper(),
            )
        }.onFailure { _measuring.value = false }
    }

    fun stop() {
        if (!_measuring.value) return
        _measuring.value = false
        runCatching { manager?.removeUpdates(listener) }
    }

    /** The distance of the recording that just ended, before anything resets it. */
    fun finalMetres(): Int = _metres.value

    private fun onLocation(location: Location) {
        val fix = Fix(
            latitude = location.latitude,
            longitude = location.longitude,
            // A phone that will not say how wrong it might be is treated as unusable rather
            // than as perfect, which is what a default of zero would have meant.
            accuracyM = if (location.hasAccuracy()) location.accuracy else -1f,
            atMillis = location.time,
        )
        tally.add(fix)
        if (tally.hasFix) _hasFix.value = true
        _metres.value = tally.metres.toInt()
    }

    private companion object {
        const val UPDATE_MS = 1_000L
    }
}
