package com.physiosaathi.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.data.TrendData
import com.physiosaathi.domain.RomTrend
import com.physiosaathi.domain.StepWeek
import com.physiosaathi.domain.WeekBar
import com.physiosaathi.engine.Exercises
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.theme.StatusColors
import java.time.LocalDate
import kotlin.math.roundToInt

/** Amber: some of the plan was done, or some pain was reported. */
private val SomeColor = Color(0xFFF9A825)

/**
 * The two charts on the history screen.
 *
 * WHY: everything else in the app answers "did I do my exercises today?". These answer "is my
 * joint getting better?", which is the question the exercises are for. The app has recorded
 * the range of motion of every session since M8 and, until now, has only ever shown it one
 * session at a time - where a number means nothing, because recovery is a direction.
 */
@Composable
fun ProgressSection(
    data: TrendData?,
    modifier: Modifier = Modifier,
    showJointRange: Boolean = true,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.progress_title),
            style = MaterialTheme.typography.titleLarge,
            color = StatusColors.brand,
        )
        if (data == null) return@Column
        val anyWalking = data.stepWeeks.any { it.steps > 0 }
        // Somebody who is not here about a joint is not shown an empty-handed message about
        // one either: with the chart hidden, "nothing to show yet" has to mean nothing in the
        // parts they can see.
        val anyRom = data.rom.isNotEmpty() && showJointRange
        if (!anyRom && data.weeks.none { it.planned > 0 } && !anyWalking) {
            Text(stringResource(R.string.progress_empty), style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        if (anyRom) RangeOfMotionCard(data.rom)

        // The two weekly charts answer the same shape of question -- "am I doing more than I
        // was?" -- so they belong next to each other, where a glance compares them. Side by
        // side each one gets half a phone, which is not enough for twelve labelled columns:
        // the compact form shows the last four weeks, with the figures kept. The
        // numbers are still under the chart, and the full set is still a tap away on the
        // calendar above.
        val hasWeeks = data.weeks.any { it.planned > 0 }
        when {
            hasWeeks && anyWalking -> Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WeeklyCard(data.weeks, Modifier.weight(1f).fillMaxHeight(), compact = true)
                StepsCard(data.stepWeeks, Modifier.weight(1f).fillMaxHeight(), compact = true)
            }
            // On its own a chart gets the whole width, so there is no reason to crop it.
            hasWeeks -> WeeklyCard(data.weeks, Modifier.fillMaxWidth())
            anyWalking -> StepsCard(data.stepWeeks, Modifier.fillMaxWidth())
        }
    }
}

