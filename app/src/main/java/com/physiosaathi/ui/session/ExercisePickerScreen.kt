package com.physiosaathi.ui.session

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.MenuRow
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.TabBarSpace
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.walk.activityLabel

/**
 * The Workout tab: the doctor's exercises for today, and under them everything else the app can
 * record.
 *
 * @param onOpenExercises opens the list of exercises from the plan.
 * @param onPickActivity opens the recorder with that activity already chosen.
 */
@Composable
fun ExercisePickerScreen(
    onOpenExercises: () -> Unit,
    onPickActivity: (ActivityType) -> Unit,
    viewModel: ExercisePickerViewModel = viewModel(factory = ExercisePickerViewModel.Factory),
) {
    val today by viewModel.today.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_workout)) },
        bottomBar = { TabBarSpace() },
    ) { padding ->
        ScreenColumn(padding) {
            val planned = today
            WorkoutCard(
                icon = R.drawable.ic_nav_exercises,
                title = stringResource(R.string.workout_exercises),
                // Says how much is left rather than how much there is: somebody who has
                // done two of three wants to know about the one, not the three.
                detail = when {
                    planned == null -> null
                    planned.isEmpty() -> stringResource(R.string.workout_no_plan)
                    else -> {
                        val left = planned.count { !it.finished }
                        if (left == 0) stringResource(R.string.workout_all_done)
                        else pluralStringResource(R.plurals.workout_left_today, left, left)
                    }
                },
                onClick = onOpenExercises,
                tone = PanelTone.DEEP,
                badge = PanelTone.WHITE,
            )

            // One card of plain rows, under a heading: these are the patient's own to record, and
            // must not look like part of what the doctor asked for.
            SectionHeading(stringResource(R.string.workout_other_activities))
            Panel(padding = 0.dp, spacing = 0.dp) {
                ActivityType.entries.forEach { type ->
                    MenuRow(activityIcon(type), stringResource(activityLabel(type)), { onPickActivity(type) }, tone = PanelTone.SAGE)
                }
            }
        }
    }
}

/** One card: what it is, a word about it, and a button that starts it. */
@Composable
private fun WorkoutCard(
    @DrawableRes icon: Int,
    title: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.WHITE,
    badge: PanelTone,
) {
    Panel(modifier, tone = tone, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(icon, tone = badge, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // The whole card is tappable; this says so rather than hiding the fact.
            IconBadge(
                R.drawable.ic_play,
                size = 48.dp,
                container = MaterialTheme.colorScheme.primary,
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** The picture on each activity card. Shared with the calendar, so the two always agree. */
@DrawableRes
private fun activityIcon(type: ActivityType): Int = when (type) {
    ActivityType.WALK -> R.drawable.ic_activity_walk
    ActivityType.RUN -> R.drawable.ic_activity_run
    ActivityType.HIKE -> R.drawable.ic_activity_hike
    ActivityType.STAIRS -> R.drawable.ic_activity_stairs
    ActivityType.CYCLE -> R.drawable.ic_activity_cycle
    ActivityType.MEDITATE -> R.drawable.ic_activity_meditate
}
