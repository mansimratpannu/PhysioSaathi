package com.physiosaathi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.domain.PatientProfile

/**
 * Age, height and weight.
 *
 * These three live in one place because two different parts of the app need them and a patient
 * should only ever type them once: the advisor uses them to order the exercises, and the walk
 * screen uses the height for the step length and the weight for the calorie estimate.
 *
 * They used to be asked only inside the advisor, which sits behind a button at the foot of My
 * plan. A patient who never opened that screen was never asked, and the walk screen then
 * quietly fell back to an average step and refused to estimate calories at all.
 */
@Composable
fun BodyMeasurementFields(
    profile: PatientProfile,
    onChange: (PatientProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Stacked, not side by side: a third of a small screen cannot hold these labels in Punjabi.
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NumberField(
            label = stringResource(R.string.label_age),
            value = profile.ageYears?.toString() ?: "",
            range = PatientProfile.MIN_AGE.toFloat()..PatientProfile.MAX_AGE.toFloat(),
            onValid = { onChange(profile.copy(ageYears = it?.toInt())) },
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            label = stringResource(R.string.label_height),
            value = profile.heightCm?.toString() ?: "",
            range = PatientProfile.MIN_HEIGHT_CM.toFloat()..PatientProfile.MAX_HEIGHT_CM.toFloat(),
            onValid = { onChange(profile.copy(heightCm = it?.toInt())) },
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            label = stringResource(R.string.label_weight),
            value = profile.weightKg?.let(::trimZero) ?: "",
            range = PatientProfile.MIN_WEIGHT_KG..PatientProfile.MAX_WEIGHT_KG,
            decimal = true,
            onValid = { onChange(profile.copy(weightKg = it)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * A number the patient types, kept only while it makes sense.
 *
 * A half-typed or impossible number is shown with an error and NOT saved, so backspacing
 * through "170" never records a height of 17 cm on the way past.
 */
@Composable
fun NumberField(
    label: String,
    value: String,
    range: ClosedFloatingPointRange<Float>,
    onValid: (Float?) -> Unit,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(value) }
    val parsed = text.trim().replace(',', '.').toFloatOrNull()
    val bad = text.isNotBlank() && (parsed == null || parsed !in range)
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val now = typed.trim().replace(',', '.').toFloatOrNull()
            when {
                typed.isBlank() -> onValid(null)
                now != null && now in range -> onValid(now)
                else -> Unit   // half-typed or out of range: keep the last saved answer
            }
        },
        label = { Text(label) },
        isError = bad,
        supportingText = if (bad) {
            { Text(stringResource(R.string.advisor_bad_number)) }
        } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Next,
        ),
        modifier = modifier,
    )
}

/** 70.0 reads as "70"; 70.5 keeps its half. */
fun trimZero(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()
