package com.physiosaathi.ui.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.engine.CameraView
import com.physiosaathi.engine.ExerciseDefinition
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.components.PhysioTopBar

/**
 * Temporary list of all built-in exercises (milestone M3).
 * From M4 on, "Start exercise" shows today's planned exercises instead.
 */
@Composable
fun ExercisePickerScreen(onBack: () -> Unit, onStart: (ExerciseDefinition, Side) -> Unit) {
    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.session_choose_exercise), onBack = onBack) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(Exercises.ALL, key = { it.id }) { exercise -> ExerciseCard(exercise, onStart) }
        }
    }
}

@Composable
private fun ExerciseCard(exercise: ExerciseDefinition, onStart: (ExerciseDefinition, Side) -> Unit) {
    var side by rememberSaveable { mutableStateOf(if (exercise.oneSided) Side.LEFT else Side.EITHER) }
    Card(Modifier.fillMaxWidth().clickable { onStart(exercise, side) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(exercise.nameRes), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (exercise.cameraView == CameraView.SIDE) R.string.camera_hint_side else R.string.camera_hint_front))
            if (exercise.oneSided) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Side.LEFT, Side.RIGHT).forEach { s ->
                        FilterChip(selected = side == s, onClick = { side = s }, label = { Text(stringResource(sideLabel(s))) })
                    }
                }
            }
        }
    }
}
