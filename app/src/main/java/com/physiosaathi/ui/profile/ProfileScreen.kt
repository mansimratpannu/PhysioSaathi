package com.physiosaathi.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.ui.caregiver.ShareIdText
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.InitialBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.history.AwardBadgeRow
import com.physiosaathi.ui.history.HistoryViewModel
import com.physiosaathi.ui.history.LevelCard
import com.physiosaathi.ui.settings.SettingsViewModel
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
    val shareId by viewModel.shareId.collectAsStateWithLifecycle()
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
                InitialBadge(name.ifBlank { s.patientName }, size = 96.dp)
                Text(
                    name.ifBlank { stringResource(R.string.profile_no_name) },
                    style = MaterialTheme.typography.headlineSmall,
                )
                shareId?.let { ShareIdText(it, MaterialTheme.typography.titleMedium) }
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
            SectionHeading(stringResource(R.string.profile_personal))
            Panel(spacing = if (editing) 12.dp else 0.dp) {
                if (!editing) {
                    ValueRow(R.string.label_age, s.profile.ageYears?.let { stringResource(R.string.profile_years, it) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ValueRow(R.string.label_height, s.profile.heightCm?.let { stringResource(R.string.profile_cm, it) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ValueRow(R.string.label_weight, s.profile.weightKg?.let { stringResource(R.string.profile_kg, it) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ValueRow(R.string.label_doctor_name, doctor.ifBlank { null })
                    FilledTonalButton(
                        onClick = { editing = true },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_edit))
                    }
                } else {
                    PhysioField(
                        value = name,
                        onValueChange = {
                            name = it
                            viewModel.saveDetails(it, doctor, s.nextVisit)
                        },
                        label = { Text(stringResource(R.string.label_patient_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PhysioField(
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
                    Button(
                        onClick = { editing = false },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Text(stringResource(R.string.action_done))
                    }
                }
            }

            // Follows the goal, as everywhere else these are asked. Balance does change over
            // time, which is why it is editable at all -- but somebody whose goal is to stay
            // active is not asked whether they feel dizzy on their feet.
            if (s.profile.goal?.asksAboutStanding == true) {
                Panel { StandingFields(s.profile, viewModel::setProfile) }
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

/** One "Label ....... value" line. A missing value says so rather than showing a blank. */
@Composable
private fun ValueRow(@StringRes label: Int, value: String?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            value ?: stringResource(R.string.profile_not_set),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The account's creation date, in the patient's own language. */
@Composable
private fun memberSince(millis: Long): String {
    val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
}


