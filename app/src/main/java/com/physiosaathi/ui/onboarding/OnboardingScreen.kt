package com.physiosaathi.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.account.LoginDestination
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.caregiver.ShareIdCard
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.InjuryFields
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.rememberCameraPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.walk.rememberStepPermission

/**
 * First-launch setup screens.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    /** "I'm a family member": skip setting up as a patient and follow one instead. */
    onFamilyMember: () -> Unit = {},
    /** Logged in as a doctor: their dashboard, instead of setting up as a patient. */
    onDoctor: () -> Unit = {},
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // The phone's Back button goes to the previous onboarding page.
    BackHandler(enabled = state.step != OnboardingStep.LANGUAGE) { viewModel.back() }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            // 20dp between every child put a step's worth of air between things that
            // belong together, so a handful of fields filled a screen. Panels now carry
            // their own inner rhythm, and this gap only separates the page's sections.
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The account page carries its own centred name and logo.
            if (state.step != OnboardingStep.ACCOUNT) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, color = StatusColors.brand)
                Text(
                    stringResource(
                        R.string.onboarding_step_of,
                        state.step.ordinal + 1,
                        OnboardingStep.entries.size,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (state.step) {
                OnboardingStep.LANGUAGE -> LanguagePage(onBack = viewModel::back, onNext = viewModel::next)
                OnboardingStep.GOAL -> GoalPage(
                    selected = state.goal,
                    onSelect = viewModel::setGoal,
                    onBack = viewModel::back,
                    onNext = viewModel::next,
                )

                OnboardingStep.ACCOUNT -> {
                    LoginScreen(
                        onSignedIn = { destination ->
                            when (destination) {
                                LoginDestination.HOME -> onFinished()
                                LoginDestination.SETUP -> viewModel.loginFinished()
                                LoginDestination.DOCTOR -> onDoctor()
                            }
                        },
                        onFamilyMember = onFamilyMember,
                        embedded = true,
                    )
                    TextButton(onClick = viewModel::back) { Text(stringResource(R.string.action_back)) }
                }

                OnboardingStep.DETAILS -> {
                    Text(stringResource(R.string.details_title), style = MaterialTheme.typography.headlineSmall)
                    PatientDetailsForm(
                        showName = false,
                        patientName = state.patientName,
                        onPatientNameChange = viewModel::setPatientName,
                        doctorName = state.doctorName,
                        onDoctorNameChange = viewModel::setDoctorName,
                        nextVisit = state.nextVisit,
                        onNextVisitChange = viewModel::setNextVisit,
                        showNameError = state.showNameError,
                    )
                    NavButtons(
                        onBack = viewModel::back,
                        nextLabel = stringResource(R.string.action_next),
                        onNext = viewModel::nextFromDetails,
                    )
                }

                OnboardingStep.ABOUT_YOU -> AboutYouPage(
                    profile = state.profile,
                    onChange = viewModel::setProfile,
                    onBack = viewModel::back,
                    onNext = viewModel::next,
                )

                OnboardingStep.DOCTOR -> {
                    LaunchedEffect(Unit) { viewModel.loadShareId() }
                    DoctorPage(state.shareId, onBack = viewModel::back, onNext = viewModel::next)
                }

                OnboardingStep.PERMISSIONS -> PermissionsPage(
                    goal = state.goal,
                    onBack = viewModel::back,
                    onDone = { viewModel.finish(onFinished) },
                )
            }
        }
    }
}


/**
 * The first real question: why are you here?
 *
 * The app began life assuming every user was a physiotherapy patient. They are not, and the
 * answer here is what lets the rest of the app stop assuming it.
 */
