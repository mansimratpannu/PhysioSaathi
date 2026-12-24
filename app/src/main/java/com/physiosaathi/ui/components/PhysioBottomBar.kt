package com.physiosaathi.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.physiosaathi.R
import com.physiosaathi.ui.navigation.Routes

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
 * A white pill floating over the page, with the tab you are on filled in ink. Drawn once, by the
 * nav host, so it stays where it is while the pages change under it and the ink slides across.
 * The doctor's plan sits in the middle, the easiest place on a large phone to reach with a thumb.
 *
 * Every item keeps its word, not only the one you are on: an icon by itself does not say "my
 * plan" to somebody who has never used the app, and they are the person it is for.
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
        Row(
            Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .slidingPill(current, items.size, MaterialTheme.colorScheme.primary),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                Tab(item, here = index == current, Modifier.weight(1f), onSelect = { onSelect(index) })
            }
        }
    }
}

private val BarShape = RoundedCornerShape(36.dp)
private val ItemShape = RoundedCornerShape(30.dp)

/** An icon over its word. */
@Composable
private fun Tab(tab: TabItem, here: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val content by animateColorAsState(
        if (here) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        fadeSpec(),
        label = "tab",
    )
    Column(
        modifier
            .clip(ItemShape)
            .selectable(selected = here, role = Role.Tab, onClick = { if (!here) onSelect() })
            .heightIn(min = 56.dp)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(tab.icon), contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
        val label = MaterialTheme.typography.labelMedium
        Text(
            stringResource(tab.label),
            style = label,
            fontWeight = if (here) FontWeight.SemiBold else FontWeight.Medium,
            color = content,
            maxLines = 1,
            softWrap = false,
            // Five words share the width of a small phone, so a long one shrinks a little at the
            // largest text size. Cut short ("Progr...") it would be no word at all.
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = label.fontSize),
        )
    }
}
