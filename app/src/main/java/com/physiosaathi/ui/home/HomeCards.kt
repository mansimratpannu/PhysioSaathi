package com.physiosaathi.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.theme.StatusColors

/**
 * The cards that make up Home.
 *
 * Each one answers a question somebody actually opens the app with: how much have I walked,
 * how far through today's plan am I, how have I been doing lately. Figures are large because
 * a lot of these patients are older, and the thing they came to read should not need squinting.
 */

/** The steps card: a big number, the goal under it, and a fortnight of bars behind it. */
@Composable
fun StepsCard(
    stepsToday: Int,
    stepGoal: Int,
    recent: List<Int>,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = StatusColors.stepsCard),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.home_steps_card),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.9f),
            )
            Text(
                stepsToday.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            if (stepGoal > 0) {
                Text(
                    stringResource(R.string.home_steps_of_goal, stepGoal),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                )
            }
            Spacer(Modifier.height(8.dp))
            StepBars(recent, goal = stepGoal)
        }
    }
}

/**
 * A fortnight of steps as bars.
 *
 * Drawn with plain boxes rather than a charting library: fourteen rectangles do not justify a
 * dependency, and this way it inherits the app's own colours.
 */
@Composable
private fun StepBars(recent: List<Int>, goal: Int) {
    if (recent.isEmpty()) return
    val tallest = maxOf(recent.max(), goal, 1)
    val description = stringResource(R.string.home_steps_chart_description, recent.size)

    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        recent.forEachIndexed { index, steps ->
            val share = steps.toFloat() / tallest
            val isToday = index == recent.lastIndex
            Box(
                Modifier
                    .weight(1f)
                    // A day with no steps still gets a sliver, so the bar is visibly a zero
                    // rather than a day the chart forgot.
                    .height((4 + (52 * share)).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (isToday) Color.White else Color.White.copy(alpha = 0.45f)
                    )
            )
        }
    }
}

/** A small card with a label and one figure. Used in pairs. */
@Composable
fun FigureCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    container: Color? = null,
    onContainer: Color? = null,
) {
    Card(
        modifier,
        colors = CardDefaults.cardColors(
            containerColor = container ?: MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = onContainer?.copy(alpha = 0.9f) ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = onContainer ?: MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Three figures across one card: how today went, and how the last while has gone. */
@Composable
fun ProgressSummaryCard(
    donePercent: Int,
    stepsToday: Int,
    streakDays: Int,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nav_progress), style = MaterialTheme.typography.titleMedium)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Figure(stringResource(R.string.home_fig_today), "$donePercent%")
                Figure(stringResource(R.string.home_fig_steps), stepsToday.toString())
                Figure(
                    stringResource(R.string.home_fig_streak),
                    if (streakDays > 0) streakDays.toString() else "—",
                )
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A round button, as on the activity rows. */
@Composable
fun RoundAction(
    description: String,
    container: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(container)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Spacing used between the cards, so they line up with each other. */
val CardGap = 12.dp

@Suppress("unused")
private val unusedWidth = 0.dp.let { Modifier.width(it) }
