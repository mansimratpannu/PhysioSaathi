package com.physiosaathi.ui.theme

import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.annotation.FontRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.physiosaathi.R

/**
 * The app's colours, shapes and type. DESIGN.md explains how to use them.
 *
 * White cards on a cool, pale page, one deep green card for what matters most, and evergreen for
 * buttons. Light is the default; dark is a full second theme a patient can choose. What does
 * NOT change with the choice is meaning: a green block means done and a solid red block means
 * stop, in both, so a photograph of a problem means the same thing on anyone's phone.
 *
 * ONE RULE GOVERNS THIS FILE: a large block of solid red means STOP. The patient must be able
 * to find the pain button without reading, so no ordinary button is allowed to be red. The
 * brand red is for the logo and nothing else.
 */
private val BrandRed = Color(0xFFE53935)

internal val LightColors = lightColorScheme(
    // Evergreen. Buttons, selected tabs, the patient's own line on a chart.
    primary = Color(0xFF0E3B34),
    onPrimary = Color(0xFFFFFFFF),
    // Sage: whatever is chosen, and the circle behind an icon.
    primaryContainer = Color(0xFFDDEFE6),
    onPrimaryContainer = Color(0xFF10231F),

    // The soft button.
    secondary = Color(0xFF4A5D58),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2EBE7),
    onSecondaryContainer = Color(0xFF10231F),

    tertiary = Color(0xFF1D6F60),
    onTertiary = Color(0xFFFFFFFF),
    // Sand: reminders and gentle warnings.
    tertiaryContainer = Color(0xFFF8EEDA),
    onTertiaryContainer = Color(0xFF10231F),

    background = Color(0xFFF1F5F3),
    onBackground = Color(0xFF10231F),
    surface = Color(0xFFF1F5F3),
    onSurface = Color(0xFF10231F),
    // A quiet fill INSIDE a white card. On the page itself it would all but vanish.
    surfaceVariant = Color(0xFFEBF1EE),
    onSurfaceVariant = Color(0xFF4A5D58),
    // Everything that sits on the page is white: cards, sheets, dialogs, fields. Material
    // spreads those over five roles, and leaving any out lets its default lilac through.
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE2EBE7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    surfaceTint = Color(0xFF0E3B34),

    outline = Color(0xFF70827D),
    outlineVariant = Color(0xFFDAE3DF),

    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBE6E1),
    onErrorContainer = Color(0xFF410E0B),
)

/** The same roles on a near-black green. The tints go deep, so the words on them are light. */
internal val DarkColors = darkColorScheme(
    primary = Color(0xFFC9F2DF),
    onPrimary = Color(0xFF0A2D27),
    primaryContainer = Color(0xFF1C3A33),
    onPrimaryContainer = Color(0xFFEAF2EF),

    secondary = Color(0xFFB4C4BF),
    onSecondary = Color(0xFF10231F),
    secondaryContainer = Color(0xFF26332F),
    onSecondaryContainer = Color(0xFFEAF2EF),

    tertiary = Color(0xFF9FE3C4),
    onTertiary = Color(0xFF0A2D27),
    tertiaryContainer = Color(0xFF3A3120),
    onTertiaryContainer = Color(0xFFEAF2EF),

    background = Color(0xFF0B1110),
    onBackground = Color(0xFFEAF2EF),
    surface = Color(0xFF0B1110),
    onSurface = Color(0xFFEAF2EF),
    surfaceVariant = Color(0xFF222D2A),
    onSurfaceVariant = Color(0xFFB4C4BF),
    surfaceBright = Color(0xFF222D2A),
    surfaceDim = Color(0xFF0B1110),
    surfaceContainerLowest = Color(0xFF151D1B),
    surfaceContainerLow = Color(0xFF151D1B),
    surfaceContainer = Color(0xFF151D1B),
    surfaceContainerHigh = Color(0xFF151D1B),
    surfaceContainerHighest = Color(0xFF151D1B),
    surfaceTint = Color(0xFFC9F2DF),

    outline = Color(0xFF82958F),
    outlineVariant = Color(0xFF2C3936),

    // Light enough to read as words on black; the solid red fills live in StatusColors below.
    error = Color(0xFFFF8A80),
    onError = Color(0xFF5C1A18),
    errorContainer = Color(0xFF5A2B29),
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * What the roles mean INSIDE a [PanelTone.DEEP] panel, in either theme: white words, a mint button.
 *
 * Only [PanelTheme] puts this in force, so a button or a bar needs no colours of its own to sit
 * on the deep green.
 */
internal val DeepColors = DarkColors.copy(
    primaryContainer = Color(0xFF1F5A4E),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF1F5A4E),
    onSecondaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFF0E3B34),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0E3B34),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF184A41),
    onSurfaceVariant = Color(0xFFBEDACF),
    surfaceContainer = Color(0xFF184A41),
    outline = Color(0xFF8DB5A8),
    outlineVariant = Color(0xFF2F6257),
)

