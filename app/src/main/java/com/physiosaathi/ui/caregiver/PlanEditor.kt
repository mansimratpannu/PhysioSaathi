package com.physiosaathi.ui.caregiver

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.physiosaathi.R
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.PlanProblem
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.LinkedPatient
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.ChoicePill
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.InitialBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.fadeSpec
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.components.moveSpec
import com.physiosaathi.ui.components.withHoldTime
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.settings.backupErrorText
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.text.DateFormat
import java.util.Date

/** On a patient's page: whether they have a plan, and whether it has arrived. */
@Composable
internal fun PlanStatusCard(plan: StoredPlan?, loaded: Boolean) {
    Panel(tone = PanelTone.LAVENDER, spacing = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_nav_plan, tone = PanelTone.WHITE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.doctor_plan_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                // Without a connection it is not known whether there is one, so nothing is claimed.
                if (loaded) Text(planStatus(plan), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun planStatus(plan: StoredPlan?): String {
    if (plan == null) return stringResource(R.string.doctor_plan_none)
    val date = DateFormat.getDateTimeInstance(
        DateFormat.MEDIUM, DateFormat.SHORT, LocalConfiguration.current.locales[0],
    ).format(Date(plan.updatedAtMillis))
    return stringResource(
        if (plan.isReceived) R.string.doctor_plan_received else R.string.doctor_plan_on_its_way,
        date,
    )
}

/** The whole plan of one patient, being written. */
@Composable
internal fun PlanEditorScreen(
    patient: LinkedPatient,
    onClose: () -> Unit,
    onSent: (StoredPlan) -> Unit,
    factory: ViewModelProvider.Factory = PlanEditorViewModel.factory(patient),
) {
    // A store of its own, emptied when the page closes: opening it again starts from what the
    // patient has by then, while turning the phone round keeps what has been written.
    val owner = rememberPageViewModels(patient.email)
    val viewModel: PlanEditorViewModel =
        viewModel(viewModelStoreOwner = owner, factory = factory, extras = appExtras())
    val state by viewModel.state.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { owner.viewModelStore.clear(); onClose() }
    val back = { if (state.hasUnsentChanges) leaving = true else close() }
    BackHandler(onBack = back)
    LaunchedEffect(state.sent) {
        state.sent?.let { sent ->
            owner.viewModelStore.clear()
            onSent(sent)
        }
    }

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.doctor_plan_title), onBack = back) },
        bottomBar = { if (state.loaded) SendPlan(state, viewModel) },
    ) { padding ->
        ScreenColumn(padding) { PlanEditorPage(patient, state, viewModel) }
    }

    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.doctor_plan_leave_title)) },
            text = { Text(stringResource(R.string.doctor_plan_leave_detail)) },
            confirmButton = {
                TextButton(onClick = { leaving = false; close() }) {
                    Text(stringResource(R.string.doctor_plan_leave), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.doctor_plan_keep_writing)) }
            },
        )
    }
}

/** Holds the ViewModels of one page, across a rotation but not across closing it. */
private class PageViewModels : ViewModel() {
    private val pages = mutableMapOf<String, ViewModelStoreOwner>()

    fun of(key: String): ViewModelStoreOwner = pages.getOrPut(key) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }

    override fun onCleared() = pages.values.forEach { it.viewModelStore.clear() }
}

@Composable
private fun rememberPageViewModels(key: String): ViewModelStoreOwner =
    viewModel<PageViewModels>(factory = viewModelFactory { initializer { PageViewModels() } }).of(key)

/**
 * What a ViewModel is made from when its owner is ours and not the activity: the app, which the
 * activity would have passed on by itself.
 */
@Composable
private fun appExtras(): CreationExtras {
    val app = LocalContext.current.applicationContext as Application
    return remember(app) {
        MutableCreationExtras().apply { set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, app) }
    }
}

