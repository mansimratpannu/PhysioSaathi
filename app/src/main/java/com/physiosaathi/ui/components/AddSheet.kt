package com.physiosaathi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.domain.Walking
import com.physiosaathi.ui.settings.SettingsViewModel

/**
 * What the plus button opens: the short list of things a patient can add to their plan.
 *
 * A sheet rather than jumping straight to one screen, because "add" means two different
 * things here and guessing which one would be wrong half the time.
 *
 * "Help me choose" is deliberately NOT here. It does not add anything -- it is how somebody
 * works out what to add -- and it lives on the Exercises tab, where a patient who does not
 * know what to do is already looking.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(
    onDismiss: () -> Unit,
    onAddExercise: () -> Unit,
    onAddMedicine: () -> Unit,
    settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.add_sheet_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.add_sheet_subtitle), style = MaterialTheme.typography.bodyMedium)

            OutlinedButton(
                onClick = onAddExercise,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.add_sheet_exercise)) }

            OutlinedButton(
                onClick = onAddMedicine,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.add_sheet_medicine)) }

            // Below the medicine option: the walk/run daily step goal, editable
            // right here. Saved to the same step-goal storage Home and My plan read.
            HorizontalDivider()
            Text(stringResource(R.string.add_sheet_steps_title), style = MaterialTheme.typography.titleMedium)
            val currentGoal = settings?.stepGoal ?: Walking.DEFAULT_STEP_GOAL
            var typed by rememberSaveable(currentGoal) { mutableStateOf(currentGoal.toString()) }
            val typedValue = typed.toIntOrNull()
            val valid = typedValue != null && typedValue in Walking.MIN_STEP_GOAL..Walking.MAX_STEP_GOAL
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val next = ((typedValue ?: currentGoal) - 100)
                            .coerceIn(Walking.MIN_STEP_GOAL, Walking.MAX_STEP_GOAL)
                        typed = next.toString()
                    },
                    modifier = Modifier.height(56.dp),
                ) { Text("−100") }
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text(stringResource(R.string.add_sheet_steps_label)) },
                    singleLine = true,
                    isError = typed.isNotBlank() && !valid,
                    supportingText = {
                        if (typed.isNotBlank() && !valid) {
                            Text(stringResource(R.string.add_sheet_steps_range, Walking.MIN_STEP_GOAL, Walking.MAX_STEP_GOAL))
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val next = ((typedValue ?: currentGoal) + 100)
                            .coerceIn(Walking.MIN_STEP_GOAL, Walking.MAX_STEP_GOAL)
                        typed = next.toString()
                    },
                    modifier = Modifier.height(56.dp),
                ) { Text("+100") }
            }
            Button(
                onClick = {
                    typedValue?.let { settingsViewModel.setStepGoal(it) }
                    onDismiss()
                },
                enabled = valid,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.add_sheet_steps_save)) }
        }
    }
}
