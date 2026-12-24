package com.physiosaathi.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every pair of colours that carries words, in both themes, at 4.5 to 1 or better.
 *
 * The design this app follows prints pale grey captions that many of these patients could not
 * read. Ours are darker, and this keeps them that way. DESIGN.md: add a line when you add a pair.
 */
class ThemeContrastTest {

    @Test fun light() = check("light", LightColors, LightStatus)

    @Test fun dark() = check("dark", DarkColors, DarkStatus)

    /** A deep card brings its own colours, the same in both themes. */
    @Test fun deep() {
        listOf("light" to LightStatus, "dark" to DarkStatus).forEach { (theme, s) ->
            val c = DeepColors
            val bad = listOf(
                Triple("main text", c.onSurface, s.deep),
                Triple("secondary text", c.onSurfaceVariant, s.deep),
                Triple("error", c.error, s.deep),
                Triple("button", c.onPrimary, c.primary),
                Triple("soft button", c.onPrimaryContainer, c.primaryContainer),
                Triple("quiet box", c.onSurfaceVariant, c.surfaceVariant),
                Triple("inner card", c.onSurface, c.surfaceContainer),
            ).filter { (_, front, back) -> contrast(front, back) < 4.5f }.map { it.first }
            assertTrue("$theme deep: $bad", bad.isEmpty())
        }
    }

    private fun check(theme: String, c: ColorScheme, s: StatusPalette) {
        val panels = mapOf(
            "page" to c.background,
            "white" to c.surfaceContainer,
            "quiet" to c.surfaceVariant,
            "sage" to c.primaryContainer,
            "sand" to c.tertiaryContainer,
        )
        val words = mapOf(
            "main text" to c.onSurface,
            "secondary text" to c.onSurfaceVariant,
            "good" to s.good,
            "warning" to s.warning,
            "caution" to s.caution,
            "info" to s.info,
            "error" to c.error,
        )
        val pairs = panels.flatMap { (pn, p) -> words.map { (wn, w) -> Triple("$wn on $pn", w, p) } } + listOf(
            Triple("ink button", c.onPrimary, c.primary),
            Triple("quiet button", c.onPrimaryContainer, c.primaryContainer),
            Triple("soft button", c.onSecondaryContainer, c.secondaryContainer),
            Triple("good fill", Color.White, s.goodFill),
            Triple("stop fill", Color.White, s.stopFill),
            Triple("info fill", Color.White, s.infoFill),
            Triple("partial fill", s.onPartialFill, s.partialFill),
            Triple("missed fill", s.onMissedFill, s.missedFill),
            Triple("streak", s.onStreak, s.streak),
        )
        val bad = pairs.mapNotNull { (name, front, back) ->
            contrast(front, back).takeIf { it < 4.5f }?.let { "$theme: $name is %.2f".format(it) }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        // A field's outline is not words, but it is the only edge a white box on a white card has.
        assertTrue("$theme: field outline", contrast(c.outline, c.surfaceContainer) >= 3f)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
