package com.physiosaathi.ui.account

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.account.CredentialProblem
import com.physiosaathi.account.Credentials
import com.physiosaathi.account.SecurityQuestions
import com.physiosaathi.ui.theme.StatusColors

/**
 * Signing in on a phone that already holds an account.
 *
 * Reached when the app has been set up but nobody is signed in -- after a sign-out, or on the
 * first open of the day if the account was created on this phone.
 */
@Composable
fun LoginScreen(
    onSignedIn: () -> Unit,
    onDataCleared: () -> Unit = {},
    /** "I'm a family member": follow a patient's progress instead of signing in as them. */
    onFamilyMember: (() -> Unit)? = null,
    /** "I'm a doctor": follow a patient and propose plan changes. */
    onDoctor: (() -> Unit)? = null,
    viewModel: LoginViewModel = viewModel(factory = LoginViewModel.Factory),
    embedded: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.signedIn) { if (state.signedIn) onSignedIn() }
    LaunchedEffect(state.dataCleared) { if (state.dataCleared) onDataCleared() }

    Column(
        if (embedded) Modifier.fillMaxWidth() else
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(
                if (state.mode == LoginMode.SIGN_IN) R.string.auth_sign_in_title
                else R.string.auth_forgot_title,
            ),
            style = MaterialTheme.typography.headlineSmall,
            color = StatusColors.brand,
        )

        when (state.mode) {
            LoginMode.SIGN_IN -> SignInFields(state, viewModel, embedded)
            LoginMode.FORGOTTEN -> ForgottenFields(state, viewModel)
        }

        state.wrongField?.let { field ->
            ErrorText(
                when (field) {
                    WrongField.EMAIL -> R.string.err_wrong_email
                    WrongField.PASSWORD -> R.string.err_wrong_password
                    WrongField.ANSWER -> R.string.err_wrong_answer
                },
            )
        }
        if (state.lockedOutSeconds > 0) {
            ErrorText(R.string.err_locked_out, state.lockedOutSeconds.toInt())
        }
        state.problems.forEach { ProblemText(it) }

        // A family member has their own account and no business signing in as the
        // patient. The door is here, under the patient's own way in, and only on the
        // standalone screen: embedded in onboarding, that page offers it instead.
        if (onFamilyMember != null && !embedded) {
            HorizontalDivider()
            OutlinedButton(
                onClick = onFamilyMember,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(stringResource(R.string.caregiver_entry), style = MaterialTheme.typography.titleMedium)
            }
            if (onDoctor != null) {
                OutlinedButton(
                    onClick = onDoctor,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Text(stringResource(R.string.doctor_entry), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun SignInFields(state: LoginUiState, viewModel: LoginViewModel, embedded: Boolean) {
    OutlinedTextField(
        value = state.email,
        onValueChange = viewModel::setEmail,
        label = { Text(stringResource(R.string.auth_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(state.password, viewModel::setPassword, R.string.auth_password)
    TextButton(onClick = viewModel::forgotten) {
        Text(stringResource(R.string.auth_forgot))
    }
    Button(
        onClick = viewModel::signIn,
        enabled = !state.busy && state.lockedOutSeconds == 0L,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(stringResource(if (embedded) R.string.auth_continue else R.string.auth_sign_in), style = MaterialTheme.typography.titleMedium)
    }

    // Google, under the password, not above it. The email and password are this app's own way
    // in and work on a phone with no Play services at all; Google is the convenience.
    if (viewModel.googleOffered) {
        val context = LocalContext.current
        HorizontalDivider()
        OutlinedButton(
            onClick = { viewModel.signInWithGoogle(context) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(stringResource(R.string.auth_google), style = MaterialTheme.typography.titleMedium)
        }
        state.googleProblem?.let { problem ->
            Text(
                stringResource(
                    when (problem) {
                        GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                        GoogleProblem.FAILED -> R.string.auth_google_failed
                        GoogleProblem.DIFFERENT_ACCOUNT -> R.string.auth_google_different_account
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ForgottenFields(state: LoginUiState, viewModel: LoginViewModel) {
    if (state.securityQuestionId.isNullOrBlank()) {
        // No recovery question was set up. This used to be a dead end; give the ways
        // forward that actually exist, in the order to try them.
        Text(stringResource(R.string.auth_cannot_recover))
        Text(stringResource(R.string.auth_no_recovery_next), style = MaterialTheme.typography.titleMedium)
        if (viewModel.googleOffered) {
            val context = LocalContext.current
            OutlinedButton(
                onClick = { viewModel.signInWithGoogle(context) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.auth_google), style = MaterialTheme.typography.titleMedium) }
            state.googleProblem?.let { problem ->
                Text(
                    stringResource(
                        when (problem) {
                            GoogleProblem.NO_ACCOUNT -> R.string.auth_google_no_account
                            GoogleProblem.FAILED -> R.string.auth_google_failed
                            GoogleProblem.DIFFERENT_ACCOUNT -> R.string.auth_google_different_account
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Text(stringResource(R.string.auth_no_recovery_backup), style = MaterialTheme.typography.bodyMedium)
        var confirmFresh by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { confirmFresh = true },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(stringResource(R.string.auth_start_fresh)) }
        if (confirmFresh) {
            AlertDialog(
                onDismissRequest = { confirmFresh = false },
                title = { Text(stringResource(R.string.auth_start_fresh_title)) },
                text = { Text(stringResource(R.string.auth_start_fresh_text)) },
                confirmButton = {
                    Button(onClick = { confirmFresh = false; viewModel.startFresh() }) {
                        Text(stringResource(R.string.auth_start_fresh))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmFresh = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
        TextButton(onClick = viewModel::backToSignIn) {
            Text(stringResource(R.string.auth_sign_in))
        }
        return
    }
    // The stored id is turned back into a sentence here, so somebody who has since switched
    // the app to another language is asked their question in the one they are reading.
    val questionRes = state.securityQuestionId?.let { SecurityQuestions.textRes(it) }
    Text(
        questionRes?.let { stringResource(it) } ?: state.securityQuestionId.orEmpty(),
        style = MaterialTheme.typography.titleMedium,
    )
    OutlinedTextField(
        value = state.answer,
        onValueChange = viewModel::setAnswer,
        label = { Text(stringResource(R.string.auth_security_answer)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    PasswordField(state.newPassword, viewModel::setNewPassword, R.string.auth_password_new)
    PasswordField(state.repeatPassword, viewModel::setRepeatPassword, R.string.auth_password_repeat)
    Button(
        onClick = viewModel::reset,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(stringResource(R.string.auth_reset), style = MaterialTheme.typography.titleMedium)
    }
    TextButton(onClick = viewModel::backToSignIn) {
        Text(stringResource(R.string.auth_sign_in))
    }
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
    OutlinedTextField(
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
    )
}
