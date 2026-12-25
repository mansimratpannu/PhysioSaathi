package com.physiosaathi.ui.account

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.components.PhysioField

/*
 * The pieces the sign-in, log-in and sign-up views are all built from, so that the screen shown
 * after a sign-out and the one shown during setup cannot drift into looking like two apps.
 */

/**
 * The logo, with the name and tagline that are part of it, and an optional line under it.
 *
 * [R.drawable.logo] is the supplied picture, unchanged. It is a square with a lot of black above
 * and below the artwork, so it is shown through a wide window that hides only that black.
 */
@Composable
fun AuthHeader(subtitle: String?, logoHeight: Dp = 144.dp) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            painterResource(R.drawable.logo),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .height(logoHeight)
                .clip(MaterialTheme.shapes.medium),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The filled button. Never red: in this app a solid red block means stop. */
@Composable
fun AuthButton(
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
        }
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun GoogleButton(@StringRes label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick,
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Icon(
            painterResource(R.drawable.ic_google),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

/** "Forgot password? **Click here**": a question and what to press about it, as one target. */
@Composable
fun PromptLink(@StringRes prompt: Int, @StringRes action: Int, onClick: () -> Unit, enabled: Boolean = true) {
    val question = stringResource(prompt)
    val answer = stringResource(action)
    TextButton(onClick, enabled = enabled) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Normal)) { append("$question ") }
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(answer) }
            },
            textAlign = TextAlign.Center,
        )
    }
}

/** A [PhysioField] with an icon, for the forms on the login page. */
@Composable
fun PillField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    @DrawableRes icon: Int? = null,
) {
    PhysioField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        leadingIcon = icon?.let { { Icon(painterResource(it), contentDescription = null, Modifier.size(22.dp)) } },
        singleLine = true,
        keyboardOptions = keyboardOptions,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun PillEmailField(value: String, onChange: (String) -> Unit) = PillField(
    value,
    onChange,
    R.string.auth_email,
    KeyboardOptions(
        keyboardType = KeyboardType.Email,
        imeAction = ImeAction.Next,
        autoCorrectEnabled = false,
    ),
    R.drawable.ic_mail,
)

/** [PasswordField] in the pill shape, with the same show/hide button. */
@Composable
fun PillPasswordField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int = R.string.auth_password,
    /** What Done on the keyboard does. Without it the key moves on to the next box. */
    onDone: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    PhysioField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_key), contentDescription = null, Modifier.size(22.dp)) },
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.action_hide else R.string.action_show))
            }
        },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun GoogleProblemText(problem: GoogleProblem) {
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
        textAlign = TextAlign.Center,
    )
}
