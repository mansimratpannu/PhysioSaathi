package com.physiosaathi.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.navigation.Routes
import com.physiosaathi.ui.theme.StatusColors

/** Which of the four tabs is showing, so the bar can mark it. */
enum class BottomTab(
    val route: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
) {
    HOME(Routes.HOME, R.drawable.ic_nav_home, R.string.nav_home),
    EXERCISES(Routes.EXERCISE_PICKER, R.drawable.ic_activity_exercise, R.string.nav_exercises),
    PLAN(Routes.PLAN, R.drawable.ic_nav_plan, R.string.nav_my_plan),
    SETTINGS(Routes.SETTINGS, R.drawable.ic_settings, R.string.nav_settings),
}

/**
 * The bar along the bottom: home, exercises, a plus, the plan, settings.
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
    current: BottomTab,
    onSelect: (String) -> Unit,
    onPlus: () -> Unit,
) {
    NavigationBar {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab(BottomTab.HOME, current, Modifier.weight(1f)) { onSelect(BottomTab.HOME.route) }
            Tab(BottomTab.EXERCISES, current, Modifier.weight(1f)) { onSelect(BottomTab.EXERCISES.route) }

            PlusButton(Modifier.weight(1f), onPlus)

            Tab(BottomTab.PLAN, current, Modifier.weight(1f)) { onSelect(BottomTab.PLAN.route) }
            Tab(BottomTab.SETTINGS, current, Modifier.weight(1f)) { onSelect(BottomTab.SETTINGS.route) }
        }
    }
}

@Composable
private fun Tab(tab: BottomTab, current: BottomTab, modifier: Modifier, onClick: () -> Unit) {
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
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (here) FontWeight.Bold else FontWeight.Normal,
            color = tint,
        )
    }
}

/** The one button here that does something rather than going somewhere. */
@Composable
private fun PlusButton(modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(StatusColors.brand)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_nav_plus),
                contentDescription = stringResource(R.string.nav_add),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
