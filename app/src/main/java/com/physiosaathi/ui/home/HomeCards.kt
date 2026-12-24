package com.physiosaathi.ui.home

import androidx.compose.ui.semantics.Role
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.caregiver.exerciseName
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.domain.Accuracy
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.session.DemoThumbnail
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.cos
import kotlin.math.sin

/**
 * The cards that make up Home, and the dial tiles that Progress and the doctor's view of a
 * patient share.
 *
 * Each one answers a question somebody actually opens the app with: what is next, how far
 * through today's plan am I, how have I been doing lately. Figures are large because
 * a lot of these patients are older, and the thing they came to read should not need squinting.
 */

/**
 * The steps card: how many the phone has counted today, and nothing to measure them against.
 *
 * There used to be a daily goal here with a ring filling up towards it. The user asked for it to
 * go: however many steps somebody takes is simply counted, and goes into the doctor's report.
 *
 * Half the width of the screen, beside its neighbours on Progress. See [DialTile].
 */
@Composable
fun StepsCard(stepsToday: Int, modifier: Modifier = Modifier) {
    DialTile(
        title = stringResource(R.string.home_steps_card),
        icon = R.drawable.ic_activity_walk,
        fraction = null,
        value = thousands(stepsToday),
        unit = stringResource(R.string.home_steps_unit),
        caption = null,
        tone = PanelTone.MINT,
        spoken = stringResource(R.string.home_steps_spoken, stepsToday),
        modifier = modifier,
    )
}

/**
 * The dial itself.
 *
 * Drawn rather than pulled from a library, like the rest of this app's charts: it is three
 * calls to the canvas and it inherits the app's own colours, where a dependency would bring
 * its own and have to be fought.
 *
 * It sweeps 270 degrees from the lower left round to the lower right. Nothing is ever drawn
 * past the full sweep: a second lap would read as being back near the start.
 */
@Composable
private fun StepDial(fraction: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val filled = MaterialTheme.colorScheme.primary
    val ticks = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)

    Canvas(modifier) {
        val stroke = 11.dp.toPx()
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val corner = Offset(stroke / 2f, stroke / 2f)

        drawArc(
            color = track, startAngle = START_ANGLE, sweepAngle = SWEEP, useCenter = false,
            topLeft = corner, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
        )
        // A round cap on a zero-length arc still paints a dot, which would show a step count
        // of nothing as a little mark of progress. Nobody has walked a dot.
        if (fraction > 0f) {
            drawArc(
                color = filled, startAngle = START_ANGLE, sweepAngle = SWEEP * fraction,
                useCenter = false, topLeft = corner, size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }

        val radius = size.minDimension / 2f - stroke - 7.dp.toPx()
        val dot = 1.3.dp.toPx()
        for (i in 0..TICKS) {
            val angle = Math.toRadians((START_ANGLE + SWEEP * i / TICKS).toDouble())
            drawCircle(
                color = ticks,
                radius = dot,
                center = Offset(
                    center.x + radius * cos(angle).toFloat(),
                    center.y + radius * sin(angle).toFloat(),
                ),
            )
        }
    }
}

/** Lower left, round the top, to lower right. */
private const val START_ANGLE = 135f
private const val SWEEP = 270f
private const val TICKS = 34

/** 1319 rather than 1319, for a figure somebody reads at arm's length. */
private fun thousands(n: Int): String = "%,d".format(n)

/**
 * The streak, with the last seven days under it.
 *
 * Deliberately NOT in the mockup's words. That design puts "Top 8% of Community" under the
 * streak; this app has no community, no other patients' figures and no way to find out, so
 * the line would be invented. The seven days are shown instead, which is something the app
 * actually knows and which says the same thing more usefully: where the gaps are.
 */
@Composable
fun StreakCard(days: Int, week: List<DayStatus>, modifier: Modifier = Modifier) {
    Panel(modifier, tone = PanelTone.PEACH, spacing = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(R.drawable.ic_streak_flame, tone = PanelTone.WHITE, tint = StatusColors.streak)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (days > 0) {
                        pluralStringResource(R.plurals.home_streak_days, days, days)
                    } else {
                        stringResource(R.string.home_streak_none)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.home_streak_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            week.forEach { status -> DayCapsule(status, Modifier.weight(1f)) }
        }
    }
}

