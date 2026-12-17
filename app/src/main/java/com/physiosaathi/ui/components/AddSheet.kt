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

/**
 * What the plus button opens: the short list of things a patient can add to their plan.
 *
 * A sheet rather than jumping straight to one screen, because "add" means three different
 * things here and guessing which one would be wrong two times in three.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(
    onDismiss: () -> Unit,
    onAddExercise: () -> Unit,
    onAddMedicine: () -> Unit,
    onAskAdvisor: () -> Unit,
) {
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

            OutlinedButton(
                onClick = onAskAdvisor,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.add_sheet_advisor)) }
        }
    }
}
