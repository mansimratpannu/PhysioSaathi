package com.physiosaathi.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.session.sideLabel

/**
 * Plan setup: the exercises from the doctor's sheet (medicines are added in milestone M5).
 */
@Composable
fun PlanScreen(
    onBack: () -> Unit,
    medicinesSection: @Composable () -> Unit = {},
    viewModel: PlanViewModel = viewModel(factory = PlanViewModel.Factory),
) {
    val exercises by viewModel.exercises.collectAsStateWithLifecycle()
    // Editor dialog: open/closed, and which item is being edited (null = adding a new one).
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlanExerciseEntity?>(null) }
    var removing by remember { mutableStateOf<PlanExerciseEntity?>(null) }

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_plan), onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { editing = null; editorOpen = true }) {
                Text(stringResource(R.string.plan_add_exercise))
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.plan_doctor_note), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.plan_exercises_title), style = MaterialTheme.typography.titleLarge)
            if (exercises.isEmpty()) {
                Text(stringResource(R.string.plan_empty_exercises), style = MaterialTheme.typography.bodyLarge)
            }
            exercises.forEach { item ->
                PlanExerciseCard(
                    item = item,
                    onEdit = { editing = item; editorOpen = true },
                    onRemove = { removing = item },
                )
            }
            medicinesSection()
            // Leave room so the floating button does not cover the last card.
            Text("", modifier = Modifier.padding(bottom = 64.dp))
        }
    }

    if (editorOpen) {
        ExerciseEditorDialog(
            editing = editing,
            isDuplicate = { draft -> viewModel.isDuplicate(draft, editing) },
            onDismiss = { editorOpen = false },
            onSave = { draft -> viewModel.save(draft, editing); editorOpen = false },
        )
    }
    removing?.let { item ->
        val name = stringResource(Exercises.byId(item.exerciseId)?.nameRes ?: R.string.plan_exercise)
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.plan_remove_confirm, name)) },
            confirmButton = { Button(onClick = { viewModel.remove(item); removing = null }) { Text(stringResource(R.string.action_remove)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun PlanExerciseCard(item: PlanExerciseEntity, onEdit: () -> Unit, onRemove: () -> Unit) {
    val def = Exercises.byId(item.exerciseId)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(def?.nameRes ?: R.string.plan_exercise), style = MaterialTheme.typography.titleMedium)
            if (def?.oneSided == true) Text(stringResource(sideLabel(item.side)))
            Text(stringResource(R.string.plan_item_summary, item.sets, item.repsPerSet, item.timesPerDay))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

/** Dialog to add a new exercise or edit one. Exercises come only from the built-in list. */
@Composable
private fun ExerciseEditorDialog(
    editing: PlanExerciseEntity?,
    isDuplicate: (ExerciseDraft) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (ExerciseDraft) -> Unit,
) {
    var exerciseId by rememberSaveable { mutableStateOf(editing?.exerciseId ?: Exercises.ALL.first().id) }
    var side by rememberSaveable { mutableStateOf(editing?.side ?: Side.EITHER) }
    var sets by rememberSaveable { mutableStateOf(editing?.sets ?: 2) }
    var reps by rememberSaveable { mutableStateOf(editing?.repsPerSet ?: 10) }
    var times by rememberSaveable { mutableStateOf(editing?.timesPerDay ?: 2) }

    val def = Exercises.byId(exerciseId) ?: Exercises.ALL.first()
    // One-sided exercises need LEFT or RIGHT; the others always use EITHER.
    val effectiveSide = when {
        !def.oneSided -> Side.EITHER
        side == Side.EITHER -> Side.LEFT
        else -> side
    }
    val draft = ExerciseDraft(exerciseId, effectiveSide, sets, reps, times)
    val duplicate = isDuplicate(draft)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (editing == null) R.string.plan_add_exercise else R.string.plan_edit_exercise)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing == null) {
                    Text(stringResource(R.string.plan_exercise), style = MaterialTheme.typography.titleSmall)
                    RadioOptions(
                        options = Exercises.ALL.map { it.id },
                        selected = exerciseId,
                        label = { id -> stringResource(Exercises.byId(id)!!.nameRes) },
                        onSelect = { exerciseId = it },
                    )
                } else {
                    Text(stringResource(def.nameRes), style = MaterialTheme.typography.titleMedium)
                }
                if (def.oneSided) {
                    Text(stringResource(R.string.plan_side), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Side.LEFT, Side.RIGHT).forEach { s ->
                            FilterChip(selected = effectiveSide == s, onClick = { side = s }, label = { Text(stringResource(sideLabel(s))) })
                        }
                    }
                }
                Stepper(stringResource(R.string.plan_sets), sets, 1..10, { sets = it })
                Stepper(stringResource(R.string.plan_reps), reps, 1..50, { reps = it })
                Stepper(stringResource(R.string.plan_times_per_day), times, 1..6, { times = it })
                if (duplicate) Text(stringResource(R.string.plan_already_added), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft) }, enabled = !duplicate) {
                Text(stringResource(if (editing == null) R.string.action_add else R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
