package com.physiosaathi

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.physiosaathi.ui.components.SplashOverlay
import com.physiosaathi.ui.navigation.PhysioNavHost
import com.physiosaathi.ui.theme.PhysioTheme
import com.physiosaathi.ui.theme.ThemeChoice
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
        val themeChoice = (application as PhysioApp).container.settingsRepository.settings
            .map { it.theme }
        setContent {
            // Dark until the stored choice arrives, which is the default anyway. Starting from
            // light here would flash white on every launch for everybody who never changed it.
            val choice by themeChoice.collectAsState(initial = ThemeChoice.DARK)
            PhysioTheme(choice) {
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