/** Which colours a patient has asked for. Stored; see SettingsRepository. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Whether this choice means dark right now, which for SYSTEM is up to the phone. */
@Composable
fun ThemeChoice.isDark(): Boolean = when (this) {
    ThemeChoice.DARK -> true
    ThemeChoice.LIGHT -> false
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
}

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
    val partialFill: Color,
    val onPartialFill: Color,
    val missedFill: Color,
    val onMissedFill: Color,
    /** The one strong card of a screen. */
    val deep: Color,
    val good: Color,
    val warning: Color,
    val caution: Color,
    val info: Color,
    val streak: Color,
    val onStreak: Color,
)

/**
 * The fills carrying WHITE text are identical in both themes and the text colours are not,
 * which is the whole point of the two kinds. A fill is a solid block, so it must stay dark on
 * any background. A text colour is drawn straight onto the background, so it has to invert:
 * light green on black is as unreadable on white as dark green on black is.
 */
internal val LightStatus = StatusPalette(
    brand = BrandRed,
    goodFill = Color(0xFF1F7A5C),
    stopFill = Color(0xFFC62828),
    infoFill = Color(0xFF3B5650),
    partialFill = Color(0xFFF3C877),
    onPartialFill = Color(0xFF1F1F1F),
    // Pale, not red: a day that was missed is not an emergency.
    missedFill = Color(0xFFF4DAD3),
    onMissedFill = Color(0xFF1F1F1F),
    deep = Color(0xFF0E3B34),
    good = Color(0xFF17614A),
    warning = Color(0xFFB3261E),
    caution = Color(0xFF8A4B00),
    info = Color(0xFF35514A),
    streak = Color(0xFFF2A65A),
    onStreak = Color(0xFF3E1A0A),
)

internal val DarkStatus = LightStatus.copy(
    missedFill = Color(0xFF5C403A),
    onMissedFill = Color(0xFFF2F2F2),
    good = Color(0xFF8ADBB8),
    warning = Color(0xFFFF9E95),
    caution = Color(0xFFFFBA73),
    info = Color(0xFFB4C4BF),
)

private val LocalStatusPalette = staticCompositionLocalOf { LightStatus }

/**
 * Colours that carry a meaning rather than a style.
 *
 * They come in two kinds, and mixing them up makes text unreadable:
 *
 *  - **Fills** are a solid block with words on top. Each has its own partner for the words:
 *    white for good, stop and info, and the matching `on...` colour for partial and missed.
 *  - The rest are for TEXT, icons and thin chart marks drawn straight onto a card or the page.
 *
 * The same colour cannot do both: dark green on black is unreadable as words, and white on
 * light green is unreadable as a label.
 */
object StatusColors {
    /** The logo's red, for the logo only. Headings are ink. */
    val brand: Color @Composable get() = LocalStatusPalette.current.brand

    // ----- Fills: solid blocks carrying words -----

    val goodFill: Color @Composable get() = LocalStatusPalette.current.goodFill

    /** The pain button, and the form-warning strip. Nothing else may be a large solid red. */
    val stopFill: Color @Composable get() = LocalStatusPalette.current.stopFill

    val infoFill: Color @Composable get() = LocalStatusPalette.current.infoFill

    /** Some of the plan was done, or some pain was reported. */
    val partialFill: Color @Composable get() = LocalStatusPalette.current.partialFill
    val onPartialFill: Color @Composable get() = LocalStatusPalette.current.onPartialFill

    val missedFill: Color @Composable get() = LocalStatusPalette.current.missedFill
    val onMissedFill: Color @Composable get() = LocalStatusPalette.current.onMissedFill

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
 * The colour of a card. DESIGN.md says what each is for.
 *
 * Words take the ordinary text colour on all of them, so a panel can change tone without anything
 * inside it changing. On [DEEP] that works because [PanelTheme] changes what the ordinary colour is.
 */
enum class PanelTone {
    WHITE, DEEP, SAGE, SAND;

    val container: Color
        @Composable get() = when (this) {
            WHITE -> MaterialTheme.colorScheme.surfaceContainer
            DEEP -> LocalStatusPalette.current.deep
            SAGE -> MaterialTheme.colorScheme.primaryContainer
            SAND -> MaterialTheme.colorScheme.tertiaryContainer
        }

