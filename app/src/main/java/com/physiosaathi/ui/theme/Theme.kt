package com.physiosaathi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.physiosaathi.R

/**
 * The app's colours, taken from the icon: a red figure on black.
 *
 * Dark is the default and the design the app was drawn for. A patient may now choose light,
 * or to follow the phone, because a bright ward or sunlight outdoors beats any palette we
 * pick for them. What does NOT change with the choice is meaning: a green block means done
 * and a solid red block means stop, in both themes, so a photograph of a problem still means
 * the same thing on anyone's phone.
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
 * The light scheme, derived from the dark one rather than invented beside it.
 *
 * The rule at the top of this file still holds here, and it is harder to keep on white: on
 * black almost nothing else is red, so red reads as stop by itself. On white, red is just the
 * loudest colour on the screen. So buttons here are a deep warm brown-grey, not a tint of the
 * brand red, and the only large red block is still the pain button.
 */
private val LightColors = lightColorScheme(
    // Buttons: dark on warm white. As with the dark scheme, deliberately NOT red.
    primary = Color(0xFF4A2C2A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDAD6),
    onPrimaryContainer = Color(0xFF3B0908),

    secondary = Color(0xFF775653),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDAD6),
    onSecondaryContainer = Color(0xFF2C1513),

    tertiary = Color(0xFFB3302C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD6),
    onTertiaryContainer = Color(0xFF410002),

    background = Color(0xFFFFF8F7),
    onBackground = Color(0xFF231918),
    surface = Color(0xFFFFF8F7),
    onSurface = Color(0xFF231918),
    // Cards sit just below the background rather than being outlined, mirroring the dark scheme.
    surfaceVariant = Color(0xFFF5DDDA),
    onSurfaceVariant = Color(0xFF534341),
    surfaceContainer = Color(0xFFFCEAE7),
    surfaceContainerHigh = Color(0xFFF6E4E1),

    outline = Color(0xFF857370),
    outlineVariant = Color(0xFFD8C2BF),

    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

/** Which colours a patient has asked for. Stored; see SettingsRepository. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/**
 * The meaning-carrying colours for one theme.
 *
 * A data class rather than constants because these have to differ between light and dark in a
 * way the Material scheme cannot express. [StatusColors] reads whichever one is in force.
 */
data class StatusPalette(
    val brand: Color,
    val goodFill: Color,
    val stopFill: Color,
    val infoFill: Color,
    val stepsCard: Color,
    val good: Color,
    val warning: Color,
    val caution: Color,
    val info: Color,
    val streak: Color,
    val onStreak: Color,
)

/**
 * Fills are identical in both themes and the text colours are not, which is the whole point
 * of the two kinds. A fill is a solid block carrying WHITE text, so it must stay dark on any
 * background. A text colour is drawn straight onto the background, so it has to inverted:
 * light green on black is as unreadable on white as dark green on black is.
 */
private val DarkStatus = StatusPalette(
    brand = BrandRed,
    goodFill = Color(0xFF2E7D32),
    stopFill = Color(0xFFC62828),
    infoFill = Color(0xFF455A64),
    stepsCard = Color(0xFFD9593F),
    good = Color(0xFF7FD28A),
    warning = Color(0xFFFF8A80),
    caution = Color(0xFFFFBA73),
    info = Color(0xFFB0BEC5),
    streak = Color(0xFFFF7043),
    onStreak = Color(0xFF3E1A0A),
)

private val LightStatus = DarkStatus.copy(
    // Same fills, deliberately: a green block with white text works on either background,
    // and the pain button must not change colour between themes.
    good = Color(0xFF1B5E20),
    warning = Color(0xFFB3261E),
    caution = Color(0xFF8A5000),
    info = Color(0xFF37474F),
)

private val LocalStatusPalette = staticCompositionLocalOf { DarkStatus }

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
    val brand: Color @Composable get() = LocalStatusPalette.current.brand

    // ----- Fills: solid blocks carrying white text -----

    val goodFill: Color @Composable get() = LocalStatusPalette.current.goodFill

    /** The pain button, and the form-warning strip. Nothing else may be a large solid red. */
    val stopFill: Color @Composable get() = LocalStatusPalette.current.stopFill

    val infoFill: Color @Composable get() = LocalStatusPalette.current.infoFill

    /** The steps card. A warm block the big white figure sits on. */
    val stepsCard: Color @Composable get() = LocalStatusPalette.current.stepsCard

    // ----- Text, icons and chart marks drawn on the background -----

    val good: Color @Composable get() = LocalStatusPalette.current.good
    val warning: Color @Composable get() = LocalStatusPalette.current.warning

    /** "Take care", not "stop". */
    val caution: Color @Composable get() = LocalStatusPalette.current.caution

    val info: Color @Composable get() = LocalStatusPalette.current.info

    /**
     * The streak flame, and the number sitting inside it.
     *
     * A warm orange rather than the brand red: the flame is a small celebration, and the red
     * in this app means stop. The dark text on it is for contrast at the size the flame is
     * actually drawn, which is small. Unchanged between themes -- the flame carries its own
     * background with it.
     */
    val streak: Color @Composable get() = LocalStatusPalette.current.streak
    val onStreak: Color @Composable get() = LocalStatusPalette.current.onStreak
}

