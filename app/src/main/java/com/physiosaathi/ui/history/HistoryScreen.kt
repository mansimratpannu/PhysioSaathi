package com.physiosaathi.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.data.DayDetails
import com.physiosaathi.domain.Award
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.Level
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.PhysioTabBar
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

internal val PartialColor = Color(0xFFF9A825)
internal val MissedColor = Color(0xFFE57373)

/** Calendar of completed days, the streak, and details of the selected day. */
/**
 * The Progress tab.
 *
 * This was a page you reached from home, then briefly part of home itself. It is a tab because
 * a calendar and three charts are a thing you go and look at, not something to scroll past on
 * the way to today's exercises.
 */
@Composable
fun ProgressScreen(onTab: (String) -> Unit) {
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_progress)) },
        bottomBar = { PhysioTabBar(BottomTab.PROGRESS, onNavigate = onTab) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProgressContent()
        }
    }
}

@Composable
fun ProgressContent(
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val selected by viewModel.selectedDay.collectAsStateWithLifecycle()
    val details by viewModel.selectedDetails.collectAsStateWithLifecycle()
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val trends by viewModel.trends.collectAsStateWithLifecycle()
    val showJointRange by viewModel.showJointRange.collectAsStateWithLifecycle()
    val weeks by viewModel.weeks.collectAsStateWithLifecycle()
    val activityCount by viewModel.activityCount.collectAsStateWithLifecycle()

    // The first day of the week depends on the chosen language, which only the screen knows.
    val weekStart = WeekFields.of(LocalConfiguration.current.locales[0]).firstDayOfWeek
    LaunchedEffect(weekStart) { viewModel.setWeekStartsOn(weekStart) }

    // No Scaffold and no scrolling of its own: this is drawn inside whatever is already
    // scrolling, which is Home. Nesting a second scroller inside one would make the calendar
    // impossible to drag past.
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The month, its two figures, the grid and the key to it: one box, because they are
        // one thing. Loose on the background they read as four separate items that happen to
        // be stacked, next to a details card and charts that ARE in boxes.
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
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
            }
        }

        details?.let { DayDetailsCard(LocalDate.ofEpochDay(selected), it) }
        ProgressSection(trends, showJointRange = showJointRange)
        // The awards used to end this screen. They live on the profile now: this page is
        // about the last few weeks, and what somebody has earned altogether belongs with who
        // they are rather than with the current month's calendar.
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

/**
 * What the patient has earned, and what they are partway through.
 *
 * Earned ones first and in full colour, the rest below and quieter with their progress shown.
 * The unearned ones are deliberately not hidden: "4 of 7 days" is a reason to come back
 * tomorrow, where a locked padlock is only a reminder of what somebody has not managed.
 */
/**
 * Awards on a page of their own, opened from the profile.
 *
 * They were inline on the profile and pushed everything else up the screen: on a day when
 * nothing has been earned, nine cards of things not yet done is a long list of what somebody
 * has not managed. Behind a button they are there when they are wanted.
 */