/**
 * One day of the streak row: the weekday over the date, in ink with a tick when the plan was
 * finished. The tick is what says "done" to anybody who cannot tell the fills apart.
 */
@Composable
private fun DayCapsule(status: DayStatus, modifier: Modifier) {
    val date = LocalDate.ofEpochDay(status.day)
    val done = status.kind == DayKind.COMPLETE
    val part = status.kind == DayKind.PARTIAL
    val (fill, ink) = when {
        done -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        part -> StatusColors.partialFill to StatusColors.onPartialFill
        else -> PanelTone.WHITE.container to MaterialTheme.colorScheme.onSurface
    }
    // Read through LocalConfiguration rather than Locale.getDefault(): the in-app
    // language picker changes the locale while the app is running, and a day row that
    // kept yesterday's language until the next restart would be a small lie every time.
    val locale = LocalConfiguration.current.locales[0]
    val said = listOfNotNull(
        date.dayOfWeek.getDisplayName(TextStyle.FULL, locale) + " " + date.dayOfMonth,
        when {
            done -> stringResource(R.string.history_legend_complete)
            part -> stringResource(R.string.history_legend_partial)
            else -> null
        },
    ).joinToString(", ")
    Column(
        modifier
            .clip(CircleShape)
            .background(fill)
            .padding(vertical = 10.dp)
            .clearAndSetSemantics { contentDescription = said },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelMedium, color = ink)
        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ink)
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (done) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = ink)
        }
    }
}

/**
 * How cleanly the reps were done, over the last few weeks.
 *
 * Shows nothing at all when the camera has never watched a session: see [Accuracy.percent]
 * for why that is null rather than a hopeful 100%.
 *
 * The twin of the steps tile beside it, drawn by the same [DialTile].
 */
@Composable
fun AccuracyCard(percent: Int, modifier: Modifier = Modifier) {
    DialTile(
        title = stringResource(R.string.home_accuracy),
        icon = R.drawable.ic_check,
        fraction = percent / 100f,
        value = stringResource(R.string.home_accuracy_value, percent),
        unit = null,
        caption = stringResource(R.string.home_accuracy_hint, Accuracy.WINDOW_DAYS),
        tone = PanelTone.LAVENDER,
        spoken = stringResource(R.string.home_accuracy_spoken, percent, Accuracy.WINDOW_DAYS),
        modifier = modifier,
    )
}

/**
 * One of the tiles for today's figures.
 *
 * Steps and accuracy are built from the same composable on purpose. They are read as a
 * pair, in one glance, and two tiles laid out differently would look like two unrelated
 * things that happened to end up next to each other. Sharing the shape also means neither
 * can drift out of step with the other later.
 *
 * Everything is sized for half the width of a phone, which is why the dial is 112dp rather
 * than the 180dp it was when the steps card had the screen to itself.
 *
 * Internal rather than private: the caregiver/doctor dashboard shows the same today-tiles
 * about the patient, and a second tile drawn to look like this one would drift from it.
 */
