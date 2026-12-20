package com.physiosaathi.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import com.physiosaathi.ui.theme.StatusColors

/**
 * Background artwork for the cards on Home.
 *
 * Each card gets a wash, a glow and optionally one drawn shape, chosen from what the card is
 * ABOUT rather than from a list of effects: steps get motion, accuracy gets a target, the
 * streak gets an ember, the next exercise gets a sweep towards its button. A card whose job
 * is to be read rather than glanced at gets almost nothing, which is why [PLAN] is nearly
 * bare. Making all five look alike would have been less work and would have said less.
 *
 * Three rules this file keeps, all of them about this app rather than about decoration:
 *
 * RED IS NOT DECORATION. Theme.kt reserves solid red for the STOP-PAIN button, so nothing
 * here paints a red field. The warm art uses the steps and streak colours, which are orange,
 * and never above [MAX_DARK] alpha, so it reads as a tint on the card rather than as a block
 * of colour competing with the one control a patient in pain has to find instantly.
 *
 * CONTRAST SURVIVES. The glows sit in corners and behind the dials, never under a line of
 * text, and the alpha ceilings are low enough that body text keeps its contrast against the
 * card. The people using this app include patients who are elderly or recovering, reading
 * Punjabi or Hindi they may be less at home with than the designer was: pretty is worth
 * nothing here if it costs legibility.
 *
 * NOTHING MOVES. Every layer is static. An animated background would redraw this screen
 * forever on phones that are not new, for a card whose whole job is to be read once and
 * acted on, and movement behind text is a genuine problem for some of the people this app is
 * for. Animation was asked for only where it genuinely improves things, and here it does not.
 *
 * The light theme gets roughly half the alpha of the dark one ([MAX_LIGHT] against
 * [MAX_DARK]): the same wash that reads as a whisper on near-black reads as a stain on
 * near-white.
 */
enum class CardArt {
    /** Steps: motion, travelling left to right. */
    STEPS,

    /** Accuracy: a target, centred on the dial. */
    ACCURACY,

    /** The next exercise: a sweep of energy towards the button. */
    RESUME,

    /** The streak: an ember behind the flame. */
    STREAK,

    /** Calories: heat, rising. */
    CALORIES,

    /** Medicines: calm, nothing competing with the count. */
    MEDS,

    /** Today's list: almost nothing, because this one is for reading. */
    PLAN,
}

/**
 * The strongest any art layer may be drawn, on a dark card and on a light one.
 *
 * These are not taste. The wash and the glow can both land on the same pixel, so the worst
 * case is a card tinted by the sum of the two, and the hint lines under every heading are
 * drawn in onSurfaceVariant, which starts closer to the card than the body text does. That
 * pairing was measured against every card's colours, on the darkest card the theme can give
 * (surfaceVariant) and on the lightest (the Material default container):
 *
 *     ceiling  0.20 -> 3.85:1     0.16 -> 4.33:1     0.14 -> 4.60:1
 *
 * WCAG AA wants 4.5:1 for body text, so 0.14 is the most this can carry and still be read by
 * somebody whose eyes are not the designer's. 0.20 was drawn first and looked better; it put
 * the accuracy and resume cards below the line, so it went.
 *
 * Light keeps half of that. The same wash that reads as a whisper on near-black reads as a
 * stain on near-white, and the light theme has contrast to spare either way (worst 5.98:1).
 */
private const val MAX_DARK = 0.14f
private const val MAX_LIGHT = 0.10f

/**
 * A card with [art] behind its content.
 *
 * The artwork is drawn by the Box itself rather than by a sibling composable, so it cannot
 * end up on top of the content however the caller lays it out, and it is clipped by the
 * card's own shape without anything here having to know what that shape is.
 */
@Composable
fun ArtBox(
    art: CardArt,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.cardArt(art), content = content)
}

/** Draws [art] behind whatever this modifier is applied to. */
@Composable
fun Modifier.cardArt(art: CardArt): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val ceiling = if (dark) MAX_DARK else MAX_LIGHT
    val spec = art.spec(dark, ceiling)
    return this.drawWithCache {
        // Built here rather than in the draw pass: brushes depend on the card's size, which
        // changes when the text wraps or the screen rotates, and not on every frame.
        val wash = Brush.linearGradient(
            colors = spec.wash,
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height),
        )
        val glowCentre = Offset(size.width * spec.glowAt.x, size.height * spec.glowAt.y)
        val glowRadius = size.maxDimension * spec.glowRadius
        val glow = Brush.radialGradient(
            colors = listOf(spec.glow, Color.Transparent),
            center = glowCentre,
            radius = glowRadius,
        )
        onDrawBehind {
            drawRect(wash)
            drawRect(glow)
            when (spec.shape) {
                ArtShape.NONE -> Unit
                ArtShape.WAVES -> drawWaves(spec.shapeColor, size)
                ArtShape.RINGS -> drawRings(spec.shapeColor, glowCentre, size)
                ArtShape.RISE -> drawRise(spec.shapeColor, size)
            }
        }
    }
}

/** The one drawn element a card may have on top of its wash and glow. */
private enum class ArtShape { NONE, WAVES, RINGS, RISE }

private data class ArtSpec(
    /** Corner to corner, behind everything else. */
    val wash: List<Color>,
    val glow: Color,
    /** Where the glow sits, as a fraction of the card. Kept out from under the text. */
    val glowAt: Offset,
    /** Glow radius as a fraction of the card's longest side. */
    val glowRadius: Float,
    val shape: ArtShape,
    val shapeColor: Color,
)