    companion object {
        // Until every screen has moved to the new tones.
        val LAVENDER = SAGE
        val MINT = SAGE
        val BLUSH = SAND
        val PEACH = SAND
    }
}

/** The card things are being drawn on, so that a button can stand out from it. */
val LocalPanelTone = staticCompositionLocalOf { PanelTone.WHITE }

/** The colours that go with a panel of this [tone], for everything in it. */
@Composable
fun PanelTheme(tone: PanelTone, content: @Composable () -> Unit) {
    if (tone != PanelTone.DEEP) return CompositionLocalProvider(LocalPanelTone provides tone, content = content)
    CompositionLocalProvider(LocalPanelTone provides tone, LocalStatusPalette provides DarkStatus) {
        MaterialTheme(DeepColors, MaterialTheme.shapes, MaterialTheme.typography) { content() }
    }
}

/** Whether cards stand on a shadow. On a dark page one cannot be seen, so they get a thin edge. */
val LocalCardShadow = staticCompositionLocalOf { true }

/**
 * Everything is rounded. Buttons are full pills already; these are the rest.
 *
 * Material hands these out by role: chips and menus take the small ones, cards take medium,
 * dialogs and sheets take extra large.
 */
private val PhysioShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Plus Jakarta Sans for English, Anek for Hindi and Punjabi. Both SIL OFL, see licenses/.
 *
 * One family per language and not one list of them all: Compose picks a font by weight and does
 * not look through a family for the one that has the letter. Both Aneks have Latin letters too, so
 * a name or a dose written in English matches the Hindi around it. Bundled, not downloadable: it
 * works offline and phones home to nobody. Each file holds every weight.
 */
@OptIn(ExperimentalTextApi::class)
private fun family(@FontRes file: Int) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(file, weight, variationSettings = FontVariation.Settings(weight, FontStyle.Normal))
    },
)

private val English = family(R.font.plus_jakarta_sans)
private val Hindi = family(R.font.anek_devanagari)
private val Punjabi = family(R.font.anek_gurmukhi)

/**
 * Anek keeps much more room below its letters than above them, so words sat visibly high in every
 * button and circle. This puts the spare height of a line above the letters instead.
 */
private val LowerInLine = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None)

/**
 * The sizes. Few of them, and far enough apart that a page has an obvious order to be read in.
 *
 * Large headings are drawn a touch closer together in English only: the letters of Hindi and
 * Punjabi hang from a joined top line, and tightening them breaks it. Material spreads its body
 * text apart, which looks loose in every one of these fonts, so nothing here does.
 */
private fun typography(language: String): Typography {
    val font = when (language) {
        "hi" -> Hindi
        "pa" -> Punjabi
        else -> English
    }
    val english = font === English
    fun style(size: Int, line: Int, weight: FontWeight, tighten: Double = 0.0) = TextStyle(
        fontFamily = font,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = if (english) tighten.sp else 0.sp,
        lineHeightStyle = if (english) null else LowerInLine,
    )
    val strong = FontWeight.SemiBold
    return Typography(
        displayLarge = style(56, 62, strong, -1.5),
        displayMedium = style(44, 50, strong, -1.0),
        displaySmall = style(34, 40, strong, -0.6),
        headlineLarge = style(29, 36, strong, -0.4),
        headlineMedium = style(25, 32, strong, -0.3),
        headlineSmall = style(22, 28, strong, -0.2),
        titleLarge = style(20, 26, strong, -0.1),
        titleMedium = style(17, 23, strong),
        titleSmall = style(15, 20, strong),
        bodyLarge = style(17, 25, FontWeight.Normal),
        bodyMedium = style(15, 21, FontWeight.Normal),
        bodySmall = style(13, 18, FontWeight.Normal),
        labelLarge = style(16, 22, strong),
        labelMedium = style(13, 18, FontWeight.Medium),
        labelSmall = style(12, 16, FontWeight.Medium),
    )
}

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
    fun TextStyle.s() =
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
    choice: ThemeChoice = ThemeChoice.LIGHT,
    animationsOn: Boolean = true,
    textSize: TextSize = TextSize.NORMAL,
    content: @Composable () -> Unit,
) {
    val dark = choice.isDark()
    val language = LocalConfiguration.current.locales[0].language
    CompositionLocalProvider(
        LocalStatusPalette provides if (dark) DarkStatus else LightStatus,
        LocalAnimationsOn provides animationsOn,
        LocalCardShadow provides !dark,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            shapes = PhysioShapes,
            typography = remember(language, textSize) { typography(language).scaled(textSize.scale) },
            content = content,
        )
    }
}
