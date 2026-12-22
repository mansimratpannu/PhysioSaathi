package com.physiosaathi.ui.account

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        // The same mark and wordmark the app opens with, so signing in looks like part of
        // this app rather than a form bolted to the front of it. Not when embedded: in
        // onboarding this sits inside a page that has its own heading.
        if (!embedded) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    tint = StatusColors.brand,
                    modifier = Modifier.size(72.dp),
                )
                Text(
                    stringResource(R.string.app_name).uppercase(),
                    color = StatusColors.brand,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Text(
            stringResource(
                if (state.mode == LoginMode.SIGN_IN) R.string.auth_sign_in_title
                else R.string.auth_forgot_title,
            ),
            style = MaterialTheme.typography.headlineSmall,
            color = StatusColors.brand,
            textAlign = if (embedded) TextAlign.Start else TextAlign.Center,
            modifier = if (embedded) Modifier else Modifier.fillMaxWidth(),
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
        if (state.noAccount) ErrorText(R.string.err_no_account)
        state.problems.forEach { ProblemText(it) }

        // A family member has their own account and no business signing in as the patient.
        // The door stays, but not as two more full-width buttons competing with the
        // patient's own way in: choosing a role is a different act from signing in, and
        // almost nobody opening this screen is a doctor. One quiet line, and the choice
        // behind it. Only on the standalone screen: embedded in onboarding, that page
        // offers it instead.
        if (onFamilyMember != null && !embedded) {
            var pickRole by remember { mutableStateOf(false) }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = { pickRole = true }) {
                    Text(stringResource(R.string.auth_other_roles))
                }
            }
            if (pickRole) {
                AlertDialog(
                    onDismissRequest = { pickRole = false },
                    title = { Text(stringResource(R.string.auth_other_roles_title)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(
                                onClick = { pickRole = false; onFamilyMember() },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) { Text(stringResource(R.string.caregiver_entry)) }
                            if (onDoctor != null) {
                                OutlinedButton(
                                    onClick = { pickRole = false; onDoctor() },
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                ) { Text(stringResource(R.string.doctor_entry)) }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { pickRole = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SignInFields(state: LoginUiState, viewModel: LoginViewModel, embedded: Boolean) {
    // A Google account has no password here and no security question: signUp stores a
    // random UUID in the password column precisely so it cannot be typed. Showing the
    // password boxes to its owner offers a check that can only fail, and a "Forgot?"
    // link that can only answer "no question was set up" -- which is exactly what it
    // did. Settings and the family screens already hide password UI for this account;
    // the way in is the one it was made with.
    if (state.googleAccount) {
        Text(
            // Without a client id in this build there is no Google button either, and this
            // account then has no way in at all. Say so, rather than show an explanation
            // for a button that is not on the screen.
            stringResource(
                if (viewModel.googleOffered) R.string.auth_google_only
                else R.string.auth_google_unavailable,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = if (viewModel.googleOffered) MaterialTheme.colorScheme.onSurfaceVariant
            else StatusColors.warning,
        )
    } else {
        // The two boxes belong together as one thing to fill in. Loose on the page they
        // read as two unrelated rows among the buttons, which is most of why this screen
        // felt like a pile of controls. Embedded in onboarding there is already a card
        // around the page, and a card inside a card just adds edges.
        val fields: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                // Beside the password it belongs to, not stranded on its own line.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    TextButton(onClick = viewModel::forgotten) {
                        Text(stringResource(R.string.auth_forgot))
                    }
                }
            }
        }
        if (embedded) {
            fields()
        } else {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                ),
            ) {
                Column(Modifier.padding(16.dp)) { fields() }
            }
        }
        Button(
            onClick = viewModel::signIn,
            enabled = !state.busy && state.lockedOutSeconds == 0L,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(stringResource(if (embedded) R.string.auth_continue else R.string.auth_sign_in), style = MaterialTheme.typography.titleMedium)
        }
    }

    // Google, under the password, not above it. The email and password are this app's own way
    // in and work on a phone with no Play services at all; Google is the convenience.
    if (viewModel.googleOffered) {
        val context = LocalContext.current
        // A labelled rule rather than a bare line: a plain divider between two buttons
        // reads as a seam, and says nothing about why there are two.
        if (!state.googleAccount) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HorizontalDivider(Modifier.weight(1f))
                Text(
                    stringResource(R.string.auth_or),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(Modifier.weight(1f))
            }
        }
        OutlinedButton(
            onClick = { viewModel.signInWithGoogle(context) },
            enabled = !state.busy,
            shape = CircleShape,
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
        CredentialProblem.SECURITY_ANSWER_EMPTY -> ErrorText(R.string.err_security_answer_empty)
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
