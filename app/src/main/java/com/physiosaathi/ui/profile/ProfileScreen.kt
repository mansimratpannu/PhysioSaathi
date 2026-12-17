package com.physiosaathi.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
    onSignedOut: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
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
            Text(stringResource(R.string.profile_note), style = MaterialTheme.typography.bodySmall)

            // ----- what they are working towards --------------------------------------
            Text(stringResource(R.string.goal_title), style = MaterialTheme.typography.titleMedium)
            // Goal? on purpose: somebody who onboarded before this question existed has no
            // goal, and none of the buttons should look chosen for them.
            RadioOptions<Goal?>(
                options = Goal.entries,
                selected = s.profile.goal,
                label = { stringResource(goalLabel(it ?: Goal.RECOVER)) },
                onSelect = { chosen -> chosen?.let { viewModel.setProfile(s.profile.copy(goal = it)) } },
            )

            // Follows the goal, as everywhere else these are asked. Balance does change over
            // time, which is why it is editable at all -- but somebody whose goal is to stay
            // active is not asked whether they feel dizzy on their feet.
            if (s.profile.goal?.asksAboutStanding == true) {
                StandingFields(s.profile, viewModel::setProfile)
            }

            AccountSection(viewModel, onSignedOut)
        }
    }
}

/**
 * The account: who is signed in, changing the password, signing out.
 *
 * Shown only when an account exists. An app upgraded from a version before accounts is not
 * nagged into making one: somebody halfway through a course of treatment should not meet a
 * sign-up form where their exercises used to be.
 */
@Composable
private fun AccountSection(viewModel: SettingsViewModel, onSignedOut: () -> Unit) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val change by viewModel.passwordChange.collectAsStateWithLifecycle()
    val signedInAs = account ?: return
    var changing by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }

    Section(stringResource(R.string.auth_account)) {
        Text(
            stringResource(R.string.auth_signed_in_as, signedInAs.email),
            style = MaterialTheme.typography.bodyLarge,
        )

        if (!changing) {
            OutlinedButton(onClick = { changing = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auth_change_password))
            }
        } else {
            PasswordField(current, { current = it }, R.string.auth_password_current)
            PasswordField(fresh, { fresh = it }, R.string.auth_password_new)
            PasswordField(repeat, { repeat = it }, R.string.auth_password_repeat)
            when (val c = change) {
                is PasswordChangeState.Problems -> c.problems.forEach { ProblemText(it) }
                PasswordChangeState.WrongPassword -> Text(
                    stringResource(R.string.err_wrong_credentials),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusColors.warning,
                )
                PasswordChangeState.Changed -> Text(
                    stringResource(R.string.auth_password_changed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusColors.good,
                )
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        changing = false
                        current = ""
                        fresh = ""
                        repeat = ""
                        viewModel.dismissPasswordChange()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = { viewModel.changePassword(current, fresh, repeat) },
                    enabled = change != PasswordChangeState.Busy &&
                        current.isNotBlank() && fresh.isNotBlank() && repeat.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_save)) }
            }
        }

        OutlinedButton(
            onClick = { viewModel.signOut(onSignedOut) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.auth_sign_out)) }
        // Said plainly, because "sign out" sounds like "delete my things" to anybody who has
        // ever lost a photo album to an app.
        Text(stringResource(R.string.auth_sign_out_detail), style = MaterialTheme.typography.bodySmall)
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