@Composable
private fun GoalPage(selected: Goal?, onSelect: (Goal) -> Unit, onBack: () -> Unit, onNext: () -> Unit) {
    Text(stringResource(R.string.goal_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.goal_subtitle), style = MaterialTheme.typography.bodyLarge)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Goal.entries.forEach { goal ->
            val chosen = goal == selected
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (chosen) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
                modifier = Modifier.fillMaxWidth().clickable { onSelect(goal) },
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = chosen, onClick = { onSelect(goal) })
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(stringResource(goalLabel(goal)), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(goalDetail(goal)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    // No default: a goal picked for someone is a goal nobody chose, and everything branches on it.
    NavButtons(
        onBack = onBack,
        nextLabel = stringResource(R.string.action_next),
        onNext = onNext,
        nextEnabled = selected != null,
    )
}

/**
 * Age, height and weight, plus whatever else the chosen goal makes worth asking.
 *
 * Everything on this page is optional. The app says less when it knows less, rather than
 * guessing, and nobody should be stopped at a form on their first day.
 */
@Composable
private fun AboutYouPage(
    profile: PatientProfile,
    onChange: (PatientProfile) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Text(stringResource(R.string.about_you_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(aboutYouWhy(profile.goal)), style = MaterialTheme.typography.bodyLarge)
    BodyMeasurementFields(profile, onChange)
    if (profile.goal?.asksAboutInjury == true) InjuryFields(profile, onChange)
    if (profile.goal?.asksAboutStanding == true) StandingFields(profile, onChange)
    NavButtons(onBack = onBack, nextLabel = stringResource(R.string.action_next), onNext = onNext)
}

/** Where the plan comes from, and the ID the doctor needs to send it. */
@Composable
private fun DoctorPage(shareId: String?, onBack: () -> Unit, onNext: () -> Unit) {
    Text(stringResource(R.string.setup_doctor_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.setup_doctor_detail), style = MaterialTheme.typography.bodyLarge)
    ShareIdCard(shareId, AccountRole.PATIENT)
    NavButtons(onBack = onBack, nextLabel = stringResource(R.string.action_next), onNext = onNext)
}

/**
 * The permissions the chosen goal actually needs, each with the reason beside it.
 *
 * Only what the goal needs is asked here. Everything else is still asked later, in the place
 * that needs it -- a prompt for a feature somebody has not met yet is usually refused, and a
 * refusal is much harder to undo than a question deferred. Nothing here blocks finishing:
 * every button can be ignored and the app still works, with less.
 */
@Composable
private fun PermissionsPage(goal: Goal?, onBack: () -> Unit, onDone: () -> Unit) {
    val camera = rememberCameraPermission()
    val activity = rememberStepPermission()
    val notifications = rememberNotificationPermission()

    Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.permissions_subtitle), style = MaterialTheme.typography.bodyLarge)

    if (goal?.needsCamera == true) {
        PermissionRow(R.string.permission_camera, R.string.permission_camera_why, camera)
    }
    if (goal?.needsActivity != false) {
        PermissionRow(R.string.permission_activity, R.string.permission_activity_why, activity)
    }
    if (goal?.needsNotifications != false) {
        PermissionRow(R.string.permission_notifications, R.string.permission_notifications_why, notifications)
    }

    Text(stringResource(R.string.permissions_optional), style = MaterialTheme.typography.bodyMedium)
    NavButtons(onBack = onBack, nextLabel = stringResource(R.string.action_get_started), onNext = onDone)
}

@Composable
private fun PermissionRow(@StringRes title: Int, @StringRes why: Int, state: PermissionState) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(why), style = MaterialTheme.typography.bodyMedium)
            if (state.granted) {
                Text(stringResource(R.string.permission_allowed), color = StatusColors.good)
            } else {
                FilledTonalButton(onClick = state.request) { Text(stringResource(R.string.permission_allow)) }
            }
        }
    }
}

private fun goalLabel(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight
    Goal.GET_STRONGER -> R.string.goal_get_stronger
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition
}

private fun goalDetail(goal: Goal): Int = when (goal) {
    Goal.RECOVER -> R.string.goal_recover_detail
    Goal.LOSE_WEIGHT -> R.string.goal_lose_weight_detail
    Goal.GET_STRONGER -> R.string.goal_get_stronger_detail
    Goal.STAY_HEALTHY -> R.string.goal_stay_healthy_detail
    Goal.MANAGE_CONDITION -> R.string.goal_manage_condition_detail
}

private fun aboutYouWhy(goal: Goal?): Int = when (goal) {
    Goal.LOSE_WEIGHT -> R.string.about_you_why_weight
    Goal.RECOVER -> R.string.about_you_why_recover
    else -> R.string.about_you_why_general
}

@Composable
private fun LanguagePage(onBack: () -> Unit, onNext: () -> Unit) {
    Text(stringResource(R.string.language_title), style = MaterialTheme.typography.headlineSmall)
    LanguagePicker()
    NavButtons(onBack = onBack, nextLabel = stringResource(R.string.action_next), onNext = onNext)
}

@Composable
private fun NavButtons(onBack: () -> Unit, nextLabel: String, onNext: () -> Unit, nextEnabled: Boolean = true) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(56.dp)) {
            Text(stringResource(R.string.action_back))
        }
        Button(onClick = onNext, enabled = nextEnabled, modifier = Modifier.weight(1f).height(56.dp)) {
            Text(nextLabel)
        }
    }
}
