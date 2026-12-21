package com.physiosaathi.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.physiosaathi.ui.navigation.Routes

/**
 * The bottom bar, plus the sheet the plus button opens.
 *
 * Kept in one place so the four tabs cannot drift apart: a bar whose plus button did something
 * different depending on which tab you pressed it from would be the kind of bug nobody reports
 * and everybody feels.
 */
@Composable
fun PhysioTabBar(current: BottomTab?, onNavigate: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }

    PhysioBottomBar(
        current = current,
        onSelect = onNavigate,
        onPlus = { adding = true },
    )

    if (adding) {
        AddSheet(
            onDismiss = { adding = false },
            onAddExercise = { adding = false; onNavigate(Routes.PLAN) },
            // Straight to the editor: "add a medicine" landing on today's doses,
            // where nothing can be added, was a dead end.
            onAddMedicine = { adding = false; onNavigate(Routes.PLAN_ADD_MEDICINE) },
        )
    }
}
