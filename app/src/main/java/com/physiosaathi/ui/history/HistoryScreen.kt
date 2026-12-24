package com.physiosaathi.ui.history

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.annotation.DrawableRes
import com.physiosaathi.R
import com.physiosaathi.data.DayDetails
import com.physiosaathi.domain.Award
import com.physiosaathi.domain.AwardTier
import com.physiosaathi.domain.Level
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ProgressBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.TabBarSpace
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.components.formatTimeOfDay
import com.physiosaathi.ui.components.moveSpec
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields

/**
 * The Progress tab: calendar of completed days, the streak, and details of the selected day.
 *
 * This was a page you reached from home, then briefly part of home itself. It is a tab because
 * a calendar and three charts are a thing you go and look at, not something to scroll past on
 * the way to today's exercises.
 */
@Composable
fun ProgressScreen() {
    Scaffold(
        topBar = { PhysioTopBar(stringResource(R.string.nav_progress)) },
        bottomBar = { TabBarSpace() },
    ) { padding ->
        ScreenColumn(padding) { ProgressContent() }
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
    val dayAwards by viewModel.selectedAwards.collectAsStateWithLifecycle()
    val weighings by viewModel.weighings.collectAsStateWithLifecycle()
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
        Panel(padding = 0.dp, spacing = 0.dp) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MonthHeader(month, onPrevious = viewModel::previousMonth, onNext = viewModel::nextMonth, canGoNext = month < YearMonth.now())

                // The two figures, side by side above the grid.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Headline(
                        label = stringResource(R.string.progress_your_streak),
                        value = pluralStringResource(R.plurals.progress_streak_days, streak, streak),
                        modifier = Modifier.weight(1f),
                    )
                    Headline(
                        label = stringResource(R.string.progress_activities),
                        value = activityCount.toString(),
                        modifier = Modifier.weight(1f),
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

        details?.let {
            DayDetailsCard(
                date = LocalDate.ofEpochDay(selected),
                details = it,
                weight = weighings.firstOrNull { w -> w.day == selected }?.kilograms,
                awards = dayAwards,
            )
        }
        ProgressSection(trends, showJointRange = showJointRange)
        ActivitySection()
        WeightSection()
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
        MonthButton(prevLabel, onPrevious, turned = 180f)
        Text(
            DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(month),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        MonthButton(nextLabel, onNext, enabled = canGoNext)
    }
}

/** A round grey button with an arrow. Grey rather than white because it sits on a white card. */
@Composable
private fun MonthButton(label: String, onClick: () -> Unit, enabled: Boolean = true, turned: Float = 0f) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = label, modifier = Modifier.rotate(turned))
    }
}

