package com.physiosaathi.ui.caregiver

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * "Your doctor suggested a change" on Home, when there is one waiting.
 *
 * Only checked when a server token is already held (automatic backup's): Home must
 * never open with a password prompt or a Google sheet. Without a token the suggestion
 * still waits in Settings -> Family & doctor, where signing in is expected.
 */
class ProposalBannerViewModel(
    private val caregiver: CaregiverRepository,
) : ViewModel() {

    private val _waiting = MutableStateFlow(0)
    val waiting: StateFlow<Int> = _waiting.asStateFlow()

    init {
        viewModelScope.launch {
            val connection = caregiver.patientConnection()
            if (!connection.hasAddress || !connection.hasToken) return@launch
            val result = caregiver.pendingProposals()
            if (result is CaregiverResult.Ok) {
                _waiting.value = result.value.count { it.isPending }
            }
        }
    }

    companion object {
        val Factory = physioViewModelFactory { ProposalBannerViewModel(it.caregiverRepository) }
    }
}

@Composable
fun ProposalBanner(
    onOpen: () -> Unit,
    viewModel: ProposalBannerViewModel = viewModel(factory = ProposalBannerViewModel.Factory),
) {
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    if (waiting == 0) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Text(
            stringResource(R.string.home_proposal_banner),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp),
        )
    }
}
