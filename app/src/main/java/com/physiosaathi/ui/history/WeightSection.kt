package com.physiosaathi.ui.history

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.WeightRepository
import com.physiosaathi.data.WeightReview
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.BmiBand
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.ProgressSuggestion
import com.physiosaathi.domain.WeightProgress
import com.physiosaathi.domain.WeightTrend
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.util.todayEpochDay
import java.util.Locale
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WeightUiState(
    val profile: PatientProfile = PatientProfile(),
    val review: WeightReview = WeightReview(),
) {
    /** For somebody here to lose weight. Anybody else sees only the figure, if they gave one. */
    val following: Boolean get() = profile.goal == Goal.LOSE_WEIGHT
    val isShown: Boolean get() = following || profile.bmiBand != null
}

class WeightViewModel(
    settings: SettingsRepository,
    private val weights: WeightRepository,
    history: HistoryRepository,
) : ViewModel() {

    val state: StateFlow<WeightUiState> = combine(settings.settings, weights.weighings) { s, _ ->
        WeightUiState(
            profile = s.profile,
            review = weights.review(s.profile, history.sessionCount(), todayEpochDay()),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WeightUiState())

    /** Saves a weighing the patient just typed in. The trend follows by itself. */
    fun record(kilograms: Float) = viewModelScope.launch {
        weights.record(day = todayEpochDay(), kilograms = kilograms, nowMillis = System.currentTimeMillis())
    }

    companion object {
        val Factory = physioViewModelFactory {
            WeightViewModel(it.settingsRepository, it.weightRepository, it.historyRepository)
        }
    }
}

/** Weight, at the foot of Progress. It reports; it never offers to change the doctor's plan. */
@Composable
fun WeightSection(viewModel: WeightViewModel = viewModel(factory = WeightViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WeightCards(state, onRecord = { viewModel.record(it) })
}

@Composable
internal fun WeightCards(state: WeightUiState, onRecord: (Float) -> Unit) {
    if (!state.isShown) return
    SectionHeading(stringResource(R.string.advisor_weight_title))
    BodyWeightCard(state.profile)
    if (state.following) {
        if (state.review.trend != WeightTrend.TOO_SOON) TrendCard(state.review)
        WeighInCard(due = state.review.askForAWeighing, onRecord = onRecord)
    }
}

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
    Panel(tone = if (band == BmiBand.HEALTHY) PanelTone.MINT else PanelTone.WHITE) {
        if (band == null || bmi == null) {
            Text(stringResource(R.string.advisor_weight_unknown), style = MaterialTheme.typography.bodyLarge)
            return@Panel
        }
        Text(
            stringResource(
                when (band) {
                    BmiBand.UNDERWEIGHT -> R.string.advisor_weight_under
                    BmiBand.HEALTHY -> R.string.advisor_weight_healthy
                    BmiBand.OVERWEIGHT -> R.string.advisor_weight_over
                    BmiBand.HIGH -> R.string.advisor_weight_high
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (band == BmiBand.HEALTHY) StatusColors.good else StatusColors.caution,
        )
        Text(stringResource(R.string.advisor_weight_bmi, oneDecimal(bmi)), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.advisor_weight_standard), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.advisor_weight_caveat), style = MaterialTheme.typography.bodySmall)
    }
}

/** The box to put a weighing in, and a nudge when it has been a while. */
@Composable
private fun WeighInCard(due: Boolean, onRecord: (Float) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val value = typed.trim().replace(',', '.').toFloatOrNull()
    val usable = value != null && WeightProgress.isPlausible(value)

    Panel(tone = if (due) PanelTone.PEACH else PanelTone.WHITE) {
        if (due) {
            Text(stringResource(R.string.progress_weigh_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.progress_weigh_why), style = MaterialTheme.typography.bodyMedium)
        }
        PhysioField(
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
        OutlinedButton(
            onClick = { value?.let(onRecord); typed = "" },
            enabled = usable,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.progress_weigh_save)) }
    }
}

/** What the weighings add up to. Anything to be done about it is between them and the doctor. */
@Composable
private fun TrendCard(review: WeightReview) {
    Panel {
        Text(
            stringResource(
                when (review.trend) {
                    WeightTrend.TOO_SOON -> R.string.progress_too_soon
                    WeightTrend.LOSING -> R.string.progress_losing
                    WeightTrend.BARELY_MOVING -> R.string.progress_barely
                    WeightTrend.STUCK -> R.string.progress_stuck
                    WeightTrend.FALLING_FAST -> R.string.progress_fast
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = when (review.trend) {
                WeightTrend.LOSING -> StatusColors.good
                WeightTrend.FALLING_FAST -> StatusColors.caution
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        if (review.lostKg > 0.05f) {
            Text(stringResource(R.string.progress_lost, oneDecimal(review.lostKg)), style = MaterialTheme.typography.bodyLarge)
        } else if (review.lostKg < -0.05f) {
            Text(stringResource(R.string.progress_gained, oneDecimal(-review.lostKg)), style = MaterialTheme.typography.bodyLarge)
        }
        when (review.suggestion) {
            ProgressSuggestion.KEEP_GOING -> null
            ProgressSuggestion.NO_CHANGE -> R.string.progress_keep_as_is
            ProgressSuggestion.ASK_THE_DOCTOR -> R.string.progress_ask_doctor
            ProgressSuggestion.SEE_SOMEBODY -> R.string.progress_see_somebody
        }?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun oneDecimal(value: Float): String {
    val locale: Locale = LocalConfiguration.current.locales[0]
    return String.format(locale, "%.1f", value)
}
