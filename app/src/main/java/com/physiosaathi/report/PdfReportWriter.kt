package com.physiosaathi.report

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withTranslation
import com.physiosaathi.R
import com.physiosaathi.domain.ReportData
import com.physiosaathi.domain.RomTrend
import com.physiosaathi.domain.StepReport
import com.physiosaathi.domain.WalkTotals
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Draws the one-page A4 report with Android's built-in PdfDocument.
 * Black and white only, so it prints and photocopies well.
 *
 * Coordinates are in PostScript points: an A4 page is 595 x 842 points (1 point = 1/72 inch).
 * We move a "cursor" [y] down the page as we draw. Long lists are cut short ("…and 3 more")
 * so the report always fits on ONE page.
 */
class PdfReportWriter(baseContext: Context, english: Boolean) {

    /** Strings come from this context, so the report can be in English even if the app is not. */
    private val ctx: Context = if (english) {
        baseContext.createConfigurationContext(Configuration(baseContext.resources.configuration).apply { setLocale(Locale.ENGLISH) })
    } else baseContext
    private val locale: Locale = ctx.resources.configuration.locales[0]

    private val pageWidth = 595
    private val pageHeight = 842
    private val margin = 40f
    private val contentWidth = pageWidth - 2 * margin
    private val footerTop = pageHeight - 70f   // nothing but the footer below this line

