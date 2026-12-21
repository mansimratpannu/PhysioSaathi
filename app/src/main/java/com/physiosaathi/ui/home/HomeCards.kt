package com.physiosaathi.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import com.physiosaathi.domain.Accuracy
import com.physiosaathi.domain.DayKind
import com.physiosaathi.domain.DayStatus
import com.physiosaathi.domain.ExerciseProgress
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.session.DemoThumbnail
import java.time.LocalDate
import java.time.format.TextStyle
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.components.CardArt
import com.physiosaathi.ui.components.cardArt
import com.physiosaathi.ui.theme.StatusColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * The cards that make up Home.
 *
 * Each one answers a question somebody actually opens the app with: how much have I walked,
 * how far through today's plan am I, how have I been doing lately. Figures are large because
 * a lot of these patients are older, and the thing they came to read should not need squinting.
 */

/**
 * The steps card: a dial, with the day's count in the middle of it.
 *
 * A dial rather than a number alone because the question is never "how many steps" on its
 * own, it is "how many against what I said I would do", and an arc answers that without the
 * patient doing arithmetic. The gap at the bottom is deliberate: a closed ring reads as
 * finished whatever is drawn on it.
 *
 * The fortnight of bars that used to sit under this is gone. It was answering a different
 * question -- how have the last two weeks gone -- which the Progress tab now asks properly,
 * with the week-by-week charts and a calendar.
 *
 * Half the width of the screen now, beside accuracy: the two are today's figures and are
 * read in one glance, so they sit as a pair. See [DialTile], which draws both.
 */
@Composable
fun StepsCard(
    stepsToday: Int,
    stepGoal: Int,
    modifier: Modifier = Modifier,
) {
    val fraction = if (stepGoal > 0) (stepsToday.toFloat() / stepGoal).coerceIn(0f, 1f) else 0f
    DialTile(
        title = stringResource(R.string.home_steps_card),
        icon = R.drawable.ic_activity_walk,
        fraction = fraction,
        value = thousands(stepsToday),
        unit = stringResource(R.string.home_steps_unit),
        caption = if (stepGoal > 0) stringResource(R.string.home_steps_of_goal, stepGoal) else null,
        art = CardArt.STEPS,
        spoken = if (stepGoal > 0) {
            stringResource(R.string.home_steps_of_goal_spoken, stepsToday, stepGoal)
        } else {
            stringResource(R.string.home_steps_spoken, stepsToday)
        },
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
 * past the full sweep, so somebody at twice their goal sees a complete dial rather than a
 * second lap, which would read as being back near the start.
 */
@Composable
private fun StepDial(fraction: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val filled = MaterialTheme.colorScheme.primary
    val ticks = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)

    Canvas(modifier) {
        val stroke = 13.dp.toPx()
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

@Composable
private fun Figure(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}



@Suppress("unused")
private val unusedWidth = 0.dp.let { Modifier.width(it) }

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
    Card(modifier.fillMaxWidth()) {
        Column(
            Modifier.cardArt(CardArt.STREAK).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_streak_flame),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                week.forEach { status -> DayPill(status) }
            }
        }
    }
}

/** One day of the streak row: the weekday letter, filled in when the plan was finished. */
@Composable
private fun DayPill(status: DayStatus) {
    val date = LocalDate.ofEpochDay(status.day)
    val done = status.kind == DayKind.COMPLETE
    val part = status.kind == DayKind.PARTIAL
    val fill = when {
        done -> MaterialTheme.colorScheme.primary
        part -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(fill),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (done) FontWeight.Bold else FontWeight.Normal,
                color = if (done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(4.dp))
        // Read through LocalConfiguration rather than Locale.getDefault(): the in-app
        // language picker changes the locale while the app is running, and a day row that
        // kept yesterday's language until the next restart would be a small lie every time.
        val locale = LocalConfiguration.current.locales[0]
        Text(
            date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
        art = CardArt.ACCURACY,
        spoken = stringResource(R.string.home_accuracy_spoken, percent, Accuracy.WINDOW_DAYS),
        modifier = modifier,
    )
}

/**
 * One of the two tiles at the top of Home.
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
     * Calories are the case this exists for: nobody has set a calorie target, so a ring would
     * have to be drawn against an invented one. Null keeps the 112dp box, so the tile is still
     * exactly the size of its neighbours in the grid, and simply leaves the ring off.
     */
    fraction: Float?,
    value: String,
    unit: String?,
    caption: String?,
    spoken: String,
    art: CardArt,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Card(modifier) {
        Column(
            Modifier
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .cardArt(art)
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

/**
 * The next exercise of the day, with one button to get into it.
 *
 * This is the only place on Home that starts an exercise. The list of today's exercises
 * belongs to the Workout tab and is deliberately not repeated here: one row, the next thing
 * to do, so there is no second list to keep in step with the first.
 */
@Composable
fun ResumeCard(
    next: ExerciseProgress?,
    hasPlan: Boolean,
    started: Boolean,
    onStart: (ExerciseProgress) -> Unit,
    onSetUpPlan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(
            Modifier.cardArt(CardArt.RESUME).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                !hasPlan -> {
                    Text(stringResource(R.string.home_no_plan), style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = onSetUpPlan, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(R.string.action_set_up_plan))
                    }
                }
                next == null -> {
                    Text(
                        stringResource(R.string.home_all_done),
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusColors.good,
                        fontWeight = FontWeight.Bold,
                    )
                }
                else -> {
                    // The one thing to do next, big enough to be the screen's headline:
                    // the moving picture, the name, and one large button.
                    Row(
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
                                com.physiosaathi.domain.CustomExercise.nameOf(next.item.exerciseId)
                                    ?: stringResource(Exercises.byId(next.item.exerciseId)?.nameRes ?: R.string.plan_exercise),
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
                    Button(
                        onClick = { onStart(next) },
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                    ) {
                        Text(
                            stringResource(
                                if (started) R.string.action_resume_workout else R.string.action_start_workout,
                            ),
                        )
                    }
                }
            }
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
        art = CardArt.CALORIES,
        modifier = modifier,
    )
}

/**
 * Today's doses, and the way in to tick them off.
 *
 * Tapping it opens the medicines list, because a patient looking at "1 of 3" is usually about
 * to record the other two. Counts only what is scheduled for today, so it empties and refills
 * with the day rather than growing forever.
 */
@Composable
fun MedsCard(taken: Int, total: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    // Nothing scheduled is not the same as nothing taken. With no doses today the tile stops
    // being a count and becomes the way in to add one, rather than showing "0 of 0" or
    // disappearing and taking the feature with it.
    val empty = total <= 0
    DialTile(
        title = stringResource(R.string.home_meds_title),
        icon = R.drawable.ic_medicine,
        fraction = if (empty) null else taken.toFloat() / total,
        value = if (empty) stringResource(R.string.session_stat_pending) else "$taken",
        unit = if (empty) null else stringResource(R.string.home_meds_of, total),
        caption = stringResource(
            if (empty) R.string.home_meds_none else R.string.home_meds_hint,
        ),
        spoken = if (empty) {
            stringResource(R.string.home_meds_none)
        } else {
            stringResource(R.string.home_meds_spoken, taken, total)
        },
        art = CardArt.MEDS,
        modifier = modifier,
        onClick = onOpen,
    )
}
