package com.physiosaathi.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Exercises
import com.physiosaathi.sync.DoctorPlanSync
import com.physiosaathi.ui.caregiver.ShareIdCard
import com.physiosaathi.ui.caregiver.exerciseName
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.TabBarSpace
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.components.withHoldTime
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.time.Instant
import java.time.ZoneId

/**
 * The plan from the doctor: what they wrote, the exercises and the medicines. To read, not to
 * change. An exercise opens its own page, where it can be started.
 */
@Composable
fun PlanScreen(
    onOpenExercise: (PlanExerciseEntity) -> Unit = {},
    viewModel: PlanViewModel = viewModel(factory = PlanViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // What is about to be taken away, and the name to ask about.
    var removing by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_plan)) },
        bottomBar = { TabBarSpace() },
    ) { padding ->
        if (state.loading) return@Scaffold
        ScreenColumn(padding) {
            val stored = state.fromDoctor
            if (stored != null) FromDoctorCard(stored) else NoDoctorPlan(state.shareId, state.isOwnOldPlan)

            if (state.exercises.isNotEmpty()) {
                SectionHeading(stringResource(R.string.plan_exercises_title))
                state.exercises.forEach { item ->
                    val name = exerciseName(item.exerciseId)
                    ExerciseCard(
                        item = item,
                        name = name,
                        done = state.doneToday[item.id],
                        onOpen = { onOpenExercise(item) },
                        onRemove = if (state.isOwnOldPlan) ({ removing = name to { viewModel.remove(item) } }) else null,
                    )
                }
            }
            if (state.medicines.isNotEmpty()) {
                SectionHeading(stringResource(R.string.plan_medicines_title))
                state.medicines.forEach { item ->
                    MedicineCard(
                        item = item,
                        onRemove = if (state.isOwnOldPlan) {
                            { removing = item.name to { viewModel.removeMedicine(item) } }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    removing?.let { (name, remove) ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.plan_remove_confirm, name)) },
            confirmButton = {
                TextButton(onClick = { remove(); removing = null }) {
                    Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Who the plan is from, since when, and what they wrote. */
@Composable
private fun FromDoctorCard(stored: StoredPlan) {
    val date = formatDate(Instant.ofEpochMilli(stored.updatedAtMillis).atZone(ZoneId.systemDefault()).toLocalDate())
    val note = stored.plan?.note.orEmpty().trim()
    Panel(tone = PanelTone.LAVENDER, spacing = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_nav_plan, tone = PanelTone.WHITE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stored.doctorName.ifBlank { stringResource(R.string.doctor_title) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.plan_updated, date),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.plan_ask_doctor),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // An exercise this build does not know is left out rather than guessed at, and said so.
    val unknown = DoctorPlanSync.unknownIn(stored)
    if (unknown > 0) {
        Panel(tone = PanelTone.PEACH) {
            Text(
                pluralStringResource(R.plurals.plan_needs_update, unknown, unknown),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/** Nothing from a doctor yet: what is needed for that to change. */
@Composable
internal fun NoDoctorPlan(shareId: String?, hasOldPlan: Boolean = false) {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(R.drawable.ic_nav_plan)
            Text(
                stringResource(if (hasOldPlan) R.string.plan_old_items else R.string.plan_none_yet),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
    ShareIdCard(shareId, AccountRole.PATIENT)
}

@Composable
private fun ExerciseCard(
    item: PlanExerciseEntity,
    name: String,
    /** How many times it has been done today, or null on a day it is not for. */
    done: Int?,
    onOpen: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val definition = Exercises.byId(item.exerciseId)
    Panel(onClick = onOpen) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The moving figure on the card itself, so the patient can see which exercise this
            // is at a glance, not only once they open it.
            if (definition != null) DemoThumbnail(definition) else IconBadge(R.drawable.ic_nav_exercises)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                if (definition?.oneSided == true) Text(stringResource(sideLabel(item.side)))
                Text(
                    withHoldTime(
                        stringResource(R.string.home_next_detail, item.sets, item.repsPerSet),
                        item.exerciseId,
                        item.holdSeconds,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (done != null) {
                    Text(
                        stringResource(R.string.session_done_today, done, item.timesPerDay),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (done != null && done >= item.timesPerDay) {
                IconBadge(R.drawable.ic_check, size = 48.dp, tone = PanelTone.MINT, tint = StatusColors.good)
            } else {
                IconBadge(
                    R.drawable.ic_play,
                    size = 48.dp,
                    container = MaterialTheme.colorScheme.primary,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        onRemove?.let { RemoveButton(it) }
    }
}

@Composable
private fun MedicineCard(item: MedicineEntity, onRemove: (() -> Unit)?) {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(R.drawable.ic_medicine, tone = PanelTone.BLUSH, size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                if (item.dose.isNotBlank()) Text(item.dose, style = MaterialTheme.typography.bodyLarge)
                Text(
                    item.timesOfDay.map { formatTimeOfDay(it) }.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        onRemove?.let { RemoveButton(it) }
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
    }
}
