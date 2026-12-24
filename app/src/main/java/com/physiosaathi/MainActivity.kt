package com.physiosaathi

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.physiosaathi.ui.components.SplashOverlay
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
                // The app builds underneath the name rather than behind a blank wait: the
                // nav host is composed straight away and the splash sits over it, so the
                // 1.1 seconds are spent loading rather than spent waiting.
                var showSplash by rememberSaveable { mutableStateOf(true) }
                PhysioNavHost()
                if (showSplash) {
                    SplashOverlay(onDone = { showSplash = false })
                }
            }
        }
    }
}