@Composable
private fun CardArt.spec(dark: Boolean, ceiling: Float): ArtSpec {
    val scheme = MaterialTheme.colorScheme
    val steps = StatusColors.stepsCard
    val streak = StatusColors.streak
    val info = StatusColors.info
    val good = StatusColors.good
    val caution = StatusColors.caution

    // A wash runs from a tinted corner to nothing, so the card keeps its own colour over most
    // of its area and only warms or cools at one end.
    fun wash(tint: Color, strength: Float) =
        listOf(tint.copy(alpha = ceiling * strength), Color.Transparent)

    return when (this) {
        // Travelling left to right, like the walk it counts. The glow sits low and left, the
        // waves run out from under it, and the dial at the centre keeps a clear field.
        CardArt.STEPS -> ArtSpec(
            wash = wash(steps, 1f),
            glow = steps.copy(alpha = ceiling * 0.9f),
            glowAt = Offset(0.12f, 0.88f),
            glowRadius = 0.75f,
            shape = ArtShape.WAVES,
            shapeColor = steps.copy(alpha = ceiling * 0.55f),
        )

        // Concentric rings behind the dial: a target, for the one card that measures how
        // close to right the movement was. Cool, so the pair of tiles do not read as one
        // warm block and the eye can tell them apart at a glance.
        CardArt.ACCURACY -> ArtSpec(
            wash = wash(info, 0.85f),
            glow = info.copy(alpha = ceiling * 0.8f),
            glowAt = Offset(0.5f, 0.56f),
            glowRadius = 0.62f,
            shape = ArtShape.RINGS,
            shapeColor = info.copy(alpha = ceiling * 0.5f),
        )

        // A rising curve towards the corner the button sits in. This is the card that asks
        // somebody to start, so its art leads the eye down the card rather than around it.
        CardArt.RESUME -> ArtSpec(
            wash = wash(good, 0.75f),
            glow = good.copy(alpha = ceiling * 0.7f),
            glowAt = Offset(0.88f, 0.12f),
            glowRadius = 0.8f,
            shape = ArtShape.RISE,
            shapeColor = good.copy(alpha = ceiling * 0.45f),
        )

        // An ember behind the flame, and nothing else. The day pills underneath are small and
        // carry colour of their own, so anything drawn across them would fight them.
        CardArt.STREAK -> ArtSpec(
            wash = wash(streak, 0.8f),
            glow = streak.copy(alpha = ceiling * 1f),
            glowAt = Offset(0.09f, 0.22f),
            glowRadius = 0.55f,
            shape = ArtShape.NONE,
            shapeColor = Color.Transparent,
        )

        // Heat rising off the bottom corner. Warmer than the streak's ember and weaker, so the
        // two never read as the same card when they sit in the same grid.
        CardArt.CALORIES -> ArtSpec(
            wash = wash(caution, 0.75f),
            glow = caution.copy(alpha = ceiling * 0.75f),
            glowAt = Offset(0.2f, 0.95f),
            glowRadius = 0.7f,
            shape = ArtShape.RISE,
            shapeColor = caution.copy(alpha = ceiling * 0.4f),
        )

        // Quiet on purpose. Whether a dose was taken is the kind of thing somebody checks in a
        // hurry, and a busy card slows that down.
        CardArt.MEDS -> ArtSpec(
            wash = wash(scheme.tertiary, 0.5f),
            glow = scheme.tertiary.copy(alpha = ceiling * 0.45f),
            glowAt = Offset(0.85f, 0.85f),
            glowRadius = 0.6f,
            shape = ArtShape.NONE,
            shapeColor = Color.Transparent,
        )

        // Deliberately almost nothing: a list of today's exercises is read line by line, and
        // this is the card most likely to be long. A faint lift at the top is all it gets.
        CardArt.PLAN -> ArtSpec(
            wash = wash(scheme.primary, 0.35f),
            glow = scheme.primary.copy(alpha = ceiling * 0.22f),
            glowAt = Offset(0.5f, -0.1f),
            glowRadius = 0.9f,
            shape = ArtShape.NONE,
            shapeColor = Color.Transparent,
        )
    }
}

/** Two curves running off the right edge, like something moving across the card. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWaves(color: Color, size: Size) {
    val stroke = Stroke(width = size.minDimension * 0.045f)
    repeat(2) { i ->
        val lift = size.height * (0.18f + 0.16f * i)
        val path = Path().apply {
            moveTo(-size.width * 0.1f, size.height - lift * 0.3f)
            cubicTo(
                size.width * 0.25f, size.height - lift,
                size.width * 0.6f, size.height - lift * 0.1f,
                size.width * 1.1f, size.height - lift * 0.9f,
            )
        }
        drawPath(path, color.copy(alpha = color.alpha * (1f - i * 0.35f)), style = stroke)
    }
}

/** Three rings out from the dial's centre: a target, drawn thin. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRings(
    color: Color,
    centre: Offset,
    size: Size,
) {
    val stroke = Stroke(width = size.minDimension * 0.012f)
    repeat(3) { i ->
        drawCircle(
            color = color.copy(alpha = color.alpha * (1f - i * 0.28f)),
            radius = size.minDimension * (0.34f + 0.15f * i),
            center = centre,
            style = stroke,
        )
    }
}

/** One long curve climbing from the lower left, for the card that asks somebody to begin. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRise(color: Color, size: Size) {
    val path = Path().apply {
        moveTo(-size.width * 0.05f, size.height * 1.05f)
        cubicTo(
            size.width * 0.35f, size.height * 0.95f,
            size.width * 0.6f, size.height * 0.35f,
            size.width * 1.05f, -size.height * 0.05f,
        )
    }
    drawPath(path, color, style = Stroke(width = size.minDimension * 0.05f))
}
