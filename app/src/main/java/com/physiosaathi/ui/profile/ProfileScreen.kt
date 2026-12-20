package com.physiosaathi.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.Goal
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.RadioOptions
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.history.AwardBadgeRow
import com.physiosaathi.ui.history.LevelCard
import com.physiosaathi.ui.history.HistoryViewModel
import com.physiosaathi.ui.settings.PasswordChangeState
import com.physiosaathi.ui.settings.Section
import com.physiosaathi.ui.settings.SettingsViewModel
import com.physiosaathi.ui.theme.StatusColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The patient's own record: who they are, who is treating them, and their body measurements.
 *
 * Reached from the person icon in the top-left corner of Home. Everything about the PERSON
 * lives here -- who they are, their measurements, what they are working towards, and the
 * account their records are kept under. Settings is for the app's own behaviour and holds
 * none of it, which is why the duplication that used to exist between the two is gone.
 */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    onOpenAwards: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
    awardsViewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory),
) {
    val saved by viewModel.settings.collectAsStateWithLifecycle()
    val s = saved ?: return

    // Typing is held here and written when the field loses focus, through the same saveDetails
    // the settings screen uses. Writing on every keystroke would put a DataStore edit behind
    // every letter of somebody's name.
    var name by rememberSaveable(s.patientName) { mutableStateOf(s.patientName) }
    var doctor by rememberSaveable(s.doctorName) { mutableStateOf(s.doctorName) }

    val account by viewModel.account.collectAsStateWithLifecycle()
    // Open the fields only when asked. The mockup shows a card of values with an Edit button,
    // and that is the right default here too: most visits are to look, not to change.
    var editing by rememberSaveable { mutableStateOf(false) }

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_profile), onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ----- who they are -------------------------------------------------------
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Initials(name.ifBlank { s.patientName })
                Text(
                    name.ifBlank { stringResource(R.string.profile_no_name) },
                    style = MaterialTheme.typography.headlineSmall,
                )
                account?.let { acc ->
                    Text(acc.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(R.string.profile_member_since, memberSince(acc.createdAtMillis)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ----- the numbers, read-only until Edit ----------------------------------
            Text(stringResource(R.string.profile_personal), style = MaterialTheme.typography.titleMedium)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!editing) {
                        ValueRow(R.string.label_age, s.profile.ageYears?.let { stringResource(R.string.profile_years, it) })
                        ValueRow(R.string.label_height, s.profile.heightCm?.let { stringResource(R.string.profile_cm, it) })
                        ValueRow(R.string.label_weight, s.profile.weightKg?.let { stringResource(R.string.profile_kg, it) })
                        ValueRow(R.string.label_doctor_name, doctor.ifBlank { null })
                        TextButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.action_edit))
                        }
                    } else {
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                viewModel.saveDetails(it, doctor, s.nextVisit)
                            },
                            label = { Text(stringResource(R.string.label_patient_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = doctor,
                            onValueChange = {
                                doctor = it
                                viewModel.saveDetails(name, it, s.nextVisit)
                            },
                            label = { Text(stringResource(R.string.label_doctor_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        BodyMeasurementFields(s.profile, viewModel::setProfile)
                        TextButton(onClick = { editing = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.action_done))
                        }
                    }
                }
            }

            // The goal question is asked once, during onboarding, and is not repeated here.
            // NOTE: it is therefore no longer changeable at all after that first run, though
            // it still decides which standing questions appear below and what the plan
            // recommends. Somebody who came to recover from an operation and later just wants
            // to stay active has no way to say so.

            // Follows the goal, as everywhere else these are asked. Balance does change over
            // time, which is why it is editable at all -- but somebody whose goal is to stay
            // active is not asked whether they feel dizzy on their feet.
            if (s.profile.goal?.asksAboutStanding == true) {
                StandingFields(s.profile, viewModel::setProfile)
            }

            // What they have earned, under who they are, behind a button.
            //
            // The count comes from HistoryViewModel because that is where the days, walks and
            // steps are already gathered; building a second view model to recount the same
            // rows would be two places to get it wrong. Its flows stop when this screen goes
            // away, so nothing keeps running behind the profile.
            // The level, then the badges, as in the design supplied. The design counts XP;
            // this counts awards, because awards are a thing the app actually knows. An XP
            // number would have had to be invented, and a figure a patient cannot check is
            // the one kind of figure this app does not show.
            val awards by awardsViewModel.awards.collectAsStateWithLifecycle()
            LevelCard(awards.earned.size, Modifier.padding(top = 4.dp))
            AwardBadgeRow(awards, onOpenAwards)
            Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}


/** The same wording as the onboarding question, so the two screens cannot drift apart. */
private fun goalLabel(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight
    Goal.GET_STRONGER -> R.string.goal_get_stronger
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition
}

/**
 * The patient's initial in a ring, in place of the photograph the design asks for.
 *
 * This app stores no images, deliberately and as a documented decision: a photograph of a
 * patient is health data the moment it sits beside their condition, and the app also turns
 * off Android's own backup so nothing leaves the phone unasked. A letter carries the same
 * "this is you" without any of that.
 */
@Composable
private fun Initials(name: String) {
    val letter = name.trim().firstOrNull()?.uppercase() ?: "?"
    Box(
        Modifier
            .size(96.dp)
            .border(3.dp, StatusColors.brand, CircleShape)
            .padding(4.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = MaterialTheme.typography.headlineLarge)
    }
}

/** One "Label ....... value" line. A missing value says so rather than showing a blank. */
@Composable
private fun ValueRow(@StringRes label: Int, value: String?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            value ?: stringResource(R.string.profile_not_set),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The account's creation date, in the patient's own language. */
@Composable
private fun memberSince(millis: Long): String {
    val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
}
