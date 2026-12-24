package com.physiosaathi.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.domain.DayIcon
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.ProgressDay
import com.physiosaathi.domain.ProgressWeek
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate

/**
 * The month, as circles.
 *
 * One circle a day. A day with something recorded wears a picture of it; a day without shows
 * its number. Read down a column and you can see which day of the week keeps getting skipped,
 * which is a thing a patient can actually act on.
 *
 * The strip down the right is the week: a tick for a week kept up, and the streak at the foot
 * of it.
 */
@Composable
fun ProgressCalendar(
    weeks: List<ProgressWeek>,
    streakDays: Int,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WeekdayHeadings()
            weeks.forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.days.forEach { day ->
                        DayCircle(
                            day = day,
                            selected = day.date == selected,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(day.date) },
                        )
                    }
                }
            }
        }

        WeekStrip(weeks = weeks, streakDays = streakDays)
    }
}

/** M T W T F S S. Fixed, because the grid below it is fixed. */
@Composable
private fun WeekdayHeadings() {
    val headings = listOf(
        R.string.day_mon_short, R.string.day_tue_short, R.string.day_wed_short,
        R.string.day_thu_short, R.string.day_fri_short, R.string.day_sat_short,
        R.string.day_sun_short,
    )
    Row(Modifier.fillMaxWidth()) {
        headings.forEach {
            Box(Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * One day.
 *
 * A day outside the month is dimmed rather than left blank, so the grid keeps its shape and
 * the eye can still find the Monday column.
 */
@Composable
private fun DayCircle(day: ProgressDay, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val description = dayDescription(day)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            // A seventh of the width each, so a narrow phone shrinks every day a little rather
            // than squashing Sunday. All of the 44dp row is the button, not only the circle.
            .height(44.dp)
            .clip(CircleShape)
            .clickable(enabled = day.inMonth, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        // Coloured by how much of the plan was done, which is what the legend under the
        // calendar has always said it means: green finished, amber partly, pale pink missed.
        // Before this the circle was white with an activity picture in it and no colour at
        // all, so the legend described a grid that was never drawn.
        val fill = when {
            !day.inMonth -> Color.Transparent
            // A day still ahead has not been missed, and neither has today.
            day.date.isAfter(LocalDate.now()) -> Color.Transparent
            day.kind == DayKind.COMPLETE -> StatusColors.goodFill
            day.kind == DayKind.PARTIAL -> StatusColors.partialFill
            day.kind == DayKind.MISSED && !day.isToday -> StatusColors.missedFill
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
        val onFill = when (fill) {
            Color.Transparent, MaterialTheme.colorScheme.surfaceVariant ->
                if (day.inMonth) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            StatusColors.partialFill -> StatusColors.onPartialFill
            StatusColors.missedFill -> StatusColors.onMissedFill
            else -> Color.White
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .sizeIn(maxWidth = 40.dp, maxHeight = 40.dp)
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(fill)
                .then(
                    if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    else if (day.isToday) Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    else Modifier
                ),
        ) {
            // Always the date. The activity used to replace it with a little figure, and
            // at 20dp none of those pictures was recognisable -- a calendar whose squares do
            // not show dates is a worse calendar for whatever the pictures were worth.
            Text(
                day.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Normal,
                color = onFill,
            )
        }

        // No marker dot. There was one, saying "something was recorded that day", and it
        // earned nothing: it appeared on very nearly every coloured day, so it separated
        // almost no day from any other. The colour of the circle says how the day went
        // and the details card below says what was done; a third mark competing with those
        // two only made the grid harder to read.
    }
}

/** The weeks down the side: a tick for each week kept up, and the streak at the bottom. */
@Composable
private fun WeekStrip(weeks: List<ProgressWeek>, streakDays: Int) {
    Column(
        modifier = Modifier
            .width(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(PanelTone.PEACH.container)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The headings row has no week beside it, so the ticks line up with their rows.
        Box(Modifier.size(44.dp))

        weeks.forEach { week ->
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                if (week.kept) {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(StatusColors.streak),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = stringResource(R.string.progress_week_kept),
                            tint = StatusColors.onStreak,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, StatusColors.streak.copy(alpha = 0.5f), CircleShape)
                    )
                }
            }
        }

        if (streakDays > 0) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_streak_flame),
                    contentDescription = null,
                    tint = StatusColors.streak,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    if (streakDays > 99) stringResource(R.string.home_streak_many) else streakDays.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = StatusColors.onStreak,
                    modifier = Modifier.padding(top = 11.dp),
                )
            }
        }
    }
}

private fun iconFor(icon: DayIcon): Int = when (icon) {
    DayIcon.EXERCISE -> R.drawable.ic_activity_exercise
    DayIcon.WALK -> R.drawable.ic_activity_walk
    DayIcon.RUN -> R.drawable.ic_activity_run
    DayIcon.CYCLE -> R.drawable.ic_activity_cycle
    DayIcon.OTHER -> R.drawable.ic_activity_other
}

/** What a screen reader says for a day, since the picture alone says nothing aloud. */
@Composable
private fun dayDescription(day: ProgressDay): String {
    val what = when (day.icon) {
        DayIcon.EXERCISE -> stringResource(R.string.progress_did_exercise)
        DayIcon.WALK -> stringResource(R.string.progress_did_walk)
        DayIcon.RUN -> stringResource(R.string.progress_did_run)
        DayIcon.CYCLE -> stringResource(R.string.progress_did_cycle)
        DayIcon.OTHER -> stringResource(R.string.progress_did_other)
        null -> stringResource(R.string.progress_did_nothing)
    }
    // The colour of the circle, in words.
    val how = when {
        day.date.isAfter(LocalDate.now()) -> null
        day.kind == DayKind.COMPLETE -> stringResource(R.string.history_legend_complete)
        day.kind == DayKind.PARTIAL -> stringResource(R.string.history_legend_partial)
        day.kind == DayKind.MISSED && !day.isToday -> stringResource(R.string.history_legend_missed)
        else -> null
    }
    return listOfNotNull(stringResource(R.string.progress_day_description, day.dayOfMonth, what), how)
        .joinToString(", ")
}
