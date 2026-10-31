package com.physiosaathi.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Opens another screen (system settings, share sheet...) without crashing if this phone
 * does not have it (some phone makers remove settings pages). Returns false if it failed.
 */
fun Context.startActivitySafely(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    Log.w("Intents", "No app can open $intent", e)
    false
} catch (e: SecurityException) {
    Log.w("Intents", "Not allowed to open $intent", e)
    false
}
