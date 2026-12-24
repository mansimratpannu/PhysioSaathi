package com.physiosaathi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.domain.Mobility
import com.physiosaathi.domain.PainAtRest
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.RecoveryStage
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.session.sideLabel

/**
 * The questions about an injury: which part, which side, how much it hurts, how recent.
 *
 * Onboarding asks them only of someone whose goal
 * is [com.physiosaathi.domain.Goal.RECOVER] -- somebody here to lose weight has no affected
 * side, and being asked which of their knees is injured is both useless and alarming.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InjuryFields(
    profile: PatientProfile,
    onChange: (PatientProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.advisor_areas), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyPart.entries.forEach { part ->
                val on = part in profile.affectedAreas
                ChoicePill(
                    selected = on,
                    onClick = {
                        val areas = if (on) profile.affectedAreas - part else profile.affectedAreas + part
                        onChange(profile.copy(affectedAreas = areas))
                    },
                    // The words are kept as they stand in a sentence.
                    label = { Text(stringResource(partLabel(part)).replaceFirstChar { it.titlecase() }) },
                )
            }
        }

        Text(stringResource(R.string.advisor_side), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Side.entries.forEach { side ->
                ChoicePill(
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
    }
}

/**
 * How steadily the person can stand.
 *
 * It decides whether the app sets a step goal at all, and how high, so it is asked of anyone
 * whose balance might be affected, whatever brought them here. Everyone else is taken to stand
 * freely until they say otherwise.
 */
@Composable
fun StandingFields(
    profile: PatientProfile,
    onChange: (PatientProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

fun partLabel(part: BodyPart): Int = when (part) {
    BodyPart.KNEE -> R.string.rec_part_knee
    BodyPart.ANKLE -> R.string.rec_part_ankle
    BodyPart.HIP -> R.string.rec_part_hip
    BodyPart.SHOULDER -> R.string.rec_part_shoulder
    BodyPart.NECK -> R.string.rec_part_neck
}

fun painLabel(pain: PainAtRest): Int = when (pain) {
    PainAtRest.NONE -> R.string.pain_none
    PainAtRest.SOME -> R.string.pain_some
    PainAtRest.BAD -> R.string.pain_bad
}

fun stageLabel(stage: RecoveryStage): Int = when (stage) {
    RecoveryStage.UNKNOWN -> R.string.stage_unknown
    RecoveryStage.FRESH -> R.string.stage_fresh
    RecoveryStage.HEALING -> R.string.stage_healing
    RecoveryStage.SETTLED -> R.string.stage_settled
}

fun mobilityLabel(mobility: Mobility): Int = when (mobility) {
    Mobility.SITTING_ONLY -> R.string.mobility_sitting_only
    Mobility.STANDS_WITH_SUPPORT -> R.string.mobility_with_support
    Mobility.STANDS_FREELY -> R.string.mobility_free
}
