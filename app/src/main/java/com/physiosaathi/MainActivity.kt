package com.physiosaathi

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.physiosaathi.ui.navigation.PhysioNavHost
import com.physiosaathi.ui.theme.PhysioTheme
import com.physiosaathi.ui.theme.ThemeChoice
import com.physiosaathi.ui.theme.isDark
import kotlinx.coroutines.flow.map

/**
 * The only Activity in the app. Every screen is a Compose function shown inside it.
 *
 * It extends AppCompatActivity (not ComponentActivity) because the in-app language
 * picker uses AppCompatDelegate.setApplicationLocales(), which needs AppCompat.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        holdLaunchScreen()
        val settings = (application as PhysioApp).container.settingsRepository.settings
        val themeChoice = settings.map { it.theme }
        val animationsOn = settings.map { it.animationsOn }
        val textSize = settings.map { it.textSize }
        setContent {
            // Light until the stored choice arrives, which is the default anyway. Starting from
            // dark here would flash black on every launch for everybody who never changed it.
            val choice by themeChoice.collectAsState(initial = ThemeChoice.LIGHT)
            val animations by animationsOn.collectAsState(initial = true)
            val text by textSize.collectAsState(initial = com.physiosaathi.ui.theme.TextSize.NORMAL)
            // The clock and battery at the top follow the APP's theme, not the phone's. Left to
            // itself Android asks the phone, and a phone in dark mode would draw them white on
            // this app's pale page.
            val dark = choice.isDark()
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            PhysioTheme(choice, animationsOn = animations, textSize = text) {
                PhysioNavHost(onReady = { ready = true })
            }
        }
    }

    /** The first page is known and can be drawn. */
    private var ready = false

    /**
     * Keeps Android's own launch screen up until there is a page to show, instead of drawing an
     * empty one. There used to be a second launch screen of our own after it, on a timer, which
     * made every opening of the app more than a second slower than it had to be.
     *
     * Not for longer than [LAUNCH_LIMIT_MS]: an app that never appears is worse than a blank page.
     */
    private fun holdLaunchScreen() {
        val content = findViewById<View>(android.R.id.content)
        val since = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready && SystemClock.uptimeMillis() - since < LAUNCH_LIMIT_MS) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private companion object {
        const val LAUNCH_LIMIT_MS = 3_000L
    }
}