@Composable
internal fun DialTile(
    title: String,
    @DrawableRes icon: Int,
    /**
     * How far round the ring goes, or null for a figure with no goal behind it.
     *
     * Steps and calories are the case this exists for: neither has a target, so a ring would
     * have to be drawn against an invented one. Null keeps the 112dp box, so the tile is still
     * exactly the size of its neighbours in the grid, and simply leaves the ring off.
     */
    fraction: Float?,
    value: String,
    unit: String?,
    caption: String?,
    spoken: String,
    tone: PanelTone,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier,
        colors = CardDefaults.cardColors(
            containerColor = tone.container,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            Modifier
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(14.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            // One description for the whole dial. Read out piece by piece it would be a
            // number, then a word, then a second number, with nothing tying them together.
            Box(
                Modifier
                    .padding(top = 12.dp)
                    .size(112.dp)
                    .semantics { contentDescription = spoken },
                contentAlignment = Alignment.Center,
            ) {
                if (fraction != null) {
                    StepDial(fraction, Modifier.size(112.dp))
                } else {
                    // A bare number alone in a 112dp box reads as a rendering fault. The tile's
                    // own icon, large and very faint, fills the space without drawing a ring
                    // against a target nobody has set.
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f),
                        modifier = Modifier.size(92.dp),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        value,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    // No word under a percentage: "82%" has already said what it is.
                    if (unit != null) {
                        Text(
                            unit,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (caption != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The next exercise of the day, with one button to get into it. */
@Composable
fun NextExerciseCard(next: ExerciseProgress, started: Boolean, onStart: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier, tone = PanelTone.LAVENDER, spacing = 12.dp) {
        // The one thing to do next, big enough to be the screen's headline: the moving
        // picture, the name, and one large button.
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(PanelTone.WHITE.container)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Exercises.byId(next.item.exerciseId)?.let { exercise ->
                DemoThumbnail(exercise, Modifier.size(92.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.home_next_exercise),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    exerciseName(next.item.exerciseId),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.home_next_detail, next.item.sets, next.item.repsPerSet),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
            Text(stringResource(if (started) R.string.action_resume_workout else R.string.action_start_workout))
        }
    }
}

/** Exercises and medicines both: nothing is left of what the doctor asked for today. */
@Composable
fun AllDoneCard() {
    Panel(tone = PanelTone.MINT) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(R.drawable.ic_check, tone = PanelTone.WHITE, tint = StatusColors.good)
            Text(
                stringResource(R.string.home_all_done),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Every exercise in the plan today, with how often it has been done. A row opens it. */
@Composable
fun TodayExercises(exercises: List<ExerciseProgress>, onOpen: (ExerciseProgress) -> Unit) {
    Panel(padding = 0.dp, spacing = 0.dp) {
        Text(
            stringResource(R.string.home_today_exercises),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
        exercises.forEach { progress ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpen(progress) }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(exerciseName(progress.item.exerciseId), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.session_done_today, progress.done, progress.item.timesPerDay),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    painterResource(if (progress.finished) R.drawable.ic_check else R.drawable.ic_chevron_right),
                    contentDescription = if (progress.finished) stringResource(R.string.cd_done) else null,
                    tint = if (progress.finished) StatusColors.good else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** There is a plan, but no exercise or medicine in it that is for today. */
@Composable
fun PlanWithNothingToday(onOpenPlan: () -> Unit) {
    Panel(tone = PanelTone.LAVENDER, spacing = 12.dp) {
        Text(stringResource(R.string.home_plan_nothing_today), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onOpenPlan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.action_see_plan))
        }
    }
}

/** The date of the next visit, when there is one, and the report to take along. */
@Composable
fun VisitCard(nextVisit: LocalDate?, onReport: () -> Unit) {
    Panel(spacing = 12.dp) {
        if (nextVisit != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBadge(R.drawable.ic_calendar, tone = PanelTone.PEACH)
                Column {
                    Text(stringResource(R.string.caregiver_next_visit), style = MaterialTheme.typography.titleMedium)
                    Text(formatDate(nextVisit), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        FilledTonalButton(onClick = onReport, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.nav_report), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * What today's work is likely to have burnt.
 *
 * Adds up two sources the app already keeps: the walks and runs it recorded, and the exercise
 * sessions it watched. Both come from a MET value against body weight and elapsed time, which
 * is why there is no figure at all without a weight -- the tile shows a dash then, exactly as
 * the session screen does, rather than a number that would be the same for everybody.
 *
 * No ring: nobody has been given a calorie target and the app does not invent one.
 */
@Composable
fun CaloriesCard(kilocalories: Int?, modifier: Modifier = Modifier) {
    DialTile(
        title = stringResource(R.string.home_calories_title),
        icon = R.drawable.ic_streak_flame,
        fraction = null,
        value = kilocalories?.toString() ?: stringResource(R.string.session_stat_pending),
        unit = stringResource(R.string.home_calories_unit),
        caption = if (kilocalories == null) {
            stringResource(R.string.home_calories_no_weight)
        } else {
            stringResource(R.string.home_calories_hint)
        },
        spoken = kilocalories?.let { stringResource(R.string.home_calories_spoken, it) }
            ?: stringResource(R.string.home_calories_no_weight),
        tone = PanelTone.PEACH,
        modifier = modifier,
    )
}
