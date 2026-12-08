package com.physiosaathi.ui.advisor

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.Advice
import com.physiosaathi.domain.Mobility
import com.physiosaathi.domain.PainAtRest
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.Reason
import com.physiosaathi.domain.RecoveryStage
import com.physiosaathi.domain.ResArg
import com.physiosaathi.domain.Suggestion
import com.physiosaathi.domain.Verdict
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.theme.StatusColors
import java.util.Locale

/**
 * The exercise advisor: a few questions about the patient, then the built-in exercises sorted
 * for them, with the reason for every line and an "add to my plan" button.
 *
 * It suggests; it does not prescribe. The rules live in domain/Recommender.kt.
 */
@Composable
fun AdvisorScreen(
    onBack: () -> Unit,
    viewModel: AdvisorViewModel = viewModel(factory = AdvisorViewModel.Factory),
) {
    val saved by viewModel.profile.collectAsStateWithLifecycle()
    val advice by viewModel.advice.collectAsStateWithLifecycle()
    val planned by viewModel.alreadyPlanned.collectAsStateWithLifecycle()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.advisor_title), onBack = onBack) }) { padding ->
        val profile = saved ?: return@Scaffold   // still loading
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.advisor_about_you),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item { AboutYouForm(profile, onChange = viewModel::save) }

            item { HorizontalDivider() }
            item { Text(stringResource(R.string.advisor_results), style = MaterialTheme.typography.titleLarge) }

            val result = advice
            if (result == null || !profile.isAnswered) {
                item { Text(stringResource(R.string.advisor_empty), style = MaterialTheme.typography.bodyLarge) }
            } else {
                item { NotesCard(result) }
                group(R.string.advisor_recommended, result.recommended, planned, viewModel::addToPlan)
                group(R.string.advisor_optional, result.optional, planned, viewModel::addToPlan)
                group(R.string.advisor_not_now, result.notNow, planned, viewModel::addToPlan)
            }
            item { Text("", Modifier.padding(bottom = 16.dp)) }
        }
    }
}

/** One heading plus its cards, or nothing at all when the group is empty. */
private fun androidx.compose.foundation.lazy.LazyListScope.group(
    @StringRes titleRes: Int,
    items: List<Suggestion>,
    planned: Set<Pair<String, Side>>,
    onAdd: (Suggestion) -> Unit,
) {
    if (items.isEmpty()) return
    item { Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium) }
    items(items, key = { it.exercise.id }) { suggestion ->
        SuggestionCard(
            suggestion = suggestion,
            inPlan = (suggestion.exercise.id to suggestion.side) in planned,
            onAdd = { onAdd(suggestion) },
        )
    }
}

// ----- The questions ------------------------------------------------------------------------

@Composable
private fun AboutYouForm(profile: PatientProfile, onChange: (PatientProfile) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Stacked, not side by side: a third of a small screen cannot hold these labels.
        NumberField(
            label = stringResource(R.string.label_age),
            value = profile.ageYears?.toString() ?: "",
            range = PatientProfile.MIN_AGE.toFloat()..PatientProfile.MAX_AGE.toFloat(),
            onValid = { onChange(profile.copy(ageYears = it?.toInt())) },
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            label = stringResource(R.string.label_height),
            value = profile.heightCm?.toString() ?: "",
            range = PatientProfile.MIN_HEIGHT_CM.toFloat()..PatientProfile.MAX_HEIGHT_CM.toFloat(),
            onValid = { onChange(profile.copy(heightCm = it?.toInt())) },
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            label = stringResource(R.string.label_weight),
            value = profile.weightKg?.let { trimZero(it) } ?: "",
            range = PatientProfile.MIN_WEIGHT_KG..PatientProfile.MAX_WEIGHT_KG,
            decimal = true,
            onValid = { onChange(profile.copy(weightKg = it)) },
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.advisor_areas), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyPart.entries.forEach { part ->
                val on = part in profile.affectedAreas
                FilterChip(
                    selected = on,
                    onClick = {
                        val areas = if (on) profile.affectedAreas - part else profile.affectedAreas + part
                        onChange(profile.copy(affectedAreas = areas))
                    },
                    label = { Text(stringResource(partLabel(part))) },
                )
            }
        }

        Text(stringResource(R.string.advisor_side), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Side.entries.forEach { side ->
                FilterChip(
                    selected = profile.affectedSide == side,
                    onClick = { onChange(profile.copy(affectedSide = side)) },
                    label = { Text(stringResource(sideLabel(side))) },
                )
            }
        }

        Text(stringResource(R.string.advisor_pain), style = MaterialTheme.typography.titleSmall)
        RadioOptions(
            options = PainAtRest.entries,
            selected = profile.painAtRest,
            label = { stringResource(painLabel(it)) },
            onSelect = { onChange(profile.copy(painAtRest = it)) },
        )

        Text(stringResource(R.string.advisor_stage), style = MaterialTheme.typography.titleSmall)
        RadioOptions(
            options = RecoveryStage.entries,
            selected = profile.stage,
            label = { stringResource(stageLabel(it)) },
            onSelect = { onChange(profile.copy(stage = it)) },
        )

        Text(stringResource(R.string.advisor_mobility), style = MaterialTheme.typography.titleSmall)
        RadioOptions(
            options = Mobility.entries,
            selected = profile.mobility,
            label = { stringResource(mobilityLabel(it)) },
            onSelect = { onChange(profile.copy(mobility = it)) },
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.advisor_unsteady), Modifier.weight(1f))
            Switch(checked = profile.unsteady, onCheckedChange = { onChange(profile.copy(unsteady = it)) })
        }
    }
}

