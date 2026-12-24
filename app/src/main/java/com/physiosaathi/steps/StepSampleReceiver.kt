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
import kotlinx.coroutines.withTimeoutOrNull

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
                // The same alarm looks for a new plan from the doctor: medicine reminders go by the
                // plan on this phone, so it cannot wait until somebody opens the app. A receiver
                // has about ten seconds; a look that takes longer is tried again next time.
                withTimeoutOrNull(PLAN_CHECK_MILLIS) { container.doctorPlanSync.checkIfDue() }
            } catch (e: Exception) {
                // A missed sample costs a few steps, never the app: the next one in half an
                // hour picks up everything since the last successful reading.
                Log.e("PhysioSteps", "Step sample failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val PLAN_CHECK_MILLIS = 8_000L
    }
}
