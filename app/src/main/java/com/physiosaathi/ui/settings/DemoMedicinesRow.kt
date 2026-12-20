package com.physiosaathi.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.DemoMedicinesRepository
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Loads and removes the sample medicines (domain/DemoMedicines.kt). */
class DemoMedicinesViewModel(private val demo: DemoMedicinesRepository) : ViewModel() {

    /** True while sample medicines are loaded; null until known. */
    val loaded: StateFlow<Boolean?> = demo.loaded
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun load() = viewModelScope.launch { demo.load() }

    fun clear() = viewModelScope.launch { demo.clear() }

    companion object {
        val Factory = physioViewModelFactory { DemoMedicinesViewModel(it.demoMedicinesRepository) }
    }
}

/**
 * "Sample medicines": one row in Settings that adds three example medicines with two weeks of
 * taken and missed doses, for showing the app, or removes them again. Always behind a dialog
 * that says what it does, so a patient cannot fill their own tracker with somebody else's
 * tablets by accident.
 */
@Composable
fun DemoMedicinesRow(viewModel: DemoMedicinesViewModel = viewModel(factory = DemoMedicinesViewModel.Factory)) {
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val isLoaded = loaded ?: return
    var showDialog by rememberSaveable { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(painterResource(R.drawable.ic_medicine), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (isLoaded) R.string.demo_meds_remove else R.string.demo_meds_load),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(if (isLoaded) R.string.demo_meds_loaded_note else R.string.demo_meds_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(if (isLoaded) R.string.demo_meds_remove_title else R.string.demo_meds_load_title)) },
            text = { Text(stringResource(if (isLoaded) R.string.demo_meds_remove_text else R.string.demo_meds_load_text)) },
            confirmButton = {
                Button(onClick = {
                    showDialog = false
                    if (isLoaded) viewModel.clear() else viewModel.load()
                }) { Text(stringResource(if (isLoaded) R.string.action_remove else R.string.demo_meds_load_action)) }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
