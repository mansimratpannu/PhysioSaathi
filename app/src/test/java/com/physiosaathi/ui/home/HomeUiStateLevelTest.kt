package com.physiosaathi.ui.home

import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.domain.Level
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeUiStateLevelTest {

    @Test
    fun `before anything is loaded the bar shows level 1`() {
        assertEquals(Level.STARTING, HomeUiState().level)
    }

    @Test
    fun `the level follows the awards earned`() {
        assertEquals(Level.FINDING_FEET, HomeUiState(awardsEarned = 1).level)
        assertEquals(Level.STEADY, HomeUiState(awardsEarned = 3).level)
        assertEquals(Level.DEDICATED, HomeUiState(awardsEarned = 9).level)
        assertEquals(Level.LEGEND, HomeUiState(awardsEarned = 22).level)
    }

    @Test
    fun `the next exercise is one that can be started, not one a doctor wrote in by name`() {
        fun left(id: String) = ExerciseProgress(
            PlanExerciseEntity(exerciseId = id, side = Side.EITHER, sets = 2, repsPerSet = 10, timesPerDay = 1, startDay = 0),
            done = 0,
        )
        val state = HomeUiState(exercises = listOf(left("custom:Wall sit"), left("mini_squat")))
        assertEquals("mini_squat", state.nextExercise?.item?.exerciseId)
    }
}
