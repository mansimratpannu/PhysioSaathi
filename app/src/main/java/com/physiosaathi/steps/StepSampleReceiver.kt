package com.physiosaathi.steps

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.physiosaathi.PhysioApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Takes a step reading when the repeating alarm fires.
 *
 * Does nothing visible: no notification, no screen. It reads a number the phone is already
 * keeping and writes it down, which is the whole of the all-day counting.
 */
class StepSampleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as PhysioApp).container
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                container.dailySteps.sample()
            } catch (e: Exception) {
                // A missed sample costs a few steps, never the app: the next one in half an
                // hour picks up everything since the last successful reading.
                Log.e("PhysioSteps", "Step sample failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
