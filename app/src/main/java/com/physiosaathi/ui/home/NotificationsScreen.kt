package com.physiosaathi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.NextDose
import com.physiosaathi.domain.ReminderPlanner
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.components.rememberNotificationPermission
import com.physiosaathi.ui.physioViewModelFactory
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * One thing the app will tell the patient about, or has.
 *
 * Everything on this screen is drawn from what the app actually has scheduled or recorded.
 * There is no feed, no inbox and nothing arrives here from outside the phone -- it is a
 * window onto the reminders already set in Settings and the state of today's plan, so a
 * patient who missed a notification can find out what it would have said.
 */
data class Notice(
    val titleRes: Int,
    val detail: String,
    val iconRes: Int,
)

data class NotificationsUiState(
    val loading: Boolean = true,
    val notices: List<Notice> = emptyList(),
    val exerciseRemindersOn: Boolean = true,
    val reminderTimes: List<Int> = emptyList(),
    val exercisesLeft: Int = 0,
    val medicineRemindersOn: Boolean = true,
    /** The next dose still to take, or null when no medicine is active. */
    val nextDose: NextDose? = null,
    /** Today, so the screen can tell a dose due today from one due tomorrow. */
    val today: Long = 0,
)

class NotificationsViewModel(
    settings: SettingsRepository,
    history: HistoryRepository,
    plan: PlanRepository,
) : ViewModel() {
    private val today = todayEpochDay()

    val state: StateFlow<NotificationsUiState> = combine(
        settings.settings,
        history.observeDay(today),
        plan.medicines,
    ) { s, day, medicines ->
        NotificationsUiState(
            loading = false,
            exerciseRemindersOn = s.exerciseRemindersOn,
            reminderTimes = s.exerciseReminderTimes.sorted(),
            exercisesLeft = day.exercises.count { !it.finished },
            medicineRemindersOn = s.medicineRemindersOn,
            // Read from the same plan the scheduler reads; showing it sets nothing.
            nextDose = ReminderPlanner.nextDose(day.doses, medicines, today),
            today = today,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationsUiState())

    companion object {
        val Factory = physioViewModelFactory {
            NotificationsViewModel(it.settingsRepository, it.historyRepository, it.planRepository)
        }
    }
}

@Composable
fun NotificationsScreen(
    onBack: () -> Unit,
    onOpenPlan: () -> Unit,
    viewModel: NotificationsViewModel = viewModel(factory = NotificationsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val permission = rememberNotificationPermission()

    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_notifications), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The one thing here that can be wrong, so it goes first and can be fixed here.
            if (!permission.granted) {
                item {
                    WarningCard(
                        stringResource(R.string.home_reminders_off),
                        stringResource(R.string.action_allow_notifications),
                        permission.request,
                    )
                }
            }

            if (state.exercisesLeft > 0) {
                item {
                    NoticeCard(
                        title = stringResource(R.string.notif_exercises_left_title),
                        detail = stringResource(R.string.notif_exercises_left, state.exercisesLeft),
                        icon = R.drawable.ic_nav_exercises,
                        tone = PanelTone.LAVENDER,
                    )
                }
            }

            if (state.exerciseRemindersOn && state.reminderTimes.isNotEmpty()) {
                items(state.reminderTimes) { minute ->
                    NoticeCard(
                        title = stringResource(R.string.notif_reminder_title),
                        detail = stringResource(R.string.notif_reminder_at, minute / 60, minute % 60),
                        icon = R.drawable.ic_notifications,
                        tone = PanelTone.PEACH,
                    )
                }
            }

            // Medicines were the half of the reminders this screen never mentioned:
            // whether they are on, what is due next, and where to change them. The
            // times come from each medicine in the plan, the same ones the scheduler
            // already uses -- nothing new is scheduled from here.
            if (!state.loading) {
                item {
                    val next = state.nextDose
                    NoticeCard(
                        title = stringResource(R.string.settings_medicine_reminders),
                        detail = when {
                            !state.medicineRemindersOn ->
                                stringResource(R.string.notif_medicine_reminders_off)
                            next == null -> stringResource(R.string.med_empty)
                            else -> {
                                val names = next.medicines.joinToString(", ") { it.name }
                                val whenText = stringResource(
                                    R.string.notif_medicine_title,
                                    formatTimeOfDay(next.minuteOfDay),
                                )
                                if (next.day == state.today) {
                                    "$whenText · $names"
                                } else {
                                    // Tomorrow's first dose, dated so the time is not
                                    // mistaken for one still owed today.
                                    "$whenText · $names · " +
                                        formatDate(java.time.LocalDate.ofEpochDay(next.day))
                                }
                            }
                        },
                        icon = R.drawable.ic_medicine,
                        tone = PanelTone.BLUSH,
                        actionLabel = stringResource(R.string.action_see_plan),
                        onAction = onOpenPlan,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(
    title: String,
    detail: String,
    icon: Int,
    tone: PanelTone,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tone = tone)
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (actionLabel != null && onAction != null) {
                    FilledTonalButton(onClick = onAction, modifier = Modifier.padding(top = 8.dp)) { Text(actionLabel) }
                }
            }
        }
    }
}
