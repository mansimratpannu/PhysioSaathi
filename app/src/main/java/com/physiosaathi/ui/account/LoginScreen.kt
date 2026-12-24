package com.physiosaathi.ui.account

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.AccountRole
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.Credentials
import com.physiosaathi.ui.components.PhysioField
import com.physiosaathi.ui.components.SegmentedPills
import com.physiosaathi.ui.theme.StatusColors

/**
 * The login page: who they are at the top, then the ways in.
 *
 * Shown on first launch, after the language ([embedded] in setup), and by itself whenever
 * nobody is signed in. There is no way round it.
 */
@Composable
fun LoginScreen(
    onSignedIn: (LoginDestination) -> Unit,
    /** "I'm a family member": follow a patient's progress with an invite code. */
    onFamilyMember: (() -> Unit)? = null,
    viewModel: LoginViewModel = viewModel(factory = LoginViewModel.Factory),
    embedded: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.done) { state.done?.let(onSignedIn) }

    // Logging in shows the ways in first, and the email form only once it is chosen.
    var typingEmail by rememberSaveable { mutableStateOf(false) }
    val signingUp = state.mode == LoginMode.SIGN_UP
    BackHandler(enabled = signingUp || typingEmail) {
        if (signingUp) viewModel.setMode(LoginMode.LOG_IN) else typingEmail = false
    }

    Column(
        if (embedded) Modifier.fillMaxWidth() else
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // First on the page, because it decides which half of the app they get.
        SegmentedPills(
            options = listOf(AccountRole.PATIENT, AccountRole.DOCTOR),
            selected = state.role,
            label = {
                stringResource(if (it == AccountRole.DOCTOR) R.string.auth_role_doctor else R.string.auth_role_patient)
            },
            onSelect = viewModel::setRole,
        )
        AuthHeader(
            stringResource(
                when {
                    signingUp -> R.string.auth_create_title
                    state.role == AccountRole.DOCTOR -> R.string.auth_login_subtitle_doctor
                    else -> R.string.auth_login_subtitle
                },
            ),
            markHeight = if (signingUp || typingEmail) 72.dp else 136.dp,
        )
        when {
            signingUp -> SignUpFields(state, viewModel)
            typingEmail -> EmailFields(state, viewModel, onBack = { typingEmail = false })
            else -> AuthButton(
                R.string.auth_login_with_email,
                onClick = { typingEmail = true },
                enabled = !state.busy,
                icon = R.drawable.ic_mail,
            )
        }

        // Google comes second: email and password work on a phone with no Play services at all.
        if (viewModel.googleOffered && (signingUp || !typingEmail)) {
            val context = LocalContext.current
            GoogleButton(
                if (signingUp) R.string.auth_google_signup else R.string.auth_login_with_google,
                onClick = { viewModel.continueWithGoogle(context) },
                enabled = !state.busy,
            )
        }

        if (!signingUp && !typingEmail) Outcome(state)

        if (signingUp) {
            PromptLink(
                R.string.auth_have_account_prompt,
                R.string.auth_log_in,
                onClick = { viewModel.setMode(LoginMode.LOG_IN) },
                enabled = !state.busy,
            )
        } else {
            PromptLink(
                R.string.auth_no_account_prompt,
                R.string.auth_sign_up,
                onClick = { viewModel.setMode(LoginMode.SIGN_UP) },
                enabled = !state.busy,
            )
        }

        // Said before an account is made, because from then on their records are online.
        Text(
            stringResource(
                if (state.role == AccountRole.DOCTOR) R.string.auth_online_note_doctor
                else R.string.auth_online_note,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onFamilyMember != null && !signingUp && !typingEmail) {
            TextButton(onClick = onFamilyMember, enabled = !state.busy) {
                Text(stringResource(R.string.caregiver_entry))
            }
        }
    }

    state.otherOwner?.let { OtherOwnerDialog(it, viewModel) }
    if (state.choosingRecords) ChooseRecordsDialog(viewModel)
}

/**
 * How the last attempt is going or went. On a form this sits just above its button: below it, the
 * keyboard would cover the one line that says what to do.
 */
