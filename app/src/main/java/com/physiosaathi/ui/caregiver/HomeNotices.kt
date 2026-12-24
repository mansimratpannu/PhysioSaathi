package com.physiosaathi.ui.caregiver

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.PlanNews
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.CaregiverResult
import com.physiosaathi.sync.DoctorPlanSync
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.fadeSpec
import com.physiosaathi.ui.components.moveSpec
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.ui.theme.PanelTone
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * What the doctor has to say to this patient, at the top of Home: a request to be linked, which
 * is theirs to answer, and what a new plan has changed, which has already happened.
 *
 * Looked up each time Home comes back into view, because there are no push messages: a doctor
 * across the desk has just pressed Send and is watching this screen.
 *
 * Only checked when somebody is already logged in on this phone: Home must never open with a
 * password prompt or a Google sheet. Requests also wait in Settings -> Family & doctor, where
 * signing in is expected.
 */
class HomeNoticesViewModel(
    private val caregiver: CaregiverRepository,
    private val doctorPlan: DoctorPlanSync,
) : ViewModel() {

    private val _requests = MutableStateFlow(0)
    /** How many doctors are waiting for an answer. */
    val requests: StateFlow<Int> = _requests.asStateFlow()

    /** What the doctor changed, until the patient says they have seen it. */
    val news: StateFlow<PlanNews?> = doctorPlan.news
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var checking: Job? = null

    fun check() {
        if (checking?.isActive == true) return
        checking = viewModelScope.launch {
            val connection = caregiver.patientConnection()
            if (!connection.connected || !connection.hasToken) return@launch
            // The plan first: a dose that moved matters more than who is asking to be let in.
            doctorPlan.check()
            // Fetched here so that everybody has it on the phone before the day they need it.
            caregiver.patientShareId()
            caregiver.listEmail()
            val waiting = caregiver.waitingRequests()
            if (waiting is CaregiverResult.Ok) _requests.value = waiting.value.size
        }
    }

    fun newsSeen() = viewModelScope.launch { doctorPlan.newsSeen() }

    companion object {
        val Factory = physioViewModelFactory { HomeNoticesViewModel(it.caregiverRepository, it.doctorPlanSync) }
    }
}

@Composable
fun HomeNotices(
    onOpenRequests: () -> Unit,
    onOpenPlan: () -> Unit,
    viewModel: HomeNoticesViewModel = viewModel(factory = HomeNoticesViewModel.Factory),
) {
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val news by viewModel.news.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.check()
        onPauseOrDispose { }
    }
    // Kept while the card folds away, so that it does not empty itself first.
    var last by remember { mutableStateOf<PlanNews?>(null) }
    news?.let { last = it }
    AnimatedVisibility(
        visible = news != null,
        enter = expandVertically(moveSpec()) + fadeIn(fadeSpec()),
        exit = shrinkVertically(moveSpec()) + fadeOut(fadeSpec()),
    ) {
        last?.let {
            PlanNewsCard(
                news = it,
                onOpenPlan = { viewModel.newsSeen(); onOpenPlan() },
                onSeen = { viewModel.newsSeen() },
            )
        }
    }
    if (requests > 0) RequestNotice(onOpenRequests)
}

/**
 * The plan has changed by itself, so this says exactly what is different, by name. It stays
 * until it is answered: a medicine that stopped is not something to miss by scrolling.
 */
@Composable
internal fun PlanNewsCard(news: PlanNews, onOpenPlan: () -> Unit, onSeen: () -> Unit) {
    val added = news.addedExercises.map { exerciseName(it) } + news.addedMedicines
    val changed = news.changedExercises.map { exerciseName(it) } + news.changedMedicines
    val stopped = news.stoppedExercises.map { exerciseName(it) } + news.stoppedMedicines
    Panel(tone = PanelTone.PEACH, spacing = 12.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_nav_plan, tone = PanelTone.WHITE)
            Text(
                stringResource(R.string.plan_news_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        listOf(
            R.string.plan_news_added to added,
            R.string.plan_news_changed to changed,
            R.string.plan_news_stopped to stopped,
        ).forEach { (line, names) ->
            if (names.isNotEmpty()) {
                Text(stringResource(line, names.joinToString(", ")), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (added.isEmpty() && changed.isEmpty() && stopped.isEmpty()) {
            Text(stringResource(R.string.plan_news_note), style = MaterialTheme.typography.bodyLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onOpenPlan, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text(stringResource(R.string.action_see_plan), style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = onSeen, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.action_ok))
            }
        }
    }
}

@Composable
private fun RequestNotice(onOpen: () -> Unit) {
    Panel(tone = PanelTone.PEACH, onClick = onOpen, padding = 0.dp) {
        Row(
            Modifier.padding(16.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(R.drawable.ic_set_family, tone = PanelTone.WHITE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.home_request_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(stringResource(R.string.home_request_banner), style = MaterialTheme.typography.bodyLarge)
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
