package com.physiosaathi.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.CustomExercise
import com.physiosaathi.domain.MedicineNames
import com.physiosaathi.domain.Walking
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.TimeChips
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.settings.SettingsViewModel

/**
 * Plan setup: the exercises and medicines from the doctor's sheet. Editable at any time.
 */
@Composable
fun PlanScreen(
    onBack: () -> Unit,
    onTab: (String) -> Unit,
    onOpenAdvisor: () -> Unit,
    /** Opens one exercise's own screen (demo/video/start; no medicines or walking goals there). */
    onOpenExercise: (PlanExerciseEntity) -> Unit = {},
    /** True when arrived from "+ → A medicine": the editor is the point of the visit. */
    openMedicineEditor: Boolean = false,
    viewModel: PlanViewModel = viewModel(factory = PlanViewModel.Factory),
) {
    val exercises by viewModel.exercises.collectAsStateWithLifecycle()
    val medicines by viewModel.medicines.collectAsStateWithLifecycle()
    // Editor dialog: open/closed, and which item is being edited (null = adding a new one).
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlanExerciseEntity?>(null) }
    var removing by remember { mutableStateOf<PlanExerciseEntity?>(null) }
    var medicineEditorOpen by rememberSaveable { mutableStateOf(openMedicineEditor) }
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var editingMedicine by remember { mutableStateOf<MedicineEntity?>(null) }
    var removingMedicine by remember { mutableStateOf<MedicineEntity?>(null) }

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_plan), onBack = onBack) },
        bottomBar = { PhysioTabBar(current = null, onNavigate = onTab) },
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
                    onOpen = { onOpenExercise(item) },
                    onEdit = { editing = item; editorOpen = true },
                    onRemove = { removing = item },
                )
            }
            Button(onClick = { editing = null; editorOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("+ " + stringResource(R.string.plan_add_exercise))
            }
            OutlinedButton(onClick = { customOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("+ " + stringResource(R.string.plan_add_custom))
            }
            // For the patient who arrives with no sheet, or cannot read the one they have.
            OutlinedButton(onClick = onOpenAdvisor, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.nav_advisor))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(stringResource(R.string.plan_medicines_title), style = MaterialTheme.typography.titleLarge)
            if (medicines.isEmpty()) {
                Text(stringResource(R.string.plan_empty_medicines), style = MaterialTheme.typography.bodyLarge)
            }
            medicines.forEach { med ->
                MedicineCard(
                    item = med,
                    onEdit = { editingMedicine = med; medicineEditorOpen = true },
                    onRemove = { removingMedicine = med },
                )
            }
            Button(onClick = { editingMedicine = null; medicineEditorOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("+ " + stringResource(R.string.plan_add_medicine))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            // Walking and running belong with the plan, not in Settings: how far somebody
            // should walk in a day is part of what they have been asked to do, the same as
            // how many repetitions of an exercise.
            WalkingPlan()
        }
    }

    if (customOpen) {
        CustomExerciseDialog(
            onDismiss = { customOpen = false },
            onSave = { name, sets, reps, times ->
                if (viewModel.addCustom(name, sets, reps, times)) customOpen = false
            },
        )
    }
    if (medicineEditorOpen) {
        MedicineEditorDialog(
            editing = editingMedicine,
            onDismiss = { medicineEditorOpen = false },
            onSave = { name, dose, times ->
                viewModel.saveMedicine(name, dose, times, editingMedicine)
                medicineEditorOpen = false
            },
        )
    }
    removingMedicine?.let { med ->
        AlertDialog(
            onDismissRequest = { removingMedicine = null },
            text = { Text(stringResource(R.string.plan_remove_confirm, med.name)) },
            confirmButton = { Button(onClick = { viewModel.removeMedicine(med); removingMedicine = null }) { Text(stringResource(R.string.action_remove)) } },
            dismissButton = { TextButton(onClick = { removingMedicine = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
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
        val name = CustomExercise.nameOf(item.exerciseId) ?: stringResource(Exercises.byId(item.exerciseId)?.nameRes ?: R.string.plan_exercise)
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.plan_remove_confirm, name)) },
            confirmButton = { Button(onClick = { viewModel.remove(item); removing = null }) { Text(stringResource(R.string.action_remove)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun PlanExerciseCard(
    item: PlanExerciseEntity,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val def = Exercises.byId(item.exerciseId)
    Card(
        Modifier.fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The moving figure on the card itself, so the patient can see which
                // exercise this is at a glance, not only once they open it.
                if (def != null) DemoThumbnail(def)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(CustomExercise.nameOf(item.exerciseId) ?: stringResource(def?.nameRes ?: R.string.plan_exercise), style = MaterialTheme.typography.titleMedium)
                    if (def?.oneSided == true) Text(stringResource(sideLabel(item.side)))
                    Text(stringResource(R.string.plan_item_summary, item.sets, item.repsPerSet, item.timesPerDay))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A custom exercise is removed and re-added rather than edited: the
                // editor is a list of the built-in twelve.
                if (!CustomExercise.isCustom(item.exerciseId)) {
                    TextButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
                }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun MedicineCard(item: MedicineEntity, onEdit: () -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)
            if (item.dose.isNotBlank()) Text(item.dose)
            Text(item.timesOfDay.map { formatTimeOfDay(it) }.joinToString(", "))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

/** Dialog to add or edit a medicine: name, dose and the times of day. */
@Composable
private fun MedicineEditorDialog(
    editing: MedicineEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, dose: String, times: List<Int>) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name ?: "") }
    var dose by rememberSaveable { mutableStateOf(editing?.dose ?: "") }
    var times by rememberSaveable { mutableStateOf(editing?.timesOfDay ?: listOf(8 * 60, 20 * 60)) }
    var showErrors by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (editing == null) R.string.plan_add_medicine else R.string.plan_edit_medicine)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.plan_medicine_name)) },
                    supportingText = { Text(stringResource(R.string.plan_medicine_name_hint)) },
                    isError = showErrors && name.isBlank(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MedicineNameSuggestions(typed = name, onPick = { name = it })
                OutlinedTextField(
                    value = dose,
                    onValueChange = { dose = it },
                    label = { Text(stringResource(R.string.plan_medicine_dose)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.plan_medicine_times), style = MaterialTheme.typography.titleSmall)
                TimeChips(times = times, onChange = { times = it })
                if (showErrors && name.isBlank()) Text(stringResource(R.string.plan_medicine_needs_name), color = MaterialTheme.colorScheme.error)
                if (showErrors && times.isEmpty()) Text(stringResource(R.string.plan_medicine_needs_time), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank() || times.isEmpty()) showErrors = true else onSave(name, dose, times)
            }) { Text(stringResource(if (editing == null) R.string.action_add else R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * Common medicine names matching what has been typed, to tap instead of typing the rest.
 * Names only (see domain/MedicineNames.kt): the dose is still copied from the doctor's sheet.
 */
@Composable
private fun MedicineNameSuggestions(typed: String, onPick: (String) -> Unit) {
    val suggestions = remember(typed) { MedicineNames.search(typed) }
    if (suggestions.isEmpty()) return
    Column {
        Text(stringResource(R.string.plan_medicine_suggestions), style = MaterialTheme.typography.labelLarge)
        suggestions.forEach { suggestion ->
            TextButton(onClick = { onPick(suggestion) }, modifier = Modifier.fillMaxWidth()) {
                Text(suggestion, modifier = Modifier.fillMaxWidth())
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
    var sets by rememberSaveable { mutableIntStateOf(editing?.sets ?: 2) }
    var reps by rememberSaveable { mutableIntStateOf(editing?.repsPerSet ?: 10) }
    var times by rememberSaveable { mutableIntStateOf(editing?.timesPerDay ?: 2) }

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

/**
 * The daily step goal and the patient's own measured step length.
 *
 * This used to live in Settings, beside the camera and the volume. It is not a setting: it is
 * part of the plan, and a patient looking for "how far am I meant to walk" looks here.
 */
@Composable
private fun WalkingPlan(settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val s = settings ?: return

    Text(stringResource(R.string.settings_walking), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.settings_step_goal), style = MaterialTheme.typography.bodyLarge)
    Stepper(
        label = stringResource(R.string.settings_step_goal_value, s.stepGoal),
        value = s.stepGoal / STEP_GOAL_STEP,
        range = (Walking.MIN_STEP_GOAL / STEP_GOAL_STEP)..(Walking.MAX_STEP_GOAL / STEP_GOAL_STEP),
        onValueChange = { settingsViewModel.setStepGoal(it * STEP_GOAL_STEP) },
    )
    Text(stringResource(R.string.settings_step_goal_hint), style = MaterialTheme.typography.bodyMedium)
    StrideField(s.strideCm, settingsViewModel::setStrideCm)
}

/** The goal moves in hundreds of steps: one tap per step would be unusable. */
private const val STEP_GOAL_STEP = 100

/**
 * The patient's own measured step length, if they paced one out: ten steps along a known
 * length, divided by ten, is more accurate than anything we can work out from a height.
 * Left empty, distances come from the height instead.
 */
@Composable
private fun StrideField(stride: Float?, onChange: (Float?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(stride?.toInt()?.toString() ?: "") }
    val parsed = text.trim().replace(',', '.').toFloatOrNull()
    val bad = text.isNotBlank() && (parsed == null || parsed !in Walking.MIN_STRIDE_CM..Walking.MAX_STRIDE_CM)
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val now = typed.trim().replace(',', '.').toFloatOrNull()
            when {
                typed.isBlank() -> onChange(null)
                now != null && now in Walking.MIN_STRIDE_CM..Walking.MAX_STRIDE_CM -> onChange(now)
                else -> Unit
            }
        },
        label = { Text(stringResource(R.string.settings_stride)) },
        isError = bad,
        supportingText = {
            Text(stringResource(if (bad) R.string.advisor_bad_number else R.string.settings_stride_hint))
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CustomExerciseDialog(
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var sets by rememberSaveable { mutableIntStateOf(2) }
    var reps by rememberSaveable { mutableIntStateOf(10) }
    var times by rememberSaveable { mutableIntStateOf(2) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plan_add_custom)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.plan_custom_detail), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.plan_custom_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Stepper(stringResource(R.string.plan_sets), sets, 1..10, { sets = it })
                Stepper(stringResource(R.string.plan_reps), reps, 1..50, { reps = it })
                Stepper(stringResource(R.string.plan_times_per_day), times, 1..6, { times = it })
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, sets, reps, times) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
