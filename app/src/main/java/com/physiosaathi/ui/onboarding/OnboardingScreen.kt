package com.physiosaathi.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.account.SecurityQuestions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import com.physiosaathi.domain.PlannedExercise
import com.physiosaathi.domain.Recommender
import com.physiosaathi.ui.advisor.reasonText
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.InjuryFields
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.rememberCameraPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.walk.rememberStepPermission
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.theme.StatusColors

/**
 * First-launch screens: 1) disclaimer, 2) language, 3) patient details.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // The phone's Back button goes to the previous onboarding page.
    BackHandler(enabled = state.step != OnboardingStep.DISCLAIMER) { viewModel.back() }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, color = StatusColors.brand)

            when (state.step) {
                OnboardingStep.DISCLAIMER -> DisclaimerPage(onAccept = viewModel::next)
                OnboardingStep.LANGUAGE -> LanguagePage(onBack = viewModel::back, onNext = viewModel::next)
                OnboardingStep.GOAL -> GoalPage(
                    selected = state.goal,
                    onSelect = viewModel::setGoal,
                    onBack = viewModel::back,
                    onNext = viewModel::next,
                )

                OnboardingStep.ACCOUNT -> AccountPage(
                    fields = state.account,
                    onEmail = viewModel::setAccountEmail,
                    onPassword = viewModel::setAccountPassword,
                    onRepeat = viewModel::setAccountRepeat,
                    onQuestion = viewModel::setSecurityQuestion,
                    onAnswer = viewModel::setSecurityAnswer,
                    onBack = viewModel::back,
                    onCreate = viewModel::createAccount,
                )

                OnboardingStep.DETAILS -> {
                    Text(stringResource(R.string.details_title), style = MaterialTheme.typography.headlineSmall)
                    PatientDetailsForm(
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

                OnboardingStep.PLAN -> StarterPlanPage(
                    plan = state.plan,
                    onSets = viewModel::setSets,
                    onReps = viewModel::setReps,
                    onTimes = viewModel::setTimesPerDay,
                    onRemove = viewModel::removeFromPlan,
                    onDecline = { viewModel.declinePlan(); viewModel.next() },
                    onRestore = viewModel::restorePlan,
                    onBack = viewModel::back,
                    onNext = viewModel::next,
                )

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
/**
 * Making the account.
 *
 * It comes after the person's name, so the name is already known and need not be asked twice,
 * and after the disclaimer, so nobody is asked to set a password before they have been told
 * what the app is and is not.
 */
