package com.physiosaathi.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.ui.caregiver.LoadingState
import com.physiosaathi.ui.caregiver.exerciseName
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ScreenColumn

/**
 * The exercises the patient has been given, and nothing else: opened from Workout by somebody who
 * wants to start one. The doctor's note and the medicines are on [PlanScreen].
 */
@Composable
fun MyExercisesScreen(
    onBack: () -> Unit,
    onOpenExercise: (PlanExerciseEntity) -> Unit,
    viewModel: PlanViewModel = viewModel(factory = PlanViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MyExercises(state, onBack, onOpenExercise)
}

@Composable
internal fun MyExercises(state: PlanUiState, onBack: () -> Unit, onOpenExercise: (PlanExerciseEntity) -> Unit) {
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.workout_exercises), onBack = onBack) },
    ) { padding ->
        ScreenColumn(padding) {
            if (state.loading) {
                LoadingState()
                return@ScreenColumn
            }
            state.exercises.forEach { item ->
                ExerciseCard(
                    item = item,
                    name = exerciseName(item.exerciseId),
                    done = state.doneToday[item.id],
                    onOpen = { onOpenExercise(item) },
                )
            }
            when {
                state.exercises.isNotEmpty() -> Unit
                state.fromDoctor == null -> NoDoctorPlan(state.shareId)
                // A plan of medicines, or only a note.
                else -> Panel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        IconBadge(R.drawable.ic_nav_exercises)
                        Text(stringResource(R.string.workout_no_plan), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
