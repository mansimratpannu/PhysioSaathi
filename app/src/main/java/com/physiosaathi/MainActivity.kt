package com.physiosaathi

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.physiosaathi.ui.navigation.PhysioNavHost
import com.physiosaathi.ui.theme.PhysioTheme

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
        setContent {
            PhysioTheme {
                PhysioNavHost()
            }
        }
    }
}