/** One figure with its label above it, as on the mock-up. */
@Composable
private fun Headline(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun Legend() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendItem(StatusColors.goodFill, stringResource(R.string.history_legend_complete))
        LegendItem(StatusColors.partialFill, stringResource(R.string.history_legend_partial))
        LegendItem(StatusColors.missedFill, stringResource(R.string.history_legend_missed))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(14.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Everything recorded on the selected day: exercises, walks, medicines, weight and awards. */
@Composable
private fun DayDetailsCard(date: LocalDate, details: DayDetails, weight: Float?, awards: List<Award>) {
    Panel(Modifier.animateContentSize(moveSpec()), spacing = 14.dp) {
        Text(stringResource(R.string.history_day_title, formatDate(date)), style = MaterialTheme.typography.titleMedium)
        if (details.sessions.isEmpty()) {
            Text(
                stringResource(R.string.history_no_sessions),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        details.sessions.forEach { s ->
            val name = Exercises.byId(s.exerciseId)?.let { stringResource(it.nameRes) } ?: s.exerciseId
            val time = java.time.Instant.ofEpochMilli(s.startedAtMillis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
            DayRow(
                R.drawable.ic_nav_exercises,
                name,
                listOfNotNull(
                    formatTimeOfDay(time.toMinuteOfDay()) + " · " + stringResource(R.string.detail_checkin_reps, s.reps, s.targetReps),
                    s.painScore?.let { stringResource(R.string.day_detail_pain, it) },
                    if (s.repsWithWarning > 0) stringResource(R.string.history_warnings, s.repsWithWarning) else null,
                ),
                alert = if (s.stoppedForPain) stringResource(R.string.history_pain_stop) else null,
            )
        }
        if (details.walks.isNotEmpty()) {
            val totals = details.walkTotals
            val distance = if (totals.metres >= 1000) {
                stringResource(R.string.walk_km_value, totals.kilometres)
            } else {
                stringResource(R.string.walk_m_value, totals.metres)
            }
            DayRow(
                R.drawable.ic_activity_walk,
                stringResource(R.string.history_walks),
                listOf(stringResource(R.string.history_walk_line, totals.steps, distance)),
            )
        }
        // A dose of today's that has not been ticked may simply not be due yet.
        val past = date.isBefore(LocalDate.now())
        details.doses.forEach { d ->
            DayRow(
                R.drawable.ic_medicine,
                listOf(d.medicine.name, d.medicine.dose).filter { it.isNotBlank() }.joinToString(" · "),
                listOf(formatTimeOfDay(d.timeOfDay)),
                mark = if (d.taken) "✓" else if (past) "✗" else "○",
                done = d.taken,
            )
        }
        if (weight != null) DayRow(R.drawable.ic_profile, stringResource(R.string.day_detail_weight, "%.1f".format(weight)), emptyList())
        awards.forEach {
            DayRow(R.drawable.ic_award, stringResource(awardTitle(it)), listOf(stringResource(R.string.day_detail_awards)), tone = PanelTone.SAND)
        }
    }
}

/** One thing that happened: what it was, and under it when and how it went. */
@Composable
private fun DayRow(
    @DrawableRes icon: Int,
    title: String,
    lines: List<String>,
    alert: String? = null,
    mark: String? = null,
    done: Boolean = false,
    tone: PanelTone = PanelTone.SAGE,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, tone = tone, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            lines.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (alert != null) Text(alert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (mark != null) {
            Text(
                mark,
                style = MaterialTheme.typography.titleMedium,
                color = if (done) StatusColors.good else MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
        ScreenColumn(padding) { AwardsSection(awards) }
    }
}

@Composable
fun AwardsSection(state: AwardsState) {
    if (state.earned.isEmpty()) {
        Text(stringResource(R.string.awards_none_yet), style = MaterialTheme.typography.bodyMedium)
    }

    if (state.newlyEarned.isNotEmpty()) {
        Panel(tone = PanelTone.SAGE, padding = 0.dp) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.awards_new),
                    style = MaterialTheme.typography.titleMedium,
                    color = StatusColors.good,
                )
                state.newlyEarned.forEach { award ->
                    Text(stringResource(awardTitle(award)), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    state.earned.forEach { award ->
        AwardCard(award = award, earned = true, progress = null)
    }

    val rest = Award.entries.filterNot { it in state.earned }
    if (rest.isNotEmpty()) {
        SectionHeading(stringResource(R.string.awards_working_towards))
        rest.forEach { award ->
            AwardCard(award = award, earned = false, progress = award.progress(state.stats))
        }
    }
}

@Composable
private fun AwardCard(award: Award, earned: Boolean, progress: Pair<Int, Int>?) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBadge(
                R.drawable.ic_award,
                size = 48.dp,
                container = if (earned) PanelTone.SAND.container else MaterialTheme.colorScheme.surfaceVariant,
                tint = if (earned) StatusColors.caution else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(awardTitle(award)) + " · " + stringResource(
                        when (award.tier) {
                            AwardTier.BRONZE -> R.string.award_tier_bronze
                            AwardTier.SILVER -> R.string.award_tier_silver
                            AwardTier.GOLD -> R.string.award_tier_gold
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(awardDetail(award)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    Award.FORTNIGHT -> R.string.award_fortnight
    Award.SIXTY_DAYS -> R.string.award_sixty_days
    Award.NINETY_DAYS -> R.string.award_ninety_days
    Award.HUNDRED_SESSIONS -> R.string.award_hundred
    Award.TWO_FIFTY_SESSIONS -> R.string.award_two_fifty
    Award.THOUSAND_REPS -> R.string.award_thousand_reps
    Award.FIVE_THOUSAND_REPS -> R.string.award_five_thousand_reps
    Award.FOUR_PERFECT_WEEKS -> R.string.award_perfect_weeks
    Award.MEDICINE_WEEK -> R.string.award_medicine_week
    Award.MEDICINE_MONTH -> R.string.award_medicine_month
    Award.ROM_PERSONAL_BEST -> R.string.award_rom_best
    Award.ROM_MASTER -> R.string.award_rom_master
    Award.PAIN_EASING -> R.string.award_pain_easing
    Award.COMEBACK -> R.string.award_comeback
    Award.VARIETY_FIVE -> R.string.award_variety_five
    Award.VARIETY_TEN -> R.string.award_variety_ten
    Award.EARLY_BIRD -> R.string.award_early_bird
    Award.FIFTY_ACTIVE_DAYS -> R.string.award_fifty_active
}

/** What it was for, in a line, so nobody has to guess what they did to earn it. */
private fun awardDetail(award: Award): Int = when (award) {
    Award.FIRST_EXERCISE -> R.string.award_first_exercise_detail
    Award.FIRST_FULL_DAY -> R.string.award_first_full_day_detail
    Award.WEEK_OF_EXERCISE -> R.string.award_week_detail
    Award.MONTH_OF_EXERCISE -> R.string.award_month_detail
    Award.FIFTY_SESSIONS -> R.string.award_fifty_detail
    Award.FIRST_ACTIVITY -> R.string.award_first_activity_detail
    Award.FORTNIGHT -> R.string.award_fortnight_detail
    Award.SIXTY_DAYS -> R.string.award_sixty_days_detail
    Award.NINETY_DAYS -> R.string.award_ninety_days_detail
    Award.HUNDRED_SESSIONS -> R.string.award_hundred_detail
    Award.TWO_FIFTY_SESSIONS -> R.string.award_two_fifty_detail
    Award.THOUSAND_REPS -> R.string.award_thousand_reps_detail
    Award.FIVE_THOUSAND_REPS -> R.string.award_five_thousand_reps_detail
    Award.FOUR_PERFECT_WEEKS -> R.string.award_perfect_weeks_detail
    Award.MEDICINE_WEEK -> R.string.award_medicine_week_detail
    Award.MEDICINE_MONTH -> R.string.award_medicine_month_detail
    Award.ROM_PERSONAL_BEST -> R.string.award_rom_best_detail
    Award.ROM_MASTER -> R.string.award_rom_master_detail
    Award.PAIN_EASING -> R.string.award_pain_easing_detail
    Award.COMEBACK -> R.string.award_comeback_detail
    Award.VARIETY_FIVE -> R.string.award_variety_five_detail
    Award.VARIETY_TEN -> R.string.award_variety_ten_detail
    Award.EARLY_BIRD -> R.string.award_early_bird_detail
    Award.FIFTY_ACTIVE_DAYS -> R.string.award_fifty_active_detail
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

    Panel(modifier, tone = PanelTone.DEEP, padding = 0.dp) {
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
                )
                Text(
                    stringResource(levelName(level)),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            ProgressBar(fraction, track = PanelTone.WHITE.container)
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
    Panel(modifier, onClick = onOpenAwards, padding = 0.dp) {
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
                    if (earned) PanelTone.SAND.container
                    else MaterialTheme.colorScheme.surfaceVariant
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_award),
                contentDescription = null,
                tint = if (earned) StatusColors.caution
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
    Level.CHAMPION -> R.string.level_champion
    Level.LEGEND -> R.string.level_legend
}