@Composable
fun AwardsScreen(
    onBack: () -> Unit,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory),
) {
    val awards by viewModel.awards.collectAsStateWithLifecycle()
    Scaffold(topBar = { PhysioTopBar(stringResource(R.string.awards_title), onBack = onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.padding(top = 4.dp))
            AwardsSection(awards)
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

/**
 * The button on the profile: how many have been earned, and a way in.
 *
 * It says the count rather than just "Awards" because that is the part worth knowing at a
 * glance, and because a bare chevron gives no reason to tap it.
 */
@Composable
fun AwardsButton(state: AwardsState, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_award),
                contentDescription = null,
                tint = StatusColors.brand,
                modifier = Modifier.size(28.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.awards_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.awards_progress, state.earned.size, Award.entries.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("\u203A", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AwardsSection(state: AwardsState) {
    Text(stringResource(R.string.awards_title), style = MaterialTheme.typography.titleLarge)

    if (state.earned.isEmpty()) {
        Text(stringResource(R.string.awards_none_yet), style = MaterialTheme.typography.bodyMedium)
    }

    state.earned.forEach { award ->
        AwardCard(award = award, earned = true, progress = null)
    }

    val rest = Award.entries.filterNot { it in state.earned }
    if (rest.isNotEmpty()) {
        Text(
            stringResource(R.string.awards_working_towards),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        rest.forEach { award ->
            AwardCard(award = award, earned = false, progress = award.progress(state.stats))
        }
    }
}

@Composable
private fun AwardCard(award: Award, earned: Boolean, progress: Pair<Int, Int>?) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_award),
                contentDescription = null,
                tint = if (earned) StatusColors.streak else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(awardTitle(award)), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(awardDetail(award)), style = MaterialTheme.typography.bodySmall)
                // Only on the ones not yet won. On an earned award the count would keep
                // climbing, which turns a finished thing back into a target.
                if (!earned && progress != null) {
                    val (done, needed) = progress
                    Text(
                        stringResource(R.string.awards_progress, done.coerceAtMost(needed), needed),
                        style = MaterialTheme.typography.labelLarge,
                        color = StatusColors.info,
                    )
                }
            }
            if (earned) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = stringResource(R.string.awards_earned),
                    tint = StatusColors.good,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/** The name on the award. Kept beside [awardDetail] so the two cannot drift apart. */
fun awardTitle(award: Award): Int = when (award) {
    Award.FIRST_EXERCISE -> R.string.award_first_exercise
    Award.FIRST_FULL_DAY -> R.string.award_first_full_day
    Award.WEEK_OF_EXERCISE -> R.string.award_week
    Award.MONTH_OF_EXERCISE -> R.string.award_month
    Award.FIFTY_SESSIONS -> R.string.award_fifty
    Award.FIRST_ACTIVITY -> R.string.award_first_activity
    Award.FIRST_STEP_GOAL -> R.string.award_first_steps
    Award.SEVEN_STEP_GOALS -> R.string.award_seven_steps
    Award.THIRTY_STEP_GOALS -> R.string.award_thirty_steps
}

/** What it was for, in a line, so nobody has to guess what they did to earn it. */
private fun awardDetail(award: Award): Int = when (award) {
    Award.FIRST_EXERCISE -> R.string.award_first_exercise_detail
    Award.FIRST_FULL_DAY -> R.string.award_first_full_day_detail
    Award.WEEK_OF_EXERCISE -> R.string.award_week_detail
    Award.MONTH_OF_EXERCISE -> R.string.award_month_detail
    Award.FIFTY_SESSIONS -> R.string.award_fifty_detail
    Award.FIRST_ACTIVITY -> R.string.award_first_activity_detail
    Award.FIRST_STEP_GOAL -> R.string.award_first_steps_detail
    Award.SEVEN_STEP_GOALS -> R.string.award_seven_steps_detail
    Award.THIRTY_STEP_GOALS -> R.string.award_thirty_steps_detail
}

/**
 * The level, with how far along it somebody is.
 *
 * The bar measures progress THROUGH the current level rather than towards the whole set, so
 * it fills and resets instead of creeping once and never moving again. At the top level there
 * is nothing left to fill towards, and it is shown full rather than empty.
 */
@Composable
fun LevelCard(earnedCount: Int, modifier: Modifier = Modifier) {
    val level = Level.forAwards(earnedCount)
    val next = Level.after(earnedCount)
    val toNext = Level.awardsToNext(earnedCount)

    val fraction = if (next == null) {
        1f
    } else {
        val span = (next.awardsNeeded - level.awardsNeeded).coerceAtLeast(1)
        ((earnedCount - level.awardsNeeded).toFloat() / span).coerceIn(0f, 1f)
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.level_heading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.level_short, level.number),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(levelName(level)),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)),
            )
            Text(
                if (toNext == null || next == null) {
                    stringResource(R.string.level_top)
                } else {
                    pluralStringResource(R.plurals.level_to_next, toNext, toNext, next.number)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Every award as a badge, earned ones filled in.
 *
 * Showing the unearned ones too, greyed, is the point: a row of only what has been collected
 * says nothing about what is left to go for. Tapping anywhere opens the full list, where each
 * one says what it takes.
 */
@Composable
fun AwardBadgeRow(state: AwardsState, onOpenAwards: () -> Unit, modifier: Modifier = Modifier) {
    val earned = state.earned.toSet()
    Card(modifier.fillMaxWidth().clickable(onClick = onOpenAwards)) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.awards_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.awards_progress, earned.size, Award.entries.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Award.entries.forEach { award ->
                    AwardBadge(award, award in earned)
                }
            }
        }
    }
}

@Composable
private fun AwardBadge(award: Award, earned: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(74.dp),
    ) {
        Box(
            Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(
                    if (earned) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_award),
                contentDescription = null,
                tint = if (earned) MaterialTheme.colorScheme.onPrimary
                       else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            stringResource(awardTitle(award)),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            color = if (earned) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The name of a level, as a string resource. Shared with the level badge in the Home bar. */
internal fun levelName(level: Level): Int = when (level) {
    Level.STARTING -> R.string.level_starting
    Level.FINDING_FEET -> R.string.level_finding_feet
    Level.STEADY -> R.string.level_steady
    Level.STRONG -> R.string.level_strong
    Level.DEDICATED -> R.string.level_dedicated
    Level.UNSTOPPABLE -> R.string.level_unstoppable
}
