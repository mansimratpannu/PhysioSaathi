package com.physiosaathi.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.StatusColors

/**
 * Which of the four tabs is showing, so the bar can mark it.
 *
 * My plan is deliberately NOT one of them. It is reached from the plus button, which is what
 * the plus is for -- adding to the plan -- and the bar is for the four things a patient looks
 * AT rather than edits.
 */
enum class BottomTab(
    val route: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
) {
    HOME(Routes.HOME, R.drawable.ic_nav_home, R.string.nav_home),
    EXERCISES(Routes.EXERCISE_PICKER, R.drawable.ic_nav_exercises, R.string.nav_workout),
    PROGRESS(Routes.HISTORY, R.drawable.ic_nav_progress, R.string.nav_progress),
    SETTINGS(Routes.SETTINGS, R.drawable.ic_settings, R.string.nav_settings),
}

/**
 * The bar along the bottom: home, exercises, a plus, progress, settings.
 *
 * Four destinations and one action. The plus sits in the middle because it is the only thing
 * here that changes anything -- the other four only move you about -- and the middle of the bar
 * is the easiest place on a large phone to reach with a thumb.
 *
 * Tapping the tab you are already on does nothing rather than pushing a second copy of the
 * screen onto the stack, which is what makes a back button start behaving strangely.
 */
@Composable
fun PhysioBottomBar(
    current: BottomTab?,
    onSelect: (String) -> Unit,
    onPlus: () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            shape = DomedBarShape(rise = BAR_RISE, halfWidth = DOME_HALF_WIDTH),
            color = NavigationBarDefaults.containerColor,
            // Replacing NavigationBar means replacing what NavigationBar did for us. This is
            // its own tonal elevation; the window insets below are its handling of the
            // phone's navigation buttons, without which the tabs sit underneath them.
            tonalElevation = 3.dp,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(top = BAR_RISE)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Tab(BottomTab.HOME, current, Modifier.weight(1f)) { onSelect(BottomTab.HOME.route) }
                Tab(BottomTab.EXERCISES, current, Modifier.weight(1f)) { onSelect(BottomTab.EXERCISES.route) }

                // The plus is drawn over the bar instead of in the row, so it can sit in the
                // dome. This holds its place so the four tabs stay evenly spaced.
                Spacer(Modifier.weight(1f))

                Tab(BottomTab.PROGRESS, current, Modifier.weight(1f)) { onSelect(BottomTab.PROGRESS.route) }
                Tab(BottomTab.SETTINGS, current, Modifier.weight(1f)) { onSelect(BottomTab.SETTINGS.route) }
            }
        }

        PlusButton(Modifier.align(Alignment.TopCenter), onPlus)
    }
}

/** How far the bar's top edge rises in the middle. */
private val BAR_RISE = 26.dp

/** How wide the rise is, each side of centre. */
private val DOME_HALF_WIDTH = 58.dp

/**
 * The bar's outline: flat, with a smooth dome over the middle for the plus button to sit in.
 *
 * Drawn rather than assembled from a circle and a rectangle, because the join is the whole
 * point. Two shapes butted together leave a visible seam where the curve meets the straight
 * edge; one path with the control points level at the apex gives a tangent that is horizontal
 * there and horizontal again where it lands, so the eye finds no corner anywhere along it.
 */
private data class DomedBarShape(val rise: Dp, val halfWidth: Dp) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val riseP = with(density) { rise.toPx() }
        val halfP = with(density) { halfWidth.toPx() }
        val centre = size.width / 2f
        val flatTop = riseP            // where the ordinary top edge sits
        val apex = 0f                  // the highest point of the dome

        // A dome wider than the bar would have nowhere to land. Narrow phones are real.
        val half = minOf(halfP, centre)

        val path = Path().apply {
            moveTo(0f, flatTop)
            lineTo(centre - half, flatTop)
            // Up to the apex. The second control point sits at the apex height so the curve
            // arrives flat, and the mirror below leaves flat, making the top smooth.
            cubicTo(
                centre - half * 0.45f, flatTop,
                centre - half * 0.62f, apex,
                centre, apex,
            )
            cubicTo(
                centre + half * 0.62f, apex,
                centre + half * 0.45f, flatTop,
                centre + half, flatTop,
            )
            lineTo(size.width, flatTop)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
private fun Tab(tab: BottomTab, current: BottomTab?, modifier: Modifier, onClick: () -> Unit) {
    val here = tab == current
    val tint = if (here) StatusColors.brand else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .clickable(enabled = !here, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(tab.icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Text(
            stringResource(tab.label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (here) FontWeight.Bold else FontWeight.Normal,
            color = tint,
        )
    }
}

/**
 * The one button here that does something rather than going somewhere.
 *
 * NOT red, however much a bright accent would suit it. Theme.kt's one rule is that a large
 * block of solid red means STOP: the pain button has to be findable without reading, and a
 * second big red circle on every screen is exactly what takes that away. This was red when
 * the bar was first built, which was a mistake. The brand red is still fine for the selected
 * tab's icon -- a thin mark, not a block.
 */
@Composable
private fun PlusButton(modifier: Modifier, onClick: () -> Unit) {
    // Labelled, like every other tab. A bare "+" does not say "my plan and medicines"
    // to somebody who has never used the app, and they are the person it is for.
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_nav_plus),
                contentDescription = stringResource(R.string.nav_add),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            stringResource(R.string.nav_plan),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