@Composable
private fun Outcome(state: LoginUiState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.problems.forEach { ProblemText(it) }
    state.error?.let { ErrorText(it) }
    state.googleProblem?.let { GoogleProblemText(it) }
    state.resetSentTo?.let {
        Text(
            stringResource(R.string.auth_reset_sent, it),
            style = MaterialTheme.typography.bodyMedium,
            color = StatusColors.good,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmailFields(state: LoginUiState, viewModel: LoginViewModel, onBack: () -> Unit) {
    PillEmailField(state.email, viewModel::setEmail)
    PillPasswordField(state.password, viewModel::setPassword, imeAction = ImeAction.Done)
    Outcome(state)
    AuthButton(R.string.auth_log_in, onClick = viewModel::submit, enabled = !state.busy)
    PromptLink(
        R.string.auth_forgot,
        R.string.auth_send_reset,
        onClick = viewModel::forgotPassword,
        enabled = !state.busy,
    )
    TextButton(onClick = onBack, enabled = !state.busy) { Text(stringResource(R.string.action_back)) }
}

@Composable
private fun SignUpFields(state: LoginUiState, viewModel: LoginViewModel) {
    PillField(
        state.name,
        viewModel::setName,
        R.string.auth_name,
        KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        R.drawable.ic_profile,
    )
    PillEmailField(state.email, viewModel::setEmail)
    PillPasswordField(state.password, viewModel::setPassword)
    PillPasswordField(
        state.repeatPassword,
        viewModel::setRepeatPassword,
        R.string.auth_password_repeat,
        imeAction = ImeAction.Done,
    )
    Outcome(state)
    AuthButton(R.string.auth_sign_up, onClick = viewModel::submit, enabled = !state.busy)
}

/** Somebody else's records are on this phone. Asked, because removing them cannot be undone here. */
@Composable
private fun OtherOwnerDialog(owner: String, viewModel: LoginViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::cancelWaiting,
        title = { Text(stringResource(R.string.auth_other_owner_title)) },
        text = { Text(stringResource(R.string.auth_other_owner_text, owner)) },
        confirmButton = {
            TextButton(onClick = viewModel::replaceOtherOwner) {
                Text(stringResource(R.string.auth_other_owner_replace), color = StatusColors.warning)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::cancelWaiting) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** This phone and the account both hold records. Never settled for them: one of the two is lost. */
@Composable
private fun ChooseRecordsDialog(viewModel: LoginViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::cancelWaiting,
        title = { Text(stringResource(R.string.auth_recover_found_title)) },
        text = { Text(stringResource(R.string.backup_both_changed)) },
        confirmButton = {
            TextButton(onClick = viewModel::useTheCloud) { Text(stringResource(R.string.backup_use_backup)) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::keepThisPhone) { Text(stringResource(R.string.backup_keep_phone)) }
        },
    )
}

/**
 * A password box with a show/hide button.
 *
 * The button matters more here than on a desktop: these are long passwords typed with a thumb
 * on a small keyboard, and somebody who cannot see what they typed gives up and picks
 * something shorter.
 */
@Composable
fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    imeAction: ImeAction = ImeAction.Next,
    /** Inline validation under the field, for forms that check before sending. */
    isError: Boolean = false,
    supportingText: String? = null,
) {
    var visible by remember { mutableStateOf(false) }
    PhysioField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.action_hide else R.string.action_show))
            }
        },
        isError = isError,
        supportingText = supportingText?.let { text -> { Text(text) } },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun ProblemText(problem: CredentialProblem) {
    when (problem) {
        CredentialProblem.EMAIL_EMPTY -> ErrorText(R.string.err_email_empty)
        CredentialProblem.EMAIL_MALFORMED -> ErrorText(R.string.err_email_malformed)
        CredentialProblem.PASSWORD_TOO_SHORT -> ErrorText(R.string.err_password_short, Credentials.MIN_PASSWORD)
        CredentialProblem.PASSWORD_ALL_ONE_CHARACTER -> ErrorText(R.string.err_password_same_char)
        CredentialProblem.PASSWORD_IS_THE_EMAIL -> ErrorText(R.string.err_password_is_email)
        CredentialProblem.PASSWORDS_DO_NOT_MATCH -> ErrorText(R.string.err_passwords_differ)
        CredentialProblem.NAME_EMPTY -> ErrorText(R.string.err_name_empty)
    }
}

@Composable
private fun ErrorText(@StringRes res: Int, vararg args: Any) {
    Text(
        stringResource(res, *args),
        style = MaterialTheme.typography.bodyMedium,
        color = StatusColors.warning,
        textAlign = TextAlign.Center,
    )
}