@Composable
internal fun PlanEditorPage(patient: LinkedPatient, state: PlanEditorState, viewModel: PlanEditorViewModel) {
    // Whose plan this is, before anything else: a doctor with twenty patients must never wonder.
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InitialBadge(patient.name ?: patient.email, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    patient.name ?: patient.email,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                patient.shareId?.let { ShareIdText(it, MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    if (state.loaded) PlanFields(state, viewModel) else if (state.busy) LoadingState()

    state.error?.let { kind ->
        // Once there is a plan to send, what went wrong is said beside the button.
        if (!state.loaded) FamilyWarning(stringResource(backupErrorText(kind, google = false)))
        // Nothing to write on yet, or somebody else's changes to look at first.
        if (!state.loaded || kind == SyncErrorKind.PLAN_CHANGED) {
            OutlinedButton(
                onClick = viewModel::load,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.doctor_plan_load_again)) }
        }
    }
    if (state.confirming) {
        ConfirmPlanDialog(patient, state, onDismiss = viewModel::dismissReview, onSend = viewModel::send)
    }
}

/** Send, always in reach, with whatever is stopping it just above. */
@Composable
private fun SendPlan(state: PlanEditorState, viewModel: PlanEditorViewModel) {
    BottomActions {
        state.problem?.let { FamilyWarning(planProblemText(it)) }
        state.error?.let { FamilyWarning(stringResource(backupErrorText(it, google = false))) }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(
            onClick = viewModel::review,
            enabled = state.canSend,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(R.string.doctor_plan_send), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun PlanFields(state: PlanEditorState, viewModel: PlanEditorViewModel) {
    val plan = state.plan
    var addingExercise by rememberSaveable { mutableStateOf(false) }
    var medicineOpen by rememberSaveable { mutableStateOf(false) }
    // The exercise whose numbers are open to change, or -1. One at a time keeps a long plan short.
    var openExercise by rememberSaveable { mutableIntStateOf(-1) }
    // Which medicine is being changed, or -1 for a new one.
    var medicineIndex by rememberSaveable { mutableIntStateOf(-1) }

    Text(
        stringResource(R.string.doctor_plan_explain),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SectionHeading(stringResource(R.string.plan_exercises_title))
    if (plan.exercises.isEmpty()) {
        EmptyCard(R.drawable.ic_nav_exercises, stringResource(R.string.doctor_no_plan))
    }
    plan.exercises.forEachIndexed { index, exercise ->
        ExerciseEditorCard(
            exercise = exercise,
            open = index == openExercise,
            onOpen = { openExercise = if (index == openExercise) -1 else index },
            onChange = { viewModel.changeExercise(index, it) },
            onRemove = { openExercise = -1; viewModel.removeExercise(index) },
        )
    }
    OutlinedButton(
        onClick = { addingExercise = true },
        enabled = plan.exercises.size < DoctorPlan.MAX_EXERCISES,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text("+ " + stringResource(R.string.plan_add_exercise)) }

    SectionHeading(stringResource(R.string.plan_medicines_title))
    if (plan.medicines.isEmpty()) {
        EmptyCard(R.drawable.ic_medicine, stringResource(R.string.doctor_no_medicines))
    }
    plan.medicines.forEachIndexed { index, medicine ->
        MedicineEditorCard(
            medicine = medicine,
            onEdit = { medicineIndex = index; medicineOpen = true },
            onRemove = { viewModel.removeMedicine(index) },
        )
    }
    OutlinedButton(
        onClick = { medicineIndex = -1; medicineOpen = true },
        enabled = plan.medicines.size < DoctorPlan.MAX_MEDICINES,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text("+ " + stringResource(R.string.plan_add_medicine)) }

    SectionHeading(stringResource(R.string.doctor_note_label))
    PhysioField(
        value = plan.note,
        onValueChange = viewModel::setNote,
        label = { Text(stringResource(R.string.doctor_note_label)) },
        supportingText = {
            Text(stringResource(R.string.doctor_note_count, plan.note.length, DoctorPlan.MAX_NOTE_LENGTH))
        },
        isError = plan.note.length > DoctorPlan.MAX_NOTE_LENGTH,
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )

    if (addingExercise) {
        AddExerciseDialog(
            already = plan.exercises,
            onPick = { openExercise = plan.exercises.size; viewModel.addExercise(it); addingExercise = false },
            onPickCustom = { openExercise = plan.exercises.size; viewModel.addCustomExercise(it); addingExercise = false },
            onDismiss = { addingExercise = false },
        )
    }
    if (medicineOpen) {
        val index = medicineIndex.takeIf { it >= 0 }
        MedicineEditorDialog(
            editing = index?.let(plan.medicines::getOrNull),
            onDismiss = { medicineOpen = false },
            onSave = { viewModel.saveMedicine(index, it); medicineOpen = false },
        )
    }
}

/** One exercise in a line, opening to the numbers behind it. */
@Composable
private fun ExerciseEditorCard(
    exercise: PlanExercise,
    open: Boolean,
    onOpen: () -> Unit,
    onChange: (PlanExercise) -> Unit,
    onRemove: () -> Unit,
) {
    val definition = Exercises.byId(exercise.exerciseId)
    Panel(padding = 0.dp, spacing = 0.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (definition != null) DemoThumbnail(definition) else IconBadge(R.drawable.ic_nav_exercises)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(exerciseName(exercise.exerciseId), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (definition?.oneSided == true) Text(stringResource(sideLabel(exercise.side)))
                Text(
                    withHoldTime(
                        stringResource(R.string.plan_item_summary, exercise.sets, exercise.reps, exercise.timesPerDay),
                        exercise.exerciseId,
                        exercise.holdSeconds,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val turned = animateFloatAsState(if (open) -90f else 90f, moveSpec(), label = "arrow")
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = stringResource(R.string.action_edit),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = turned.value },
            )
        }
        AnimatedVisibility(
            open,
            enter = expandVertically(moveSpec()) + fadeIn(fadeSpec()),
            exit = shrinkVertically(moveSpec()) + fadeOut(fadeSpec()),
        ) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (definition?.oneSided == true) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Side.LEFT, Side.RIGHT).forEach { side ->
                            ChoicePill(
                                selected = exercise.side == side,
                                onClick = { onChange(exercise.copy(side = side)) },
                                label = { Text(stringResource(sideLabel(side))) },
                            )
                        }
                    }
                }
                Stepper(stringResource(R.string.plan_sets), exercise.sets, DoctorPlan.SETS_RANGE, { onChange(exercise.copy(sets = it)) })
                Stepper(stringResource(R.string.plan_reps), exercise.reps, DoctorPlan.REPS_RANGE, { onChange(exercise.copy(reps = it)) })
                Exercises.holdSeconds(exercise.exerciseId, exercise.holdSeconds)?.let { seconds ->
                    Stepper(
                        stringResource(R.string.plan_hold_seconds),
                        seconds,
                        DoctorPlan.HOLD_RANGE,
                        { onChange(exercise.copy(holdSeconds = it)) },
                        step = DoctorPlan.HOLD_STEP,
                    )
                }
                Stepper(
                    stringResource(R.string.plan_times_per_day),
                    exercise.timesPerDay,
                    DoctorPlan.TIMES_RANGE,
                    { onChange(exercise.copy(timesPerDay = it)) },
                )
                RemoveButton(onRemove)
            }
        }
    }
}

