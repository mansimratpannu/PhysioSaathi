package com.physiosaathi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

/**
 * The app's colours, taken from the icon: a red figure on black.
 *
 * The app is always dark. It is not "dynamic colour" and it does not follow the phone's
 * light/dark setting, so every patient sees the same screens and a photograph of a problem
 * means the same thing on anyone's phone.
 *
 * ONE RULE GOVERNS THIS FILE: a large block of solid red means STOP. The patient must be able
 * to find the pain button without reading, so no ordinary button is allowed to be red. The
 * brand red is used for headings, accents and thin marks; filled buttons are light on dark,
 * which is also the strongest contrast available to an older patient.
 */
private val BrandRed = Color(0xFFE53935)

private val DarkColors = darkColorScheme(
    // Buttons: warm off-white on near-black. Deliberately NOT red -- see the rule above.
    primary = Color(0xFFEFE3E1),
    onPrimary = Color(0xFF2A1B1A),
    primaryContainer = Color(0xFF53302D),
    onPrimaryContainer = Color(0xFFFFDAD6),

    secondary = Color(0xFFE5BDB9),
    onSecondary = Color(0xFF442B28),
    secondaryContainer = Color(0xFF5D3C39),
    onSecondaryContainer = Color(0xFFFFDAD6),

    tertiary = BrandRed,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF5C1A18),
    onTertiaryContainer = Color(0xFFFFDAD6),

    background = Color(0xFF121212),
    onBackground = Color(0xFFEDE0DE),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFEDE0DE),
    // Cards sit just above the background rather than being outlined.
    surfaceVariant = Color(0xFF241E1D),
    onSurfaceVariant = Color(0xFFD5C3C1),
    surfaceContainer = Color(0xFF1E1A19),
    surfaceContainerHigh = Color(0xFF292322),

    outline = Color(0xFF9E8C8A),
    outlineVariant = Color(0xFF4C4342),

    // Errors are light enough to read as words on black; the solid red fills live in
    // StatusColors below.
    error = Color(0xFFFF8A80),
    onError = Color(0xFF5C1A18),
    errorContainer = Color(0xFF7A2420),
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * Colours that carry a meaning rather than a style.
 *
 * They come in two kinds, and mixing them up makes text unreadable:
 *
 *  - **Fills** are a solid block with WHITE text on top, so they must stay dark.
 *  - The rest are for TEXT, icons and thin chart marks drawn straight onto the near-black
 *    background, so they must stay light.
 *
 * The same colour cannot do both: dark green on black is unreadable as words, and white on
 * light green is unreadable as a label.
 */
object StatusColors {
    /** The icon's red. Headings and accents only, never a button. */
    val brand = BrandRed

    // ----- Fills: solid blocks carrying white text -----

    val goodFill = Color(0xFF2E7D32)

    /** The pain button, and the form-warning strip. Nothing else may be a large solid red. */
    val stopFill = Color(0xFFC62828)

    val infoFill = Color(0xFF455A64)

    // ----- Text, icons and chart marks on the dark background -----

    val good = Color(0xFF7FD28A)
    val warning = Color(0xFFFF8A80)

    /** "Take care", not "stop". */
    val caution = Color(0xFFFFBA73)

    /**
     * The streak flame, and the number sitting inside it.
     *
     * A warm orange rather than the brand red: the flame is a small celebration, and the red
     * in this app means stop. The dark text on it is for contrast at the size the flame is
     * actually drawn, which is small.
     */
    /** The steps card. A warm block the big white figure sits on. */
    val stepsCard = Color(0xFFD9593F)

    val streak = Color(0xFFFF7043)
    val onStreak = Color(0xFF3E1A0A)
    val info = Color(0xFFB0BEC5)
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
        colorScheme = DarkColors,
        typography = PhysioTypography,
        content = content,
    )
}
