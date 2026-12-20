package com.physiosaathi.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.SecurityQuestions
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.PlannedExercise
import com.physiosaathi.domain.Recommender
import com.physiosaathi.domain.StepGoalAdvice
import com.physiosaathi.domain.StepGoalReason
import com.physiosaathi.sync.SyncErrorKind
import com.physiosaathi.ui.account.PasswordField
import com.physiosaathi.ui.account.ProblemText
import com.physiosaathi.ui.advisor.reasonText
import com.physiosaathi.ui.components.BodyMeasurementFields
import com.physiosaathi.ui.components.InjuryFields
import com.physiosaathi.ui.components.LanguagePicker
import com.physiosaathi.ui.components.PatientDetailsForm
import com.physiosaathi.ui.components.PermissionState
import com.physiosaathi.ui.components.StandingFields
import com.physiosaathi.ui.components.Stepper
import com.physiosaathi.ui.components.rememberCameraPermission
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.theme.StatusColors
import com.physiosaathi.ui.walk.rememberStepPermission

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
                    name = state.patientName,
                    onName = viewModel::setPatientName,
                    onEmail = viewModel::setAccountEmail,
                    onPassword = viewModel::setAccountPassword,
                    onRepeat = viewModel::setAccountRepeat,
                    onQuestion = viewModel::setSecurityQuestion,
                    onAnswer = viewModel::setSecurityAnswer,
                    onBack = viewModel::back,
                    onCreate = viewModel::createAccount,
                    onMode = viewModel::setAccountMode,
                    onServerAddress = viewModel::setRecoveryServerAddress,
                    onRecover = viewModel::recoverAccount,
                    googleOffered = viewModel.googleOffered,
                    onRecoverWithGoogle = viewModel::recoverWithGoogle,
                )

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

                OnboardingStep.PLAN -> StarterPlanPage(
                    plan = state.plan,
                    onSets = viewModel::setSets,
                    onReps = viewModel::setReps,
                    onTimes = viewModel::setTimesPerDay,
                    onRemove = viewModel::removeFromPlan,
                    onDecline = { viewModel.declinePlan(); viewModel.next() },
                    onRestore = viewModel::restorePlan,
                    onStepGoal = viewModel::setStepGoal,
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
    name: String,
    onName: (String) -> Unit,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onQuestion: (String) -> Unit,
    onAnswer: (String) -> Unit,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onMode: (AccountMode) -> Unit,
    onServerAddress: (String) -> Unit,
    onRecover: () -> Unit,
    googleOffered: Boolean,
    onRecoverWithGoogle: (android.content.Context) -> Unit,
) {
    val recovering = fields.mode == AccountMode.RECOVER

    Text(
        stringResource(if (recovering) R.string.auth_recover_title else R.string.auth_create_title),
        style = MaterialTheme.typography.headlineSmall,
    )

    // Offered before anything is typed. Somebody replacing a lost phone should not have to fill
    // in a new account and discover afterwards that their records could have come back.
    ModeToggle(selected = fields.mode, enabled = !fields.busy, onMode = onMode)

    Text(
        stringResource(if (recovering) R.string.auth_recover_note else R.string.auth_why_password),
        style = MaterialTheme.typography.bodyMedium,
    )

    if (recovering) {
        OutlinedTextField(
            value = fields.serverAddress,
            onValueChange = onServerAddress,
            label = { Text(stringResource(R.string.auth_recover_address)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )

        // Right under the address, before the email and password: somebody who backed up with
        // Google has neither a password nor a security question to type, and should not have to
        // read past boxes that do not apply to them to find their way in.
        if (googleOffered) {
            val context = LocalContext.current
            Text(stringResource(R.string.auth_recover_google_note), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                onClick = { onRecoverWithGoogle(context) },
                enabled = fields.readyToRecoverWithGoogle && !fields.busy,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(stringResource(R.string.auth_recover_google), style = MaterialTheme.typography.titleMedium)
            }
            fields.googleProblem?.let { problem ->
                Text(
                    stringResource(
                        when (problem) {
                            com.physiosaathi.ui.account.GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                            com.physiosaathi.ui.account.GoogleProblem.FAILED -> R.string.backup_google_sheet_failed
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusColors.warning,
                )
            }
            if (fields.recoveringWithGoogle) {
                fields.recoveryError?.let { kind ->
                    Text(
                        stringResource(recoveryErrorText(kind, google = true)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusColors.warning,
                    )
                }
            }
            HorizontalDivider()
        }
    }

    // Asked here because this page now comes before the details page, and signing up needs a
    // name. Recovering does not: the name comes back with the backup.
    if (!recovering) {
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text(stringResource(R.string.label_patient_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    OutlinedTextField(
        value = fields.email,
        onValueChange = onEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(fields.password, onPassword, R.string.auth_password)
    // No repeat box when recovering: they are proving a password they already have, and asking
    // somebody to type an existing password twice only invites a typo in the second box.
    if (!recovering) {
        PasswordField(fields.repeatPassword, onRepeat, R.string.auth_password_repeat)
    }

    Text(stringResource(R.string.auth_security_question), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(
            if (recovering) R.string.auth_recover_question_note else R.string.auth_security_question_pick
        ),
        style = MaterialTheme.typography.bodySmall,
    )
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
    // A Google recovery's error is shown by the Google button above, where they pressed.
    fields.recoveryError?.takeIf { !fields.recoveringWithGoogle }?.let { kind ->
        Text(
            stringResource(recoveryErrorText(kind, google = false)),
            style = MaterialTheme.typography.bodyMedium,
            color = StatusColors.warning,
        )
    }

    Card {
        Text(
            stringResource(R.string.auth_local_note),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }

    NavButtons(
        onBack = onBack,
        nextLabel = stringResource(
            if (recovering) R.string.auth_recover_action else R.string.action_next
        ),
        onNext = if (recovering) onRecover else onCreate,
        nextEnabled = (
            if (recovering) fields.readyToRecover else fields.complete && name.isNotBlank()
        ) && !fields.busy,
    )
}

/**
 * The two ways in, side by side, before anything is typed.
 *
 * A pill rather than two chips: chips read as filters that could both be off, and this is a
 * choice that is always one or the other. The selected half is filled, so which one is live is
 * legible at arm's length -- this app is used by people holding a phone further away than a
 * designer tests at.
 */
@Composable
private fun ModeToggle(selected: AccountMode, enabled: Boolean, onMode: (AccountMode) -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(4.dp)) {
            AccountMode.entries.forEach { mode ->
                val chosen = mode == selected
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (chosen) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Transparent
                    },
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = enabled) { onMode(mode) },
                ) {
                    Text(
                        stringResource(
                            if (mode == AccountMode.CREATE) R.string.auth_tab_create
                            else R.string.auth_tab_login
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        color = if (chosen) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/** Why a recovery did not work, said plainly rather than in the server's terms. */
@StringRes
private fun recoveryErrorText(kind: SyncErrorKind, google: Boolean): Int = when (kind) {
    SyncErrorKind.OFFLINE -> R.string.backup_err_offline
    SyncErrorKind.CANNOT_REACH_SERVER -> R.string.backup_err_server
    SyncErrorKind.SIGN_IN_REFUSED -> R.string.backup_err_refused
    SyncErrorKind.TOO_MANY_TRIES -> R.string.backup_err_too_many_tries
    SyncErrorKind.SERVER_PROBLEM -> R.string.backup_err_problem
    SyncErrorKind.BACKUP_TOO_NEW -> R.string.backup_err_too_new
    SyncErrorKind.INSECURE_ADDRESS -> R.string.backup_err_insecure
    SyncErrorKind.NO_BACKUP_THERE ->
        if (google) R.string.backup_err_no_backup_google else R.string.backup_err_no_backup
    // Recovering, the older password account is joined by typing its password in the box
    // below and pressing the Google button again -- said so, rather than the Settings wording.
    SyncErrorKind.PASSWORD_ACCOUNT_EXISTS -> R.string.auth_recover_google_password_account
    SyncErrorKind.GOOGLE_REFUSED -> R.string.backup_err_google_refused
    SyncErrorKind.GOOGLE_NOT_SET_UP -> R.string.backup_err_google_not_set_up
    SyncErrorKind.DIFFERENT_GOOGLE_ACCOUNT -> R.string.backup_err_different_google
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
    onStepGoal: (Int) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Text(stringResource(R.string.starter_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.starter_subtitle), style = MaterialTheme.typography.bodyLarge)

    // First on the page, before the suggestion. Somebody who already knows what their
    // physiotherapist told them to do should not have to scroll past our guess to say so.
    OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.starter_own))
    }
    Text(stringResource(R.string.starter_own_explain), style = MaterialTheme.typography.bodySmall)

    HorizontalDivider(Modifier.padding(vertical = 4.dp))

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

    StepGoalCard(
        steps = plan.stepGoal,
        reasons = plan.stepGoalReasons,
        onSteps = onStepGoal,
    )

    // The same outcome as making your own plan, worded for somebody who does not want to decide
    // anything today. Two doors to one room on purpose: "I have my own plan" and "not now" are
    // different thoughts, and a person who is thinking the second will not press the first.
    OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.starter_later))
    }
    Text(stringResource(R.string.starter_later_explain), style = MaterialTheme.typography.bodySmall)

    NavButtons(
        onBack = onBack,
        nextLabel = stringResource(R.string.starter_use),
        onNext = onNext,
        nextEnabled = plan.items.isNotEmpty(),
    )
}

/**
 * The daily step target, with the reasoning behind it and a way to disagree.
 *
 * Shown on the plan page because it is the other half of the same question: the plan says what to
 * do in a session, this says what to do with the rest of the day. It is adjustable in steps of
 * 500 rather than a free number, because the figure is advice and false precision would dress it
 * up as a measurement.
 */
@Composable
private fun StepGoalCard(steps: Int, reasons: List<StepGoalReason>, onSteps: (Int) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.starter_steps_title), style = MaterialTheme.typography.titleMedium)

            if (steps <= 0) {
                // Nothing to set, and saying so plainly beats showing a target of zero.
                Text(stringResource(R.string.starter_steps_none), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    stringResource(R.string.starter_steps_value, steps),
                    style = MaterialTheme.typography.headlineSmall,
                    color = StatusColors.brand,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { onSteps(steps - 500) },
                        enabled = steps > StepGoalAdvice.LOWEST,
                    ) { Text("-500") }
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = { onSteps(steps + 500) },
                        enabled = steps < StepGoalAdvice.HIGHEST,
                    ) { Text("+500") }
                }
            }

            reasons.forEach {
                Text(stepReasonText(it), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.starter_steps_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun stepReasonText(reason: StepGoalReason): String = stringResource(
    when (reason) {
        StepGoalReason.SITTING_ONLY -> R.string.step_reason_sitting
        StepGoalReason.NEEDS_SUPPORT -> R.string.step_reason_support
        StepGoalReason.UNSTEADY -> R.string.step_reason_unsteady
        StepGoalReason.PAIN -> R.string.step_reason_pain
        StepGoalReason.FRESH_INJURY -> R.string.step_reason_fresh
        StepGoalReason.AGE -> R.string.step_reason_age
        StepGoalReason.NOTHING_IN_THE_WAY -> R.string.step_reason_clear
    }
)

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
