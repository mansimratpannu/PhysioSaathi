package com.physiosaathi.ui.components

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.physiosaathi.ui.theme.LocalAnimationsOn

/*
 * How things move. DESIGN.md section 8 says when.
 *
 * Every animation in the app comes from here, so that Settings -> Theme -> animations off stops
 * all of them. The phone's own "remove animations" setting is obeyed by Compose itself.
 *
 * The moving values are handed on as State and read while drawing, never while composing: a
 * value read in a composable rebuilds that composable on every frame.
 */

private const val ENTER_MS = 240
private const val EXIT_MS = 120

/** For something that moves or grows. Settles without a bounce. */
@Composable
fun <T> moveSpec(): FiniteAnimationSpec<T> =
    if (LocalAnimationsOn.current) spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow) else snap()

/** For a change of colour or of content in place. */
@Composable
fun <T> fadeSpec(): FiniteAnimationSpec<T> = if (LocalAnimationsOn.current) tween(180) else snap()

/** A card shrinks slightly under the finger, so a tap is answered before the next page arrives. */
@Composable
fun Modifier.pressedScale(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.975f else 1f, moveSpec(), label = "pressed")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/**
 * A figure on a chart growing to its value the first time it is seen. Coming back to the page
 * finds it already there.
 */
@Composable
fun growTo(target: Float): State<Float> {
    val animated = LocalAnimationsOn.current
    var shown by rememberSaveable { mutableFloatStateOf(if (animated) 0f else target) }
    LaunchedEffect(target) { shown = target }
    return animateFloatAsState(
        shown,
        if (animated) tween(600, easing = FastOutSlowInEasing) else snap(),
        label = "grow",
    )
}

/**
 * A number or a tick that jumps a little when [key] changes, so that it is noticed from across
 * the room. With [atStart] it also does so as it appears.
 */
@Composable
fun Modifier.popOn(key: Any?, atStart: Boolean = false): Modifier {
    val animated = LocalAnimationsOn.current
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(atStart) }
    LaunchedEffect(key) {
        if (seen && animated) {
            scale.snapTo(1.25f)
            scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
        seen = true
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** The filled pill behind the chosen one of [count] equal places, which slides between them. */
@Composable
fun Modifier.slidingPill(index: Int, count: Int, color: Color): Modifier {
    val place = animateFloatAsState(index.toFloat(), moveSpec(), label = "pill")
    return drawBehind {
        val width = size.width / count
        drawRoundRect(
            color,
            topLeft = Offset(width * place.value, 0f),
            size = Size(width, size.height),
            cornerRadius = CornerRadius(size.height / 2f),
        )
    }
}

/** A column of a chart, filled from the bottom. */
fun Modifier.barFromBottom(fraction: State<Float>, color: Color, radius: Dp): Modifier = drawBehind {
    val height = size.height * fraction.value
    drawRoundRect(
        color,
        topLeft = Offset(0f, size.height - height),
        size = Size(size.width, height),
        cornerRadius = CornerRadius(minOf(radius.toPx(), height / 2f)),
    )
}

/** One page replacing another: forward comes in from the right, back from the left. */
fun pageEnter(forward: Boolean): EnterTransition =
    slideInHorizontally(tween(ENTER_MS, easing = FastOutSlowInEasing)) { if (forward) it / 10 else -it / 10 } +
        fadeIn(tween(ENTER_MS))

fun pageExit(forward: Boolean): ExitTransition =
    slideOutHorizontally(tween(ENTER_MS, easing = FastOutSlowInEasing)) { if (forward) -it / 10 else it / 10 } +
        fadeOut(tween(EXIT_MS))

/** Between tabs, which are beside each other rather than one behind the other: no direction. */
val tabEnter: EnterTransition = fadeIn(tween(EXIT_MS))
val tabExit: ExitTransition = fadeOut(tween(EXIT_MS))

/** Between the steps or views of one page, for `AnimatedContent`. */
@Composable
fun <S> stepTransition(
    forward: (from: S, to: S) -> Boolean,
): AnimatedContentTransitionScope<S>.() -> ContentTransform {
    val animated = LocalAnimationsOn.current
    return {
        val ahead = forward(initialState, targetState)
        if (animated) ContentTransform(pageEnter(ahead), pageExit(ahead))
        else ContentTransform(EnterTransition.None, ExitTransition.None)
    }
}
