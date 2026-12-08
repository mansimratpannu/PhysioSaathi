package com.physiosaathi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

// Calm teal colours. We do not use "dynamic colour" so the app looks the same on every phone.
private val LightColors = lightColorScheme(
    primary = Color(0xFF00796B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF4A635F),
    secondaryContainer = Color(0xFFCCE8E2),
    background = Color(0xFFF7FAF9),
    surface = Color(0xFFF7FAF9),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFB1CCC6),
    secondaryContainer = Color(0xFF334B47),
    background = Color(0xFF101413),
    surface = Color(0xFF101413),
    error = Color(0xFFF2B8B5),
)

/** Colours used for the form-status banner in the exercise session. */
object StatusColors {
    val good = Color(0xFF2E7D32)
    val warning = Color(0xFFC62828)

    /**
     * "Take care", not "stop": dark amber rather than the bright amber used for chart dots,
     * because this one has to be readable as words on a pale card.
     */
    val caution = Color(0xFF8A5100)
    val info = Color(0xFF455A64)
}

// Slightly larger body text than the default: many of our users are older patients.
private val BaseTypography = Typography()
private val PhysioTypography = BaseTypography.copy(
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
    titleMedium = BaseTypography.titleMedium.copy(fontSize = 18.sp),
)

@Composable
fun PhysioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = PhysioTypography,
        content = content,
    )
}
