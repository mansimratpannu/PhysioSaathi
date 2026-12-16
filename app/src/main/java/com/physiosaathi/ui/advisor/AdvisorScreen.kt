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
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.InjuryFields
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.partLabel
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
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Text(
                            stringResource(R.string.advisor_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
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
        // Shared with Settings, so the patient types these once (see ui/components).
        BodyMeasurementFields(profile, onChange)

        InjuryFields(profile, onChange)
        StandingFields(profile, onChange)
    }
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
            // What the exercise is for, which is a different question from why it was
            // suggested to this person: the reasons below answer that one.
            Text(
                stringResource(suggestion.exercise.whyRes),
                style = MaterialTheme.typography.bodyMedium,
            )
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
fun reasonText(reason: Reason): String {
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