@Composable
private fun AccountPage(
    fields: AccountFields,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onQuestion: (String) -> Unit,
    onAnswer: (String) -> Unit,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    Text(stringResource(R.string.auth_create_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.auth_why_password), style = MaterialTheme.typography.bodyMedium)

    OutlinedTextField(
        value = fields.email,
        onValueChange = onEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(fields.password, onPassword, R.string.auth_password)
    PasswordField(fields.repeatPassword, onRepeat, R.string.auth_password_repeat)

    Text(stringResource(R.string.auth_security_question), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.auth_security_question_pick), style = MaterialTheme.typography.bodySmall)
    // A chosen question rather than a typed one: left to themselves people write questions
    // with several possible answers, and then cannot get back in.
    SecurityQuestions.ALL.forEach { question ->
        Row(
            Modifier.fillMaxWidth().clickable { onQuestion(question.id) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = question.id == fields.questionId, onClick = { onQuestion(question.id) })
            Text(stringResource(question.textRes), Modifier.padding(start = 8.dp))
        }
    }
    OutlinedTextField(
        value = fields.answer,
        onValueChange = onAnswer,
        label = { Text(stringResource(R.string.auth_security_answer)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    fields.problems.forEach { ProblemText(it) }

    Card {
        Text(
            stringResource(R.string.auth_local_note),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }

    NavButtons(
        onBack = onBack,
        nextLabel = stringResource(R.string.action_next),
        onNext = onCreate,
        nextEnabled = fields.complete && !fields.busy,
    )
}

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

/**
 * The permissions the chosen goal actually needs, each with the reason beside it.
 *
 * Only what the goal needs is asked here. Everything else is still asked later, in the place
 * that needs it -- a prompt for a feature somebody has not met yet is usually refused, and a
 * refusal is much harder to undo than a question deferred. Nothing here blocks finishing:
 * every button can be ignored and the app still works, with less.
 */
/**
 * The plan we suggest, before anybody has agreed to it.
 *
 * Three things must all be true on this screen, and the layout exists to make them obvious:
 * the numbers can be changed, any line can be thrown away, and the whole plan can be refused
 * in favour of building one by hand. A suggestion somebody cannot refuse is a prescription,
 * and this app does not write those.
 */
@Composable
private fun StarterPlanPage(
    plan: StarterPlanState,
    onSets: (Int, Int) -> Unit,
    onReps: (Int, Int) -> Unit,
    onTimes: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onDecline: () -> Unit,
    onRestore: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Text(stringResource(R.string.starter_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.starter_subtitle), style = MaterialTheme.typography.bodyLarge)

    if (plan.suggested.notes.isNotEmpty()) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.suggested.notes.forEach {
                    Text(reasonText(it), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    plan.items.forEachIndexed { index, item ->
        PlannedExerciseCard(
            item = item,
            onSets = { onSets(index, it) },
            onReps = { onReps(index, it) },
            onTimes = { onTimes(index, it) },
            onRemove = { onRemove(index) },
        )
    }

    if (plan.items.isEmpty()) {
        Text(stringResource(R.string.starter_empty), style = MaterialTheme.typography.bodyLarge)
        if (plan.suggested.items.isNotEmpty()) {
            OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_undo))
            }
        }
    }

    // Refusing is a button of the same size as accepting, not a line of small grey text.
    Text(stringResource(R.string.starter_own_explain), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.starter_own))
    }
    NavButtons(
        onBack = onBack,
        nextLabel = stringResource(R.string.starter_use),
        onNext = onNext,
        nextEnabled = plan.items.isNotEmpty(),
    )
}

@Composable
private fun PlannedExerciseCard(
    item: PlannedExercise,
    onSets: (Int) -> Unit,
    onReps: (Int) -> Unit,
    onTimes: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(item.exercise.nameRes), style = MaterialTheme.typography.titleMedium)
            if (item.exercise.oneSided) {
                Text(stringResource(sideLabel(item.side)), style = MaterialTheme.typography.bodyMedium)
            }
            item.reasons.forEach {
                Text(reasonText(it), style = MaterialTheme.typography.bodyMedium)
            }
            item.cautions.forEach {
                Text(reasonText(it), style = MaterialTheme.typography.bodyMedium, color = StatusColors.caution)
            }

            Stepper(
                label = stringResource(R.string.starter_sets),
                value = item.dose.sets,
                range = Recommender.MIN_SETS..Recommender.MAX_SETS,
                onValueChange = onSets,
            )
            Stepper(
                label = stringResource(R.string.starter_reps),
                value = item.dose.repsPerSet,
                range = Recommender.MIN_REPS..Recommender.MAX_REPS,
                onValueChange = onReps,
            )
            Stepper(
                label = stringResource(R.string.starter_times),
                value = item.dose.timesPerDay,
                range = Recommender.MIN_TIMES..Recommender.MAX_TIMES,
                onValueChange = onTimes,
            )
            TextButton(onClick = onRemove) { Text(stringResource(R.string.starter_remove)) }
        }
    }
}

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
private fun DisclaimerPage(onAccept: () -> Unit) {
    Text(stringResource(R.string.disclaimer_title), style = MaterialTheme.typography.headlineSmall)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Text(
            stringResource(R.string.disclaimer_text),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(20.dp),
        )
    }
    Text(stringResource(R.string.disclaimer_privacy), style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(8.dp))
    Button(onClick = onAccept, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.action_i_understand))
    }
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
