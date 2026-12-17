package com.physiosaathi.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.DayDetails
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields

private val PartialColor = Color(0xFFF9A825)
private val MissedColor = Color(0xFFE57373)

/** Calendar of completed days, the streak, and details of the selected day. */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val selected by viewModel.selectedDay.collectAsStateWithLifecycle()
    val details by viewModel.selectedDetails.collectAsStateWithLifecycle()
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val trends by viewModel.trends.collectAsStateWithLifecycle()
    val weeks by viewModel.weeks.collectAsStateWithLifecycle()
    val activityCount by viewModel.activityCount.collectAsStateWithLifecycle()

    // The first day of the week depends on the chosen language, which only the screen knows.
    val weekStart = WeekFields.of(LocalConfiguration.current.locales[0]).firstDayOfWeek
    LaunchedEffect(weekStart) { viewModel.setWeekStartsOn(weekStart) }

    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.nav_progress), onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MonthHeader(month, onPrevious = viewModel::previousMonth, onNext = viewModel::nextMonth, canGoNext = month < YearMonth.now())

            // The two figures, side by side above the grid.
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Headline(
                    label = stringResource(R.string.progress_your_streak),
                    value = pluralStringResource(R.plurals.progress_streak_days, streak, streak),
                )
                Headline(
                    label = stringResource(R.string.progress_activities),
                    value = activityCount.toString(),
                )
            }

            ProgressCalendar(
                weeks = weeks,
                streakDays = streak,
                selected = LocalDate.ofEpochDay(selected),
                onSelect = { viewModel.select(it.toEpochDay()) },
            )

            if (statuses.values.all { it.planned == 0 } && details?.sessions.isNullOrEmpty()) {
                Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.bodyLarge)
            }
            Legend()
            HorizontalDivider()
            details?.let { DayDetailsCard(LocalDate.ofEpochDay(selected), it) }
            HorizontalDivider(Modifier.padding(top = 8.dp))
            ProgressSection(trends)
        }
    }
}

@Composable
private fun MonthHeader(month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit, canGoNext: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val prevLabel = stringResource(R.string.cd_previous_month)
        val nextLabel = stringResource(R.string.cd_next_month)
        TextButton(onClick = onPrevious, modifier = Modifier.semantics { contentDescription = prevLabel }) { Text("◀") }
        Text(
            DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(month),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onNext, enabled = canGoNext, modifier = Modifier.semantics { contentDescription = nextLabel }) { Text("▶") }
    }
}

/** 7 columns (one per weekday). Each day is coloured by how much of the plan was done. */
/** One figure with its label above it, as on the mock-up. */
@Composable
private fun Headline(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CalendarGrid(month: YearMonth, statuses: Map<Long, DayStatus>, today: Long, selected: Long, onSelect: (Long) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val firstDayOfWeek = WeekFields.of(locale).firstDayOfWeek
    val weekdays = (0 until 7).map { firstDayOfWeek.plus(it.toLong()) }
    // How many empty cells before the 1st of the month.
    val leadingBlanks = (month.atDay(1).dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    val cells: List<LocalDate?> = List(leadingBlanks) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            weekdays.forEach { d ->
                Text(d.getDisplayName(TextStyle.SHORT, locale), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (date != null) DayCell(date, statuses[date.toEpochDay()], today, selected == date.toEpochDay(), onSelect)
                    }
                }
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, status: DayStatus?, today: Long, isSelected: Boolean, onSelect: (Long) -> Unit) {
    val day = date.toEpochDay()
    val isFuture = day > today
    val color = when {
        isFuture || status == null -> Color.Transparent
        status.kind == DayKind.COMPLETE -> StatusColors.goodFill
        status.kind == DayKind.PARTIAL -> PartialColor
        // Today is not "missed" yet.
        status.kind == DayKind.MISSED && day < today -> MissedColor
        else -> Color.Transparent
    }
    val textColor = if (color == Color.Transparent) MaterialTheme.colorScheme.onSurface else Color.White
    Box(
        Modifier
            .fillMaxSize()
            .background(color, CircleShape)
            .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
            .clickable(enabled = !isFuture) { onSelect(day) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            date.dayOfMonth.toString() + if (status?.kind == DayKind.COMPLETE && !isFuture) "✓" else "",
            color = if (isFuture) MaterialTheme.colorScheme.outline else textColor,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LegendItem(StatusColors.goodFill, stringResource(R.string.history_legend_complete))
        LegendItem(PartialColor, stringResource(R.string.history_legend_partial))
        LegendItem(MissedColor, stringResource(R.string.history_legend_missed))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(14.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Sessions and medicine doses of the selected day. */
@Composable
private fun DayDetailsCard(date: LocalDate, details: DayDetails) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.history_day_title, formatDate(date)), style = MaterialTheme.typography.titleMedium)
            if (details.sessions.isEmpty()) Text(stringResource(R.string.history_no_sessions))
            details.sessions.forEach { s ->
                val name = Exercises.byId(s.exerciseId)?.let { stringResource(it.nameRes) } ?: s.exerciseId
                val time = java.time.Instant.ofEpochMilli(s.startedAtMillis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                Column {
                    Text("${formatTimeOfDay(time.toMinuteOfDay())} · " + stringResource(R.string.history_session_line, name, s.reps, s.targetReps))
                    if (s.repsWithWarning > 0) Text(stringResource(R.string.history_warnings, s.repsWithWarning), style = MaterialTheme.typography.bodyMedium)
                    if (s.stoppedForPain) Text(stringResource(R.string.history_pain_stop), color = MaterialTheme.colorScheme.error)
                }
            }
            if (details.walks.isNotEmpty()) {
                Text(stringResource(R.string.history_walks), style = MaterialTheme.typography.titleSmall)
                val totals = details.walkTotals
                Text(
                    stringResource(
                        R.string.history_walk_line,
                        totals.steps,
                        if (totals.metres >= 1000) {
                            stringResource(R.string.walk_km_value, totals.kilometres)
                        } else {
                            stringResource(R.string.walk_m_value, totals.metres)
                        },
                    ),
                )
            }
            if (details.doses.isNotEmpty()) {
                Text(stringResource(R.string.home_today_medicines), style = MaterialTheme.typography.titleSmall)
                details.doses.forEach { d ->
                    Text((if (d.taken) "✓ " else "✗ ") + "${formatTimeOfDay(d.timeOfDay)} · ${d.medicine.name} (${d.medicine.dose})")
                }
            }
        }
    }
}

private fun LocalTime.toMinuteOfDay() = hour * 60 + minute