/**
 * A number the patient types. Empty means "not told": [onValid] gets null, so clearing the box
 * clears the answer instead of leaving a stale one behind. A figure outside [range] is a typing
 * slip, so it is shown as an error and not saved.
 */
@Composable
private fun NumberField(
    label: String,
    value: String,
    range: ClosedFloatingPointRange<Float>,
    onValid: (Float?) -> Unit,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(value) }
    val parsed = text.trim().replace(',', '.').toFloatOrNull()
    val bad = text.isNotBlank() && (parsed == null || parsed !in range)
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val now = typed.trim().replace(',', '.').toFloatOrNull()
            when {
                typed.isBlank() -> onValid(null)
                now != null && now in range -> onValid(now)
                else -> Unit   // half-typed or out of range: keep the last saved answer
            }
        },
        label = { Text(label) },
        isError = bad,
        supportingText = if (bad) {
            { Text(stringResource(R.string.advisor_bad_number)) }
        } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Next,
        ),
        modifier = modifier,
    )
}

// ----- The answers --------------------------------------------------------------------------

@Composable
private fun NotesCard(advice: Advice) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            advice.notes.forEach { note -> Text(reasonText(note), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: Suggestion, inPlan: Boolean, onAdd: () -> Unit) {
    val colors = when (suggestion.verdict) {
        Verdict.RECOMMENDED -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        Verdict.OPTIONAL -> CardDefaults.cardColors()
        Verdict.NOT_NOW -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    }
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(suggestion.exercise.nameRes), style = MaterialTheme.typography.titleMedium)
            if (suggestion.exercise.oneSided) {
                Text(stringResource(sideLabel(suggestion.side)), style = MaterialTheme.typography.bodyMedium)
            }

            if (suggestion.reasons.isNotEmpty()) {
                Text(stringResource(R.string.advisor_why), style = MaterialTheme.typography.labelLarge)
                suggestion.reasons.forEach { Bullet(reasonText(it)) }
            }
            if (suggestion.cautions.isNotEmpty()) {
                Text(stringResource(R.string.advisor_care), style = MaterialTheme.typography.labelLarge, color = StatusColors.caution)
                suggestion.cautions.forEach { Bullet(reasonText(it), StatusColors.caution) }
            }
            suggestion.blockers.forEach { Bullet(reasonText(it), MaterialTheme.colorScheme.error) }

            if (suggestion.verdict != Verdict.NOT_NOW) {
                val dose = suggestion.dose
                Text(
                    stringResource(R.string.advisor_dose, dose.sets, dose.repsPerSet, dose.timesPerDay),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (inPlan) {
                    Text(stringResource(R.string.advisor_in_plan), style = MaterialTheme.typography.labelLarge)
                } else {
                    FilledTonalButton(onClick = onAdd) { Text(stringResource(R.string.advisor_add)) }
                }
            }
        }
    }
}

@Composable
private fun Bullet(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("\u2022", color = color)
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Turns a [Reason] into a sentence. A [ResArg] argument is itself translated, and a number is
 * printed with one decimal in the user's own language (so BMI reads 24,3 where that is right).
 */
@Composable
private fun reasonText(reason: Reason): String {
    val locale: Locale = LocalConfiguration.current.locales[0]
    val args = reason.args.map { arg ->
        when (arg) {
            is ResArg -> stringResource(arg.res)
            is Float -> String.format(locale, "%.1f", arg)
            else -> arg
        }
    }
    return stringResource(reason.messageRes, *args.toTypedArray())
}

private fun trimZero(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()

private fun partLabel(part: BodyPart): Int = com.physiosaathi.domain.Recommender.partName(part)

private fun painLabel(pain: PainAtRest): Int = when (pain) {
    PainAtRest.NONE -> R.string.pain_none
    PainAtRest.SOME -> R.string.pain_some
    PainAtRest.BAD -> R.string.pain_bad
}

private fun stageLabel(stage: RecoveryStage): Int = when (stage) {
    RecoveryStage.UNKNOWN -> R.string.stage_unknown
    RecoveryStage.FRESH -> R.string.stage_fresh
    RecoveryStage.HEALING -> R.string.stage_healing
    RecoveryStage.SETTLED -> R.string.stage_settled
}

private fun mobilityLabel(mobility: Mobility): Int = when (mobility) {
    Mobility.SITTING_ONLY -> R.string.mobility_sitting_only
    Mobility.STANDS_WITH_SUPPORT -> R.string.mobility_with_support
    Mobility.STANDS_FREELY -> R.string.mobility_free
}