/** The range-of-motion line for one exercise at a time, with the prescribed angle marked. */
@Composable
private fun RangeOfMotionCard(trends: List<RomTrend>) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val trend = trends.getOrNull(selected.coerceIn(0, trends.size - 1)) ?: return

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.progress_rom_title), style = MaterialTheme.typography.titleMedium)

            if (trends.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    trends.forEachIndexed { index, t ->
                        FilterChip(
                            selected = index == selected,
                            onClick = { selected = index },
                            label = { Text(exerciseLabel(t)) },
                        )
                    }
                }
            } else {
                Text(exerciseLabel(trend), style = MaterialTheme.typography.bodyLarge)
            }

            RomChart(trend)

            // The dates the line runs between.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDate(LocalDate.ofEpochDay(trend.points.first().day)), style = MaterialTheme.typography.labelMedium)
                if (trend.points.size > 1) {
                    Text(formatDate(LocalDate.ofEpochDay(trend.points.last().day)), style = MaterialTheme.typography.labelMedium)
                }
            }

            Text(
                stringResource(R.string.progress_first_best, trend.first.roundToInt(), trend.best.roundToInt()),
                style = MaterialTheme.typography.bodyMedium,
            )
            val change = trend.improvement.roundToInt()
            Text(
                text = when {
                    trend.points.size < 2 -> stringResource(R.string.progress_one_session)
                    change > 0 -> stringResource(R.string.progress_improved, change)
                    change < 0 -> stringResource(R.string.progress_declined, -change)
                    else -> stringResource(R.string.progress_unchanged)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (change > 0) StatusColors.good else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.progress_rom_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The line itself.
 *
 * Higher is always better, whichever way the joint moves: for a squat a smaller knee angle is
 * a deeper bend, and a chart where "improving" pointed downwards for half the exercises would
 * be read wrong by everyone. [RomTrend.heightOf] does that flip.
 */
@Composable
private fun RomChart(trend: RomTrend) {
    val lineColor = MaterialTheme.colorScheme.primary
    // Read here, not inside the Canvas: a draw block is not composable, and these colours now
    // come from the theme rather than being constants.
    val painColor = StatusColors.warning
    val targetColor = MaterialTheme.colorScheme.outline
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val label = stringResource(R.string.cd_rom_chart)
    val summary = stringResource(
        R.string.progress_first_best,
        trend.first.roundToInt(),
        trend.best.roundToInt(),
    )

    Box(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = "$label. $summary" }) {
        Canvas(Modifier.fillMaxSize()) {
            val padLeft = 4.dp.toPx()
            val padRight = 4.dp.toPx()
            val padY = 10.dp.toPx()
            val chartWidth = (size.width - padLeft - padRight).coerceAtLeast(1f)
            val chartHeight = (size.height - padY * 2).coerceAtLeast(1f)

            fun x(index: Int): Float =
                if (trend.points.size == 1) padLeft + chartWidth / 2f
                else padLeft + chartWidth * index / (trend.points.size - 1)

            fun y(angle: Float): Float = padY + chartHeight * (1f - trend.heightOf(angle))

            // The frame of the chart.
            drawLine(gridColor, Offset(padLeft, padY), Offset(padLeft, padY + chartHeight), strokeWidth = 1.dp.toPx())
            drawLine(
                gridColor,
                Offset(padLeft, padY + chartHeight),
                Offset(padLeft + chartWidth, padY + chartHeight),
                strokeWidth = 1.dp.toPx(),
            )

            // The angle the doctor's plan asks for: a dashed line to aim at.
            val targetY = y(trend.targetAngle)
            drawLine(
                color = targetColor,
                start = Offset(padLeft, targetY),
                end = Offset(padLeft + chartWidth, targetY),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
            )

            // The patient's own line.
            if (trend.points.size > 1) {
                val path = Path()
                trend.points.forEachIndexed { i, point ->
                    val px = x(i)
                    val py = y(point.angle)
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(path, lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            trend.points.forEachIndexed { i, point ->
                val centre = Offset(x(i), y(point.angle))
                drawCircle(lineColor, radius = 5.dp.toPx(), center = centre)
                // Pain is marked on the day it happened, so a dip has its explanation beside it.
                when (point.painLevel) {
                    2 -> drawCircle(painColor, radius = 9.dp.toPx(), center = centre, style = Stroke(width = 3.dp.toPx()))
                    1 -> drawCircle(SomeColor, radius = 9.dp.toPx(), center = centre, style = Stroke(width = 3.dp.toPx()))
                }
            }
        }
        // The degrees at each end of the chart, and the dashed line's meaning.
        Text(
            stringResource(R.string.progress_degrees, betterEnd(trend).roundToInt()),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.TopEnd),
        )
        Text(
            stringResource(R.string.progress_degrees, worseEnd(trend).roundToInt()),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "- - " + stringResource(R.string.progress_degrees, trend.targetAngle.roundToInt()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline,
        )
        if (trend.points.any { it.painLevel != null && it.painLevel > 0 }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(10.dp).padding(1.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(painColor, style = Stroke(width = 2.dp.toPx()))
                    }
                }
                Text(stringResource(R.string.progress_pain_title), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** How many exercise sessions were done each week, against how many were planned. */
@Composable
private fun WeeklyCard(weeks: List<WeekBar>, modifier: Modifier = Modifier, compact: Boolean = false) {
    val shown = weeks.takeLast(if (compact) COMPACT_WEEKS else MAX_WEEKS)
    val label = stringResource(R.string.cd_week_chart)
    Card(modifier) {
        Column(
            Modifier.padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.progress_adherence_title),
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            )
            Row(
                Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                shown.forEach { week ->
                    WeekColumn(week, Modifier.weight(1f))
                }
            }
            val last = shown.lastOrNull()
            if (last != null) {
                Text(
                    if (compact) {
                        stringResource(R.string.progress_week_done, last.done, last.planned)
                    } else {
                        stringResource(R.string.progress_week_of, formatDate(LocalDate.ofEpochDay(last.startDay))) +
                            " \u00b7 " + stringResource(R.string.progress_week_done, last.done, last.planned)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Steps each week.
 *
 * Scaled to the patient's own best week rather than to a goal: the point of this chart is
 * whether they are walking more than they were, which is readable whatever the target is.
 */
@Composable
private fun StepsCard(weeks: List<StepWeek>, modifier: Modifier = Modifier, compact: Boolean = false) {
    val shown = weeks.takeLast(if (compact) COMPACT_WEEKS else MAX_WEEKS)
    // Scaled to the best week SHOWN, so the two charts beside each other are each read on
    // their own terms. Scaling to the best week ever recorded would flatten a recent run of
    // good weeks into nothing because of one exceptional fortnight months ago.
    val best = shown.maxOfOrNull { it.steps } ?: 0
    val label = stringResource(R.string.cd_steps_chart)
    Card(modifier) {
        Column(
            Modifier.padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.progress_steps_title),
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            )
            Row(
                Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                shown.forEach { week -> StepColumn(week, best, Modifier.weight(1f)) }
            }
            val last = shown.lastOrNull()
            if (last != null) {
                Text(
                    if (compact) {
                        stringResource(R.string.progress_week_steps, last.steps)
                    } else {
                        stringResource(R.string.progress_week_of, formatDate(LocalDate.ofEpochDay(last.startDay))) +
                            " \u00b7 " + stringResource(R.string.progress_week_steps, last.steps)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun StepColumn(week: StepWeek, best: Int, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
        if (showLabel) Text(
            if (week.steps == 0) "" else thousands(week.steps),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        val fraction = if (best <= 0) 0f else (week.steps.toFloat() / best).coerceIn(0f, 1f)
        // A week with no walking still shows a sliver, so it reads as a quiet week rather than
        // as a gap in the chart.
        val filled = (fraction * 0.86f).coerceAtLeast(0.03f)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(filled)
                    .background(
                        if (week.steps == 0) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(4.dp),
                    ),
            )
        }
    }
}

/** 12400 as "12.4k", so twelve weekly labels fit across a narrow phone. */
private fun thousands(steps: Int): String =
    if (steps < 1000) steps.toString() else "%.1fk".format(steps / 1000f)

@Composable
private fun WeekColumn(week: WeekBar, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    val color = when {
        week.planned == 0 -> MaterialTheme.colorScheme.outlineVariant
        week.complete -> StatusColors.good
        week.done > 0 -> SomeColor
        else -> MaterialTheme.colorScheme.errorContainer
    }
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
        if (showLabel) Text(
            if (week.planned == 0) "" else stringResource(R.string.progress_week_done, week.done, week.planned),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        // An empty week still shows a sliver, so the column is visibly "nothing done" rather
        // than missing altogether.
        val filled = (week.fraction * 0.86f).coerceAtLeast(0.03f)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(filled)
                    .background(color, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)),
            )
        }
        Text(
            LocalDate.ofEpochDay(week.startDay).dayOfMonth.toString(),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun exerciseLabel(trend: RomTrend): String {
    val definition = Exercises.byId(trend.exerciseId)
    val name = definition?.let { stringResource(it.nameRes) } ?: trend.exerciseId
    return if (definition?.oneSided == true) "$name \u00b7 " + stringResource(sideLabel(trend.side)) else name
}

/** The degrees shown at the top of the chart (the better end for this exercise). */
private fun betterEnd(trend: RomTrend): Float =
    if (trend.heightOf(trend.range.start) > 0.5f) trend.range.start else trend.range.endInclusive

/** The degrees shown at the bottom of the chart. */
private fun worseEnd(trend: RomTrend): Float =
    if (trend.heightOf(trend.range.start) > 0.5f) trend.range.endInclusive else trend.range.start

/** Up to three months of bars: more than this and they are too thin to read on a phone. */
private const val MAX_WEEKS = 12

/** Fewer, because half a phone cannot hold twelve columns and still show a bar in each. */
/**
 * Weeks shown when the two charts sit side by side.
 *
 * Four, not six. Six fitted, in that each bar had somewhere to be drawn, but half a phone
 * split six ways leaves bars too narrow to compare and no room for the figure above them,
 * and a chart nobody can read is worse than a shorter one they can.
 */
private const val COMPACT_WEEKS = 4
