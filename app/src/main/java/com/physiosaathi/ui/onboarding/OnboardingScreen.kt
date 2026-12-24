package com.physiosaathi.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.domain.Goal
import com.physiosaathi.ui.account.LoginDestination
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.caregiver.ShareIdCard
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.InjuryFields
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PagerDots
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.moveSpec
import com.physiosaathi.ui.components.rememberCameraPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.components.stepTransition
import com.physiosaathi.ui.theme.PanelTone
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

    Scaffold(
        topBar = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PhysioTopBar(
                    stringResource(R.string.onboarding_step_of, state.step.ordinal + 1, OnboardingStep.entries.size),
                    onBack = if (state.step == OnboardingStep.LANGUAGE) null else viewModel::back,
                )
                PagerDots(OnboardingStep.entries.size, state.step.ordinal, Modifier.padding(bottom = 8.dp))
            }
        },
        // The login page has buttons of its own, and no way past it without using them.
        bottomBar = {
            if (state.step != OnboardingStep.ACCOUNT) {
                NextButton(state) {
                    when (state.step) {
                        OnboardingStep.ABOUT_YOU -> viewModel.nextFromAboutYou()
                        OnboardingStep.PERMISSIONS -> viewModel.finish(onFinished)
                        else -> viewModel.next()
                    }
                }
            }
        },
    ) { padding ->
        AnimatedContent(
            state.step,
            transitionSpec = stepTransition { from, to -> to > from },
            label = "setup step",
        ) { step ->
            ScreenColumn(padding) {
                when (step) {
                    OnboardingStep.LANGUAGE -> {
                        PageTitle(R.string.language_title)
                        LanguagePicker()
                    }

                    OnboardingStep.ACCOUNT -> LoginScreen(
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

                    OnboardingStep.GOAL -> GoalPage(state.goal, viewModel::setGoal)
                    OnboardingStep.ABOUT_YOU -> AboutYouPage(state, viewModel)
                    OnboardingStep.DOCTOR -> {
                        LaunchedEffect(Unit) { viewModel.loadShareId() }
                        PageTitle(R.string.setup_doctor_title, R.string.setup_doctor_detail)
                        ShareIdCard(state.shareId, AccountRole.PATIENT)
                    }

                    OnboardingStep.PERMISSIONS -> PermissionsPage(state.goal)
                }
            }
        }
    }
}

/** What the page is asking, and why. */
@Composable
private fun PageTitle(@StringRes title: Int, @StringRes detail: Int? = null) {
    Text(stringResource(title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
    if (detail != null) {
        Text(
            stringResource(detail),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NextButton(state: OnboardingUiState, onNext: () -> Unit) {
    BottomActions {
        Button(
            onClick = onNext,
            // No default goal: one picked for someone is a goal nobody chose, and everything
            // branches on it.
            enabled = state.step != OnboardingStep.GOAL || state.goal != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(
                stringResource(if (state.step == OnboardingStep.PERMISSIONS) R.string.action_get_started else R.string.action_next),
                style = MaterialTheme.typography.titleMedium,
            )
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
private fun GoalPage(selected: Goal?, onSelect: (Goal) -> Unit) {
    PageTitle(R.string.goal_title, R.string.goal_subtitle)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Goal.entries.forEach { goal ->
            val chosen = goal == selected
            Panel(
                Modifier.selectable(selected = chosen, role = Role.RadioButton, onClick = { onSelect(goal) }),
                tone = if (chosen) PanelTone.LAVENDER else PanelTone.WHITE,
                outlined = chosen,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RadioButton(selected = chosen, onClick = null)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(goalLabel(goal)), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(goalDetail(goal)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Age, height and weight, plus whatever else the chosen goal makes worth asking.
 *
 * Everything on this page is optional. The app says less when it knows less, rather than
 * guessing, and nobody should be stopped at a form on their first day.
 */
@Composable
private fun AboutYouPage(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val profile = state.profile
    PageTitle(R.string.about_you_title, aboutYouWhy(profile.goal))
    if (state.askName) {
        PhysioField(
            value = state.patientName,
            onValueChange = viewModel::setPatientName,
            label = { Text(stringResource(R.string.label_patient_name)) },
            isError = state.showNameError,
            supportingText = if (state.showNameError) {
                { Text(stringResource(R.string.error_name_required)) }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    BodyMeasurementFields(profile, viewModel::setProfile)
    if (profile.goal?.asksAboutInjury == true) InjuryFields(profile, viewModel::setProfile)
    if (profile.goal?.asksAboutStanding == true) StandingFields(profile, viewModel::setProfile)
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
private fun PermissionsPage(goal: Goal?) {
    val camera = rememberCameraPermission()
    val activity = rememberStepPermission()
    val notifications = rememberNotificationPermission()

    PageTitle(R.string.permissions_title, R.string.permissions_subtitle)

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
}

@Composable
private fun PermissionRow(@StringRes title: Int, @StringRes why: Int, state: PermissionState) {
    Panel(Modifier.animateContentSize(moveSpec())) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(why),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.granted) {
            Text("✓ " + stringResource(R.string.permission_allowed), style = MaterialTheme.typography.titleSmall, color = StatusColors.good)
        } else {
            FilledTonalButton(onClick = state.request, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.permission_allow))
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