/**
 * Bundled modern sans (Noto Sans, SIL OFL — see licenses/NotoSans-OFL.txt),
 * covering Latin, Devanagari (Hindi) and Gurmukhi (Punjabi) so every script
 * renders in the same clean family instead of whatever the phone ships.
 * Bundled, not downloadable: works offline and phones home to nobody.
 * The resolver falls through the list per glyph, so Hindi text uses the
 * Devanagari faces and Punjabi the Gurmukhi faces at the same weight.
 */
private val PhysioFontFamily = FontFamily(
    Font(R.font.noto_sans_regular, FontWeight.Normal),
    Font(R.font.noto_sans_medium, FontWeight.Medium),
    Font(R.font.noto_sans_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_bold, FontWeight.Bold),
    Font(R.font.noto_sans_devanagari_regular, FontWeight.Normal),
    Font(R.font.noto_sans_devanagari_medium, FontWeight.Medium),
    Font(R.font.noto_sans_devanagari_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_devanagari_bold, FontWeight.Bold),
    Font(R.font.noto_sans_gurmukhi_regular, FontWeight.Normal),
    Font(R.font.noto_sans_gurmukhi_medium, FontWeight.Medium),
    Font(R.font.noto_sans_gurmukhi_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_gurmukhi_bold, FontWeight.Bold),
)

// Slightly larger body text than the default: many of our users are older patients.
private val BaseTypography = Typography()
private fun androidx.compose.ui.text.TextStyle.physio() = copy(fontFamily = PhysioFontFamily)
private val PhysioTypography = Typography(
    displayLarge = BaseTypography.displayLarge.physio().copy(fontWeight = FontWeight.Bold),
    displayMedium = BaseTypography.displayMedium.physio().copy(fontWeight = FontWeight.Bold),
    displaySmall = BaseTypography.displaySmall.physio().copy(fontWeight = FontWeight.SemiBold),
    headlineLarge = BaseTypography.headlineLarge.physio().copy(fontWeight = FontWeight.Bold),
    headlineMedium = BaseTypography.headlineMedium.physio().copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = BaseTypography.headlineSmall.physio().copy(fontWeight = FontWeight.SemiBold),
    titleLarge = BaseTypography.titleLarge.physio().copy(fontWeight = FontWeight.SemiBold),
    titleMedium = BaseTypography.titleMedium.physio().copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = BaseTypography.titleSmall.physio().copy(fontWeight = FontWeight.Medium),
    bodyLarge = BaseTypography.bodyLarge.physio().copy(fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = BaseTypography.bodyMedium.physio().copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = BaseTypography.bodySmall.physio(),
    labelLarge = BaseTypography.labelLarge.physio().copy(fontWeight = FontWeight.SemiBold),
    labelMedium = BaseTypography.labelMedium.physio().copy(fontWeight = FontWeight.Medium),
    labelSmall = BaseTypography.labelSmall.physio().copy(fontWeight = FontWeight.Medium),
)

/**
 * How large the words are (Settings → Theme).
 *
 * The phone's own font-size setting already scales everything, but many patients have
 * never found it, and a family member setting up the app can find this. It multiplies
 * the app's already-large text rather than replacing the system setting.
 */
enum class TextSize(val scale: Float) { NORMAL(1f), LARGE(1.15f), EXTRA_LARGE(1.3f) }

private fun Typography.scaled(scale: Float): Typography {
    if (scale == 1f) return this
    fun androidx.compose.ui.text.TextStyle.s() =
        copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    return copy(
        displayLarge = displayLarge.s(), displayMedium = displayMedium.s(),
        displaySmall = displaySmall.s(), headlineLarge = headlineLarge.s(),
        headlineMedium = headlineMedium.s(), headlineSmall = headlineSmall.s(),
        titleLarge = titleLarge.s(), titleMedium = titleMedium.s(), titleSmall = titleSmall.s(),
        bodyLarge = bodyLarge.s(), bodyMedium = bodyMedium.s(), bodySmall = bodySmall.s(),
        labelLarge = labelLarge.s(), labelMedium = labelMedium.s(), labelSmall = labelSmall.s(),
    )
}

/**
 * Whether the stick-figure demos move (Settings → Theme). Provided here, beside the
 * colours, so every demo reads the same answer without each card collecting settings.
 * The phone's own animations-off setting still wins over this.
 */
val LocalAnimationsOn = staticCompositionLocalOf { true }

@Composable
fun PhysioTheme(
    choice: ThemeChoice = ThemeChoice.DARK,
    animationsOn: Boolean = true,
    textSize: TextSize = TextSize.NORMAL,
    content: @Composable () -> Unit,
) {
    val dark = when (choice) {
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    CompositionLocalProvider(
        LocalStatusPalette provides if (dark) DarkStatus else LightStatus,
        LocalAnimationsOn provides animationsOn,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = PhysioTypography.scaled(textSize.scale),
            content = content,
        )
    }
}