@Composable
private fun MedicineEditorCard(medicine: PlanMedicine, onEdit: () -> Unit, onRemove: () -> Unit) {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_medicine, tone = PanelTone.BLUSH)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(medicine.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(medicineLine(medicine), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RemoveButton(onRemove)
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_edit))
            }
        }
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.action_remove), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun medicineLine(medicine: PlanMedicine): String =
    (listOf(medicine.dose).filter { it.isNotBlank() } + medicine.times.map { formatTimeOfDay(it) }.joinToString(", "))
        .joinToString(" · ")

/** The app's exercises, searched by name. What is typed can also be added as it is. */
@Composable
private fun AddExerciseDialog(
    already: List<PlanExercise>,
    onPick: (String) -> Unit,
    onPickCustom: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    val term = typed.trim()
    val offered = Exercises.ALL
        // A one-sided exercise can be in the plan twice, once for each side.
        .filter { exercise -> already.count { it.exerciseId == exercise.id } < if (exercise.oneSided) 2 else 1 }
        .map { it to stringResource(it.nameRes) }
        .filter { (_, name) -> name.contains(term, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plan_add_exercise)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhysioField(
                    value = typed,
                    onValueChange = { typed = it.take(MAX_CUSTOM_NAME) },
                    label = { Text(stringResource(R.string.doctor_find_exercise)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    items(offered, key = { it.first.id }) { (exercise, name) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onPick(exercise.id) }
                                .heightIn(min = 56.dp)
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            DemoThumbnail(exercise)
                            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        }
                    }
                    if (term.isNotEmpty() && offered.none { it.second.equals(term, ignoreCase = true) }) {
                        item {
                            Column(
                                Modifier.padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (offered.isNotEmpty()) HorizontalDivider()
                                OutlinedButton(
                                    onClick = { onPickCustom(term) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.doctor_add_custom, term)) }
                                Text(
                                    stringResource(R.string.doctor_custom_detail),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val MAX_CUSTOM_NAME = 60

/**
 * The last look before it goes. What stops is said first and in words, because leaving something
 * out by accident looks exactly like leaving it out on purpose.
 */
@Composable
private fun ConfirmPlanDialog(
    patient: LinkedPatient,
    state: PlanEditorState,
    onDismiss: () -> Unit,
    onSend: () -> Unit,
) {
    val stopped = state.stoppedMedicines.map { it.name } + state.stoppedExercises.map { exerciseLabel(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.doctor_plan_confirm_title, patient.name ?: patient.email)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.doctor_plan_confirm_detail))
                if (stopped.isNotEmpty()) {
                    Text(
                        stringResource(R.string.plan_news_stopped, stopped.joinToString(", ")),
                        color = StatusColors.caution,
                        fontWeight = FontWeight.Bold,
                    )
                }
                state.plan.exercises.forEach {
                    val numbers = stringResource(R.string.plan_item_summary, it.sets, it.reps, it.timesPerDay)
                    Text("• " + exerciseLabel(it) + ": " + withHoldTime(numbers, it.exerciseId, it.holdSeconds))
                }
                state.plan.medicines.forEach { Text("• " + it.name + ": " + medicineLine(it)) }
                if (state.plan.note.isNotBlank()) Text("“" + state.plan.note.trim() + "”")
            }
        },
        confirmButton = { Button(onClick = onSend) { Text(stringResource(R.string.doctor_plan_send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_back)) } },
    )
}

/** "Heel slides (Left)": the side only where there is one. */
@Composable
private fun exerciseLabel(exercise: PlanExercise): String {
    val name = exerciseName(exercise.exerciseId)
    return if (exercise.side == Side.EITHER) name else name + " (" + stringResource(sideLabel(exercise.side)) + ")"
}

@Composable
private fun planProblemText(problem: PlanProblem): String = when (problem) {
    PlanProblem.NOTE_TOO_LONG -> stringResource(R.string.doctor_note_too_long, DoctorPlan.MAX_NOTE_LENGTH)
    PlanProblem.TOO_MANY_EXERCISES -> stringResource(R.string.doctor_plan_too_many_exercises, DoctorPlan.MAX_EXERCISES)
    PlanProblem.TOO_MANY_MEDICINES -> stringResource(R.string.doctor_plan_too_many_medicines, DoctorPlan.MAX_MEDICINES)
    else -> stringResource(planProblemRes(problem))
}

@StringRes
private fun planProblemRes(problem: PlanProblem): Int = when (problem) {
    PlanProblem.EMPTY -> R.string.doctor_plan_empty
    PlanProblem.SAME_EXERCISE_TWICE -> R.string.doctor_plan_same_exercise
    PlanProblem.SAME_MEDICINE_TWICE -> R.string.doctor_plan_same_medicine
    PlanProblem.EXERCISE_UNUSABLE -> R.string.doctor_plan_check_exercise
    else -> R.string.doctor_plan_check_medicine
}
