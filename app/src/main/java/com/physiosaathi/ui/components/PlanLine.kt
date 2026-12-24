package com.physiosaathi.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.physiosaathi.R
import com.physiosaathi.engine.Exercises

/**
 * [line] ("Sets: 2 · Reps: 5"), with how long each hold lasts after it when the exercise is a
 * timed one. [chosenSeconds] is what the plan says, null for a plan that leaves it to the app.
 */
@Composable
fun withHoldTime(line: String, exerciseId: String, chosenSeconds: Int?): String {
    val seconds = Exercises.holdSeconds(exerciseId, chosenSeconds) ?: return line
    return line + " · " + stringResource(R.string.plan_item_hold, seconds)
}