    private val titlePaint = textPaint(20f, bold = true)
    private val headingPaint = textPaint(13f, bold = true)
    private val bodyPaint = textPaint(10.5f)
    private val boldBodyPaint = textPaint(10.5f, bold = true)
    private val smallPaint = textPaint(8.5f)
    private val linePaint = Paint().apply { color = Color.BLACK; strokeWidth = 0.8f }
    private val lightLinePaint = Paint().apply { color = Color.GRAY; strokeWidth = 0.4f }
    private val chartLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 1.2f }
    private val chartDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val targetPaint = Paint().apply {
        color = Color.GRAY
        strokeWidth = 0.8f
        pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
    }

    private var y = 0f
    private lateinit var canvas: Canvas

    /** Writes the report to [file] (overwriting it). */
    fun write(data: ReportData, file: File) {
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
            canvas = page.canvas
            y = margin
            drawContent(data)
            drawFooter()
            document.finishPage(page)
            file.parentFile?.mkdirs()
            file.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    private fun drawContent(data: ReportData) {
        // Only exercises measured on two or more days can show a line.
        val charts = data.romTrends.filter { it.points.size >= 2 }
        // Measured, not guessed: a long exercise name wraps, and a wrapped line is 13pt the
        // guard would otherwise miss, which is how a "one-page" report grows a second page.
        val chartSpace = if (charts.isEmpty()) 0f else CHART_GAP + headingHeight(romHeading) + romChartHeight(charts.first())

        // ----- Header -----
        text(ctx.getString(R.string.report_title), titlePaint)
        y += 4f
        text(ctx.getString(R.string.report_patient, data.patientName), bodyPaint)
        text(ctx.getString(R.string.report_doctor, data.doctorName.ifBlank { "–" }), bodyPaint)
        text(ctx.getString(R.string.report_period, date(data.fromDay), date(data.toDay)), bodyPaint)
        y += 4f
        canvas.drawLine(margin, y, margin + contentWidth, y, linePaint)
        y += 10f

        // ----- Exercises -----
        heading(ctx.getString(R.string.report_exercises))
        if (data.exercises.isEmpty()) {
            text(ctx.getString(R.string.report_no_exercises), bodyPaint)
        } else {
            val widths = floatArrayOf(0.26f, 0.13f, 0.10f, 0.13f, 0.12f, 0.26f)
            tableRow(
                listOf(
                    ctx.getString(R.string.col_exercise), ctx.getString(R.string.col_sessions), ctx.getString(R.string.col_total_reps),
                    ctx.getString(R.string.col_warning_reps), ctx.getString(R.string.col_best_angle), ctx.getString(R.string.col_common_warning),
                ),
                widths, boldBodyPaint, underline = true,
            )
            // Keep room for: medicines (heading + 3 rows), streak and pain, pain stops (heading + 2 rows).
            limited(data.exercises, maxRows = 8, reserveBelow = 285f) { row ->
                val def = Exercises.byId(row.exerciseId)
                val name = (Exercises.nameRes(row.exerciseId)?.let(ctx::getString) ?: com.physiosaathi.domain.CustomExercise.nameOf(row.exerciseId) ?: row.exerciseId) + sideSuffix(row.side, def?.oneSided == true)
                val warning = row.mostCommonWarning?.let(Exercises::warningMessageRes)?.let(ctx::getString) ?: ctx.getString(R.string.report_none)
                val best = row.bestAngle?.let { "${it.roundToInt()}\u00b0" } ?: "\u2013"
                tableRow(
                    listOf(name, "${row.sessionsDone} / ${row.sessionsPlanned}", row.totalReps.toString(), row.repsWithWarning.toString(), best, warning),
                    widths, bodyPaint,
                )
            }
        }
        y += 8f

        // ----- Medicines -----
        heading(ctx.getString(R.string.report_medicines))
        if (data.medicines.isEmpty()) {
            text(ctx.getString(R.string.report_no_medicines), bodyPaint)
        } else {
            val widths = floatArrayOf(0.55f, 0.45f)
            tableRow(listOf(ctx.getString(R.string.col_medicine), ctx.getString(R.string.col_doses)), widths, boldBodyPaint, underline = true)
            // Keep room for: streak, pain stops (heading + 2 rows).
            limited(data.medicines, maxRows = 8, reserveBelow = 150f) { m ->
                val name = if (m.dose.isBlank()) m.name else "${m.name} (${m.dose})"
                tableRow(listOf(name, "${m.taken} / ${m.scheduled}"), widths, bodyPaint)
            }
        }
        y += 8f

        // ----- Streak and missed days -----
        heading(ctx.getString(R.string.report_adherence))
        text(ctx.getString(R.string.report_streak, data.currentStreak) + "     " + ctx.getString(R.string.report_days_missed, data.daysMissed), bodyPaint)
        if (data.painCounts.isNotEmpty()) {
            text(
                ctx.getString(
                    R.string.report_pain_summary,
                    data.painCounts[0] ?: 0,
                    data.painCounts[1] ?: 0,
                    data.painCounts[2] ?: 0,
                ),
                bodyPaint,
            )
        }
        if (data.painScoreAverage != null && data.painScoreHighest != null) {
            text(
                ctx.getString(
                    R.string.report_pain_score,
                    String.format(java.util.Locale.US, "%.1f", data.painScoreAverage),
                    data.painScoreHighest,
                ),
                bodyPaint,
            )
        }
        text(stepsLine(data.steps), bodyPaint)
        // Walking, on one line. It sits with the adherence figures rather than in a section of
        // its own because this report has exactly one page and a heading costs more than it
        // tells a doctor who can read the line.
        text(walkingLine(data.walking), bodyPaint)
        y += 8f

        // ----- Pain stops -----
        heading(ctx.getString(R.string.report_pain_stops))
        if (data.painStops.isEmpty()) {
            text(ctx.getString(R.string.report_no_pain_stops), bodyPaint)
        } else {
            val widths = floatArrayOf(0.25f, 0.15f, 0.60f)
            tableRow(listOf(ctx.getString(R.string.col_date), ctx.getString(R.string.col_time), ctx.getString(R.string.col_exercise)), widths, boldBodyPaint, underline = true)
            // Leave room for one range-of-motion line below, if there is one to draw.
            limited(data.painStops, maxRows = 20, reserveBelow = chartSpace) { p ->
                val at = Instant.ofEpochMilli(p.startedAtMillis).atZone(ZoneId.systemDefault())
                val def = Exercises.byId(p.exerciseId)
                val name = (Exercises.nameRes(p.exerciseId)?.let(ctx::getString) ?: com.physiosaathi.domain.CustomExercise.nameOf(p.exerciseId) ?: p.exerciseId) + sideSuffix(p.side, def?.oneSided == true)
                tableRow(
                    listOf(
                        at.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)),
                        at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)),
                        name,
                    ),
                    widths, bodyPaint,
                )
            }
        }

        // ----- How far the joint moves -----
        // Last on the page on purpose: drawn only with the room that is genuinely left over,
        // so a patient with a long list of pain stops still gets a complete report.
        if (charts.isNotEmpty() && y + chartSpace <= footerTop) {
            y += CHART_GAP
            heading(romHeading)
            for (trend in charts) {
                if (y + romChartHeight(trend) > footerTop) break
                drawRomChart(trend)
            }
        }
    }

    /**
     * One range-of-motion line: the patient's own measurements, with a dashed line at the
     * angle the exercise asks for. Black and white, like the rest of the page.
     */
    private fun drawRomChart(trend: RomTrend) {
        text(chartTitle(trend), boldBodyPaint)
        val top = y
        val left = margin + 4f
        val width = contentWidth - 8f
        val points = trend.points

        fun px(index: Int): Float =
            if (points.size == 1) left + width / 2f else left + width * index / (points.size - 1)

        fun py(angle: Float): Float = top + CHART_HEIGHT * (1f - trend.heightOf(angle))

        canvas.drawLine(left, top, left, top + CHART_HEIGHT, lightLinePaint)
        canvas.drawLine(left, top + CHART_HEIGHT, left + width, top + CHART_HEIGHT, lightLinePaint)
        val targetY = py(trend.targetAngle)
        canvas.drawLine(left, targetY, left + width, targetY, targetPaint)
        for (i in 1 until points.size) {
            canvas.drawLine(px(i - 1), py(points[i - 1].angle), px(i), py(points[i].angle), chartLinePaint)
        }
        points.forEachIndexed { i, point -> canvas.drawCircle(px(i), py(point.angle), 1.8f, chartDotPaint) }

        y = top + CHART_HEIGHT + 2f
        text(chartDates(trend), smallPaint)
        y += 4f
    }

    private fun drawFooter() {
        var fy = footerTop + 10f
        canvas.drawLine(margin, fy, margin + contentWidth, fy, linePaint)
        fy += 6f
        for (line in listOf(
            ctx.getString(R.string.report_footer),
            ctx.getString(R.string.report_generated_on, date(LocalDate.now().toEpochDay())),
            ctx.getString(R.string.disclaimer_text),
        )) {
            val layout = layout(line, smallPaint, contentWidth)
            canvas.withTranslation(margin, fy) { layout.draw(this) }
            fy += layout.height + 2f
        }
    }

    // ---------- Small drawing helpers ----------

    private val romHeading: String get() = ctx.getString(R.string.progress_rom_title)

    private fun chartTitle(trend: RomTrend): String {
        val definition = Exercises.byId(trend.exerciseId)
        val name = (definition?.let { ctx.getString(it.nameRes) } ?: com.physiosaathi.domain.CustomExercise.nameOf(trend.exerciseId) ?: trend.exerciseId) +
            sideSuffix(trend.side, definition?.oneSided == true)
        return name + "   " + ctx.getString(R.string.progress_first_best, trend.first.roundToInt(), trend.best.roundToInt())
    }

    private fun chartDates(trend: RomTrend): String =
        date(trend.points.first().day) + " – " + date(trend.points.last().day) +
            "     - - " + ctx.getString(R.string.progress_degrees, trend.targetAngle.roundToInt())

    /** Every step the phone counted, or a plain "none": see [walkingLine]. */
    private fun stepsLine(steps: StepReport?): String =
        if (steps == null) ctx.getString(R.string.report_steps_none)
        else ctx.getString(
            R.string.report_steps_line,
            steps.total, steps.perDay, steps.daysCounted, steps.mostInADay, date(steps.mostOnDay),
        )

    /** Walking over the period, or a plain "none" so its absence is on the record too. */
    private fun walkingLine(totals: WalkTotals): String = when {
        totals.isEmpty -> ctx.getString(R.string.report_walk_none)
        totals.kilocalories == null -> ctx.getString(
            R.string.report_walk_line_no_calories,
            totals.walks, totals.steps, distance(totals.metres),
        )
        else -> ctx.getString(
            R.string.report_walk_line,
            totals.walks, totals.steps, distance(totals.metres), totals.kilocalories,
        )
    }

    private fun distance(metres: Int): String =
        if (metres >= 1000) ctx.getString(R.string.walk_km_value, metres / 1000f)
        else ctx.getString(R.string.walk_m_value, metres)

    /** Exactly what [heading] will spend: the wrapped text, its 3pt gap and its own 2pt. */
    private fun headingHeight(s: String): Float = layout(s, headingPaint, contentWidth).height + 3f + 2f

    /** Exactly what [drawRomChart] will spend, wrapped lines included. */
    private fun romChartHeight(trend: RomTrend): Float =
        layout(chartTitle(trend), boldBodyPaint, contentWidth).height + 3f +
            CHART_HEIGHT + 2f +
            layout(chartDates(trend), smallPaint, contentWidth).height + 3f +
            4f

    private fun heading(s: String) {
        text(s, headingPaint)
        y += 2f
    }

    /** Draws wrapped text across the full width and moves the cursor down. */
    private fun text(s: String, paint: TextPaint) {
        val layout = layout(s, paint, contentWidth)
        canvas.withTranslation(margin, y) { layout.draw(this) }
        y += layout.height + 3f
    }

    /** One table row. Each cell wraps to at most 2 lines; the row is as tall as its tallest cell. */
    private fun tableRow(cells: List<String>, widths: FloatArray, paint: TextPaint, underline: Boolean = false) {
        var x = margin
        var rowHeight = 0
        cells.forEachIndexed { i, cell ->
            val w = contentWidth * widths[i] - 6f
            val layout = layout(cell, paint, w, maxLines = 2)
            canvas.withTranslation(x, y) { layout.draw(this) }
            rowHeight = maxOf(rowHeight, layout.height)
            x += contentWidth * widths[i]
        }
        y += rowHeight + 3f
        canvas.drawLine(margin, y - 1.5f, margin + contentWidth, y - 1.5f, if (underline) linePaint else lightLinePaint)
        y += 2f
    }

    /**
     * Draws the items while there is room, keeping [reserveBelow] points free for the sections
     * that come after. Stops after [maxRows] items. Anything left over becomes "…and N more".
     */
    private fun <T> limited(items: List<T>, maxRows: Int, reserveBelow: Float = 0f, draw: (T) -> Unit) {
        val limitY = footerTop - reserveBelow
        var drawn = 0
        for (item in items) {
            val isLast = drawn == items.size - 1
            // Need room for this row (at most 2 lines) and, unless it is the last one, a "…more" line.
            val needed = MAX_ROW_HEIGHT + if (isLast) 0f else MORE_LINE_HEIGHT
            if (drawn >= maxRows || y + needed > limitY) break
            draw(item)
            drawn++
        }
        if (drawn < items.size) text(ctx.getString(R.string.report_more, items.size - drawn), bodyPaint)
    }

    private fun layout(s: String, paint: TextPaint, width: Float, maxLines: Int = Int.MAX_VALUE): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    private companion object {
        const val MAX_ROW_HEIGHT = 32f     // a table row with 2 lines of text
        const val MORE_LINE_HEIGHT = 16f   // the "…and N more" line
        const val CHART_HEIGHT = 46f   // the drawn line itself; the rest is measured
        const val CHART_GAP = 8f       // breathing room above the section
    }

    private fun textPaint(size: Float, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun date(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

    private fun sideSuffix(side: Side, oneSided: Boolean): String = when {
        !oneSided -> ""
        side == Side.LEFT -> " – " + ctx.getString(R.string.side_left)
        side == Side.RIGHT -> " – " + ctx.getString(R.string.side_right)
        else -> ""
    }
}
