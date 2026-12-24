package com.physiosaathi.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.physiosaathi.R
import com.physiosaathi.ui.navigation.Routes
import kotlin.math.roundToInt

/** The five places the bar along the bottom goes, so that it can mark where you are. */
enum class BottomTab(
    val route: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
) {
    HOME(Routes.HOME, R.drawable.ic_nav_home, R.string.nav_home),
    EXERCISES(Routes.EXERCISE_PICKER, R.drawable.ic_nav_exercises, R.string.nav_workout),
    PLAN(Routes.PLAN, R.drawable.ic_nav_plan, R.string.nav_plan_tab),
    PROGRESS(Routes.HISTORY, R.drawable.ic_nav_progress, R.string.nav_progress),
    SETTINGS(Routes.SETTINGS, R.drawable.ic_settings, R.string.nav_settings),
}

/**
 * The bar along the bottom: home, workout, the plan, progress, settings.
 *
 * A white pill floating over the page. The tab you are on is wide, filled in ink, and says its
 * name; the others are their icons. Drawn once, by the nav host, so it stays where it is while the
 * pages change under it and the ink slides across.
 *
 * An icon by itself says nothing to somebody using a screen reader, so every tab is still read
 * out by its name.
 *
 * Tapping the tab you are already on does nothing rather than pushing a second copy of the
 * screen onto the stack, which is what makes a back button start behaving strangely.
 */
@Composable
fun PhysioTabBar(current: BottomTab, modifier: Modifier = Modifier, onNavigate: (String) -> Unit) =
    TabBar(
        BottomTab.entries.map { TabItem(it.icon, it.label) },
        current.ordinal,
        modifier,
        onSelect = { onNavigate(BottomTab.entries[it].route) },
    )

/** One place in a bottom bar. */
data class TabItem(@DrawableRes val icon: Int, @StringRes val label: Int)

/** The same bar for pages that have places of their own, as a family member's do. */
@Composable
fun TabBar(items: List<TabItem>, current: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Surface(
        modifier = modifier
            // The page fades out under the bar instead of showing in pieces around it.
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.6f to MaterialTheme.colorScheme.background))
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)
            .softShadow(BarShape),
        shape = BarShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        val ink = MaterialTheme.colorScheme.primary
        // How far open each tab is, from 0 to 1. Read while measuring and drawing, never here.
        val open = items.indices.map { animateFloatAsState(if (it == current) 1f else 0f, moveSpec(), label = "open") }
        Layout(
            content = {
                items.forEachIndexed { index, item ->
                    Tab(item, here = index == current, open[index], onSelect = { onSelect(index) })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .drawBehind {
                    val widths = tabWidths(size.width, open)
                    val lefts = widths.runningFold(0f, Float::plus)
                    drawRoundRect(
                        ink,
                        topLeft = Offset(open.indices.sumOf { (lefts[it] * open[it].value).toDouble() }.toFloat(), 0f),
                        size = Size(openWidth(size.width, open.size), size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                },
        ) { tabs, constraints ->
            val total = constraints.maxWidth.toFloat()
            val edges = tabWidths(total, open).runningFold(0f, Float::plus).map { it.roundToInt() }
            val placed = tabs.mapIndexed { index, tab ->
                // From the width it has now up to the width it has when open, which its name is fitted to.
                val now = edges[index + 1] - edges[index]
                tab.measure(Constraints(minWidth = now, maxWidth = maxOf(now, openWidth(total, open.size).toInt())))
            }
            val height = placed.maxOf { it.height }
            layout(constraints.maxWidth, height) {
                placed.forEachIndexed { index, tab -> tab.place(edges[index], (height - tab.height) / 2) }
            }
        }
    }
}

/** How many times wider the open tab is than one of the others. */
private const val OPEN_WIDTH = 2.6f

private fun openWidth(total: Float, count: Int) = total * OPEN_WIDTH / (count - 1 + OPEN_WIDTH)

private fun tabWidths(total: Float, open: List<State<Float>>): List<Float> {
    val shares = open.map { 1f + (OPEN_WIDTH - 1f) * it.value }
    return shares.map { total * it / shares.sum() }
}

private val BarShape = RoundedCornerShape(36.dp)
private val ItemShape = RoundedCornerShape(30.dp)

/** An icon, with its name beside it as it opens. As wide as the least it is given. */
@Composable
private fun Tab(tab: TabItem, here: Boolean, open: State<Float>, onSelect: () -> Unit) {
    val content by animateColorAsState(
        if (here) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        fadeSpec(),
        label = "tab",
    )
    val name = stringResource(tab.label)
    val style = MaterialTheme.typography.labelLarge
    Layout(
        content = {
            Icon(painterResource(tab.icon), contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
            Text(
                name,
                // Seen only while the ink is nearly all behind it, so no half a word is left outside.
                Modifier.clearAndSetSemantics { }.graphicsLayer { alpha = ((open.value - 0.6f) / 0.4f).coerceIn(0f, 1f) },
                style = style,
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 1,
                softWrap = false,
                // At the largest text size a long name shrinks to fit. Cut short ("Progr...") it
                // would be no word at all.
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
            )
        },
        modifier = Modifier
            .clip(ItemShape)
            .selectable(selected = here, role = Role.Tab, onClick = { if (!here) onSelect() })
            .semantics { text = AnnotatedString(name) },
    ) { (iconPart, namePart), constraints ->
        val gap = 6.dp.roundToPx()
        val icon = iconPart.measure(Constraints())
        val room = constraints.maxWidth - 2 * 12.dp.roundToPx() - icon.width - gap
        val word = namePart.measure(Constraints(maxWidth = room.coerceAtLeast(0)))
        val width = constraints.minWidth
        val height = maxOf(52.dp.roundToPx(), word.height + 2 * 8.dp.roundToPx())
        layout(width, height) {
            val left = (width - icon.width - ((gap + word.width) * open.value).roundToInt()) / 2
            icon.place(left, (height - icon.height) / 2)
            word.place(left + icon.width + gap, (height - word.height) / 2)
        }
    }
}
