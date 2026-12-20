package com.physiosaathi.location

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.physiosaathi.MainActivity
import com.physiosaathi.PhysioApp
import com.physiosaathi.R

/**
 * Keeps measuring while the phone is in a pocket.
 *
 * This exists because of a difference between the two sensors. The step counter is a piece of
 * hardware that goes on counting while the phone sleeps, so the app can ask it for a total
 * afterwards and miss nothing. Satellites give no such total: if nobody is listening while the
 * screen is off, those minutes are simply gone. Android will not let an ordinary app listen in
 * the background either, and it is right not to -- so the app says what it is doing, in a
 * notification the patient can see for as long as it is doing it.
 *
 * It is a foreground service for exactly as long as one activity is being recorded, and not a
 * second longer. Nothing here runs on its own, nothing starts at boot, and there is no
 * background location permission: close the recording and the listening stops.
 */
class RideService : Service() {

    private val tracker: RideTracker get() = (application as PhysioApp).container.rideTracker

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                tracker.stop()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                createChannel()
                startInForeground()
                tracker.start()
            }
        }
        // Not sticky: if Android kills this to save memory, restarting it later would begin
        // measuring again halfway through, with a gap nobody could see in the figure. Better
        // that the distance stops than that it silently misses a mile.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tracker.stop()
        super.onDestroy()
    }

    private fun startInForeground() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_activity_walk)
            .setContentTitle(getString(R.string.ride_notification_title))
            .setContentText(getString(R.string.ride_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(ID, notification)
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            // Low importance: it has to be visible, because Android requires it and because
            // the patient should know the satellites are on, but it must not make a sound
            // every time somebody goes for a walk.
            NotificationChannel(CHANNEL, getString(R.string.channel_ride), NotificationManager.IMPORTANCE_LOW),
        )
    }

    companion object {
        private const val CHANNEL = "ride_measuring"
        private const val ID = 3000
        private const val ACTION_STOP = "com.physiosaathi.STOP_RIDE"

        fun start(context: Context) {
            val intent = Intent(context, RideService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, RideService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
