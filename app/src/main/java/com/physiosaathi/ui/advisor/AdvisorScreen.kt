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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import com.physiosaathi.data.WeightReview
import com.physiosaathi.domain.BmiBand
import com.physiosaathi.domain.ProgressSuggestion
import com.physiosaathi.domain.WeightProgress
import com.physiosaathi.domain.WeightTrend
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
    val review by viewModel.review.collectAsStateWithLifecycle()
    val proposedGoal by viewModel.proposedStepGoal.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.advisor_title), onBack = onBack) }) { padding ->
        val profile = saved ?: return@Scaffold   // still loading
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ----- About me -------------------------------------------------------------
            item {
                Text(
                    stringResource(R.string.advisor_about_you),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            // What the numbers they gave us add up to, before the boxes to change them. A page
            // that opens with "enter your details" and nothing else gives no reason to bother.
            item { BodyWeightCard(profile) }

            review?.let { r ->
                if (r.askForAWeighing) {
                    item { WeighInPrompt(onRecord = viewModel::recordWeight, busy = busy) }
                }
                if (r.trend != WeightTrend.TOO_SOON) {
                    item {
                        ProgressCard(
                            review = r,
                            proposedStepGoal = proposedGoal,
                            onAccept = viewModel::acceptSuggestion,
                            busy = busy,
                        )
                    }
                }
            }

            item { AboutYouForm(profile, onChange = viewModel::save) }

            // ----- Exercises ------------------------------------------------------------
            item { HorizontalDivider() }
            item {
                Text(stringResource(R.string.advisor_exercises_title), style = MaterialTheme.typography.titleLarge)
            }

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
                // What is already in the plan, first: somebody opening this page wants to know
                // what they are starting from before they are shown more to add.
                val inPlan = (result.recommended + result.optional + result.notNow)
                    .filter { (it.exercise.id to it.side) in planned }
                item {
                    Text(
                        stringResource(R.string.advisor_in_plan, inPlan.size),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (inPlan.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.advisor_in_plan_none),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    items(inPlan, key = { "in-" + it.exercise.id }) { ExerciseRow(it, inPlan = true, onAdd = {}) }
                }

                item { Spacer(Modifier.height(4.dp)) }
                item {
                    Text(stringResource(R.string.advisor_add_more), style = MaterialTheme.typography.titleMedium)
                }

                // A plain list to pick from, in the order the rules put them, rather than three
                // verdict headings with an argument attached to each. The one thing kept from
                // the old screen is the caution on exercises the rules say to leave for now --
                // dropping that would quietly hand somebody a movement their own answers rule
                // out, which is worse than any amount of unwanted advice.
                val addable = (result.recommended + result.optional + result.notNow)
                    .filter { (it.exercise.id to it.side) !in planned }
                if (addable.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.advisor_add_more_none),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    items(addable, key = { "add-" + it.exercise.id }) { suggestion ->
                        ExerciseRow(
                            suggestion = suggestion,
                            inPlan = false,
                            waitOn = suggestion in result.notNow,
                            onAdd = { viewModel.addToPlan(suggestion) },
                        )
                    }
                }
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


// ----- About me -----------------------------------------------------------------------------

/**
 * Whether their weight sits in a healthy band for their height.
 *
 * Says which standard it used and what it cannot see. BMI cannot tell muscle from fat, and a
 * verdict delivered without that caveat is the app pretending to a certainty it does not have.
 */
@Composable
private fun BodyWeightCard(profile: PatientProfile) {
    val band = profile.bmiBand
    val bmi = profile.bmi

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.advisor_weight_title), style = MaterialTheme.typography.titleMedium)

            if (band == null || bmi == null) {
                // Missing a height or a weight. Say what is missing rather than show nothing.
                Text(stringResource(R.string.advisor_weight_unknown), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }

            Text(
                stringResource(
                    when (band) {
                        BmiBand.UNDERWEIGHT -> R.string.advisor_weight_under
                        BmiBand.HEALTHY -> R.string.advisor_weight_healthy
                        BmiBand.OVERWEIGHT -> R.string.advisor_weight_over
                        BmiBand.HIGH -> R.string.advisor_weight_high
                    }
                ),
                style = MaterialTheme.typography.titleLarge,
                color = if (band == BmiBand.HEALTHY) StatusColors.good else StatusColors.warning,
            )
            Text(
                stringResource(R.string.advisor_weight_bmi, String.format("%.1f", bmi)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(R.string.advisor_weight_standard), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.advisor_weight_caveat), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The nudge to step on the scales, with the box to put the answer in. */
@Composable
private fun WeighInPrompt(onRecord: (Float) -> Unit, busy: Boolean) {
    var typed by rememberSaveable { mutableStateOf("") }
    val value = typed.toFloatOrNull()
    val usable = value != null && WeightProgress.isPlausible(value)

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.progress_weigh_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.progress_weigh_why), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text(stringResource(R.string.progress_weigh_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                isError = typed.isNotBlank() && !usable,
                supportingText = {
                    if (typed.isNotBlank() && !usable) Text(stringResource(R.string.progress_weigh_odd))
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { value?.let { onRecord(it); typed = "" } },
                enabled = usable && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.progress_weigh_save)) }
        }
    }
}

/**
 * What the weighings add up to, and what the app would like to change -- never what it changed.
 *
 * The button is the whole point. An app that quietly raised somebody's repetitions because a
 * scale did not move would be prescribing, and the plan on this phone was written by a doctor.
 */
@Composable
private fun ProgressCard(
    review: WeightReview,
    proposedStepGoal: Int,
    onAccept: () -> Unit,
    busy: Boolean,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.progress_title), style = MaterialTheme.typography.titleMedium)

            Text(
                stringResource(
                    when (review.trend) {
                        WeightTrend.TOO_SOON -> R.string.progress_too_soon
                        WeightTrend.LOSING -> R.string.progress_losing
                        WeightTrend.BARELY_MOVING -> R.string.progress_barely
                        WeightTrend.STUCK -> R.string.progress_stuck
                        WeightTrend.FALLING_FAST -> R.string.progress_fast
                    }
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = when (review.trend) {
                    WeightTrend.LOSING -> StatusColors.good
                    WeightTrend.FALLING_FAST -> StatusColors.warning
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )

            if (review.lostKg > 0.05f) {
                Text(
                    stringResource(R.string.progress_lost, String.format("%.1f", review.lostKg)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (review.lostKg < -0.05f) {
                Text(
                    stringResource(R.string.progress_gained, String.format("%.1f", -review.lostKg)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            when (review.suggestion) {
                ProgressSuggestion.DO_MORE -> {
                    Text(stringResource(R.string.progress_offer), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.progress_offer_detail, proposedStepGoal),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = onAccept, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.progress_offer_accept))
                    }
                    Text(stringResource(R.string.progress_offer_optional), style = MaterialTheme.typography.bodySmall)
                }
                ProgressSuggestion.NO_CHANGE ->
                    Text(stringResource(R.string.progress_keep_as_is), style = MaterialTheme.typography.bodyMedium)
                ProgressSuggestion.NO_CHANGE_NOT_SAFE ->
                    Text(stringResource(R.string.progress_not_safe), style = MaterialTheme.typography.bodyMedium)
                ProgressSuggestion.SEE_SOMEBODY ->
                    Text(stringResource(R.string.progress_see_somebody), style = MaterialTheme.typography.bodyMedium)
                ProgressSuggestion.KEEP_GOING -> Unit
            }
        }
    }
}

// ----- Exercises ------------------------------------------------------------------------------

/**
 * One exercise, as a row to add or a row already in the plan.
 *
 * Deliberately quieter than the card it replaces: a name, what it is for, and a button. The
 * ranking and the reasoning behind it still decide the order, they are just no longer shouted.
 */
@Composable
private fun ExerciseRow(
    suggestion: Suggestion,
    inPlan: Boolean,
    waitOn: Boolean = false,
    onAdd: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (inPlan) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(suggestion.exercise.nameRes), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(suggestion.exercise.whyRes), style = MaterialTheme.typography.bodySmall)

            if (waitOn) {
                // The one judgement kept on this screen, and only as a caution.
                Text(
                    stringResource(R.string.advisor_wait_on),
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusColors.warning,
                )
            }

            if (inPlan) {
                Text(stringResource(R.string.advisor_already_in_plan), style = MaterialTheme.typography.bodySmall)
            } else {
                OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.advisor_add))
                }
            }
        }
    }
}

// ----- The questions ------------------------------------------------------------------------

@Composable
private fun AboutYouForm(profile: PatientProfile, onChange: (PatientProfile) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Shared with Settings, so the patient types these once (see ui/components).
        BodyMeasurementFields(profile, onChange)

        // Gated by the goal, exactly as onboarding gates them. Somebody here to stay fit has no
        // doctor, no treated body part, no operation date and no injury to date -- asking anyway
        // implies the app thinks they are a patient, and six unanswerable questions are how a
        // healthy person decides this app is not for them.
        //
        // Their answers are not lost by being hidden: the defaults are "no injury, stands
        // freely", which is what the advisor should assume about them. If that stops being true,
        // the goal in Settings is the thing to change.
        if (profile.goal?.asksAboutInjury == true) InjuryFields(profile, onChange)
        if (profile.goal?.asksAboutStanding == true) StandingFields(profile, onChange)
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




