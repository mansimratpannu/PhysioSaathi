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
import androidx.core.graphics.withTranslation
import com.physiosaathi.R
import com.physiosaathi.domain.CustomExercise
import com.physiosaathi.domain.DoneOf
import com.physiosaathi.domain.ExerciseReportRow
import com.physiosaathi.domain.MedicineReportRow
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
 * Draws the A4 report with Android's built-in PdfDocument.
 * Black and white only, so it prints and photocopies well.
 *
 * The first thing on it is four figures a doctor can read in a few seconds; everything under them
 * is the detail. Most patients fit on one page. When there is more, it goes on to another page:
 * nothing is left out, because a pain stop that is not on the page did not happen, as far as the
 * doctor can tell.
 *
 * Coordinates are in PostScript points: an A4 page is 595 x 842 points (1 point = 1/72 inch).
 * We move a "cursor" [y] down the page as we draw, and measure each piece before drawing it.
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
    private val footerTop = pageHeight - 66f   // nothing but the footer below this line

    private val namePaint = textPaint(20f, bold = true)
    private val figurePaint = textPaint(17f, bold = true)
    private val headingPaint = textPaint(12.5f, bold = true)
    private val bodyPaint = textPaint(10f)
    private val boldBodyPaint = textPaint(10f, bold = true)
    private val smallPaint = textPaint(8.5f)
    private val linePaint = Paint().apply { color = Color.BLACK; strokeWidth = 0.8f }
    private val lightLinePaint = Paint().apply { color = Color.GRAY; strokeWidth = 0.4f }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 0.8f; style = Paint.Style.STROKE }
    private val chartLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 1.2f }
    private val chartDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val targetPaint = Paint().apply {
        color = Color.GRAY
        strokeWidth = 0.8f
        pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
    }

    private var y = 0f
    private lateinit var document: PdfDocument
    private lateinit var page: PdfDocument.Page
    private lateinit var data: ReportData
    private var pageNumber = 0
    private var pageCount = 0
    private val canvas: Canvas get() = page.canvas

    /** Writes the report to [file] (overwriting it). */
    fun write(data: ReportData, file: File) {
        this.data = data
        // Once to count the pages, then again to write "Page 1 of 2" on them.
        pageCount = 0
        pageCount = render { }
        render { document ->
            file.parentFile?.mkdirs()
            file.outputStream().use { document.writeTo(it) }
        }
    }

    /** Draws every page and says how many there were. */
    private fun render(use: (PdfDocument) -> Unit): Int {
        document = PdfDocument()
        try {
            pageNumber = 0
            startPage()
            drawContent()
            finishPage()
            use(document)
            return pageNumber
        } finally {
            document.close()
        }
    }

    private fun startPage() {
        pageNumber++
        page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        y = TOP
    }

    private fun finishPage() {
        drawFooter()
        document.finishPage(page)
    }

    /** Starts a new page unless [height] more points fit on this one. */
    private fun makeRoom(height: Float): Boolean {
        if (y + height <= footerTop) return false
        finishPage()
        startPage()
        // Whose page this is, for when the sheets get separated.
        text("${data.patientName}  ·  ${period()}", smallPaint)
        y += 6f
        return true
    }

    private fun drawContent() {
        drawHeader()
        drawFigures()
        drawExercises()
        drawPain()
        drawMovement()
        drawMedicines()
        drawDays()
    }

    private fun drawHeader() {
        text(ctx.getString(R.string.report_title), bodyPaint)
        text(data.patientName, namePaint)
        text(ctx.getString(R.string.report_doctor, data.doctorName.ifBlank { DASH }) + "  ·  " + period(), bodyPaint)
        y += 6f
    }

    private class Figure(val value: String, val label: String, val detail: String)

    /** The four figures to read first, side by side in one box. */
    private fun drawFigures() {
        val average = data.painScoreAverage
        val highest = data.painScoreHighest
        val figures = listOf(
            Figure(doneOf(data.sessions), ctx.getString(R.string.report_figure_sessions), percent(data.sessions)),
            Figure(doneOf(data.doses), ctx.getString(R.string.report_figure_doses), percent(data.doses)),
            Figure(
                average?.let { ctx.getString(R.string.report_out_of_ten, String.format(Locale.US, "%.1f", it)) } ?: DASH,
                ctx.getString(R.string.report_figure_pain),
                highest?.let { ctx.getString(R.string.report_pain_highest, it) }.orEmpty(),
            ),
            Figure(data.painStopCount?.toString() ?: DASH, ctx.getString(R.string.report_figure_stops), ""),
        )
        val cell = contentWidth / figures.size
        val columns = figures.map { f ->
            listOf(f.value to figurePaint, f.label to smallPaint, f.detail to smallPaint)
                .filter { it.first.isNotEmpty() }
                .map { (words, paint) -> layout(words, paint, cell - 16f) }
        }
        val height = columns.maxOf { c -> c.sumOf { it.height } } + 16f
        canvas.drawRect(margin, y, margin + contentWidth, y + height, boxPaint)
        columns.forEachIndexed { i, column ->
            val x = margin + cell * i
            if (i > 0) canvas.drawLine(x, y, x, y + height, lightLinePaint)
            var top = y + 8f
            column.forEach { line ->
                canvas.withTranslation(x + 8f, top) { line.draw(this) }
                top += line.height
            }
        }
        y += height + 12f
    }

    private fun drawExercises() {
        heading(ctx.getString(R.string.report_exercises), keepWith = 60f)
        if (data.exercises.isEmpty()) {
            text(ctx.getString(R.string.report_no_exercises), bodyPaint)
        } else {
            table(
                widths = floatArrayOf(0.32f, 0.12f, 0.10f, 0.18f, 0.28f),
                header = listOf(R.string.col_exercise, R.string.col_sessions, R.string.col_total_reps, R.string.col_angle, R.string.col_warnings),
                rows = data.exercises.map { row ->
                    listOf(
                        name(row.exerciseId, row.side),
                        ctx.getString(R.string.report_done_of, row.sessionsDone, row.sessionsPlanned),
                        row.totalReps.toString(),
                        angles(row),
                        warnings(row),
                    )
                },
            )
        }
        y += SECTION_GAP
    }

    private fun drawPain() {
        heading(ctx.getString(R.string.report_pain), keepWith = 50f)
        if (data.sessionsRecorded == 0) {
            text(ctx.getString(R.string.report_pain_unknown), bodyPaint)
            y += SECTION_GAP
            return
        }
        if (data.painCounts.isNotEmpty()) {
            text(
                ctx.getString(R.string.report_pain_summary, data.painCounts[0] ?: 0, data.painCounts[1] ?: 0, data.painCounts[2] ?: 0),
                bodyPaint,
            )
        }
        if (data.painStops.isEmpty()) {
            text(ctx.getString(R.string.report_no_pain_stops), bodyPaint)
        } else {
            table(
                widths = floatArrayOf(0.30f, 0.70f),
                header = listOf(R.string.report_figure_stops, R.string.col_exercise),
                rows = data.painStops.map { stop ->
                    listOf(dateAndTime(stop.startedAtMillis), name(stop.exerciseId, stop.side))
                },
            )
        }
        y += SECTION_GAP
    }

    /** One line per exercise measured on two or more days, up to three side by side. */
    private fun drawMovement() {
        val charts = data.romTrends.filter { it.points.size >= 2 }
        if (charts.isEmpty()) return
        val columns = minOf(charts.size, 3)
        val width = (contentWidth - CHART_GAP * (columns - 1)) / columns
        val rows = charts.chunked(columns)
        val help = layout(ctx.getString(R.string.report_chart_help), smallPaint, contentWidth)

        fun height(row: List<RomTrend>) = row.maxOf { titleOf(it, width).height + datesOf(it, width).height } + CHART_HEIGHT + 12f

        heading(ctx.getString(R.string.progress_rom_title), keepWith = help.height + 3f + height(rows.first()))
        draw(help)
        for (row in rows) {
            val height = height(row)
            makeRoom(height)
            // The lines sit level even when one name wraps and the other does not.
            val titles = row.maxOf { titleOf(it, width).height }
            row.forEachIndexed { i, trend -> drawChart(trend, margin + i * (width + CHART_GAP), width, titles) }
            y += height
        }
        y += SECTION_GAP - 4f
    }

    /** One range-of-motion line: the patient's own measurements, and a dashed line at the angle the exercise asks for. */
    private fun drawChart(trend: RomTrend, left: Float, width: Float, titleHeight: Int) {
        canvas.withTranslation(left, y) { titleOf(trend, width).draw(this) }
        val top = y + titleHeight + 2f
        val points = trend.points

        fun px(index: Int): Float = left + 3f + (width - 6f) * index / (points.size - 1)
        fun py(angle: Float): Float = top + CHART_HEIGHT * (1f - trend.heightOf(angle))

        canvas.drawLine(left, top, left, top + CHART_HEIGHT, lightLinePaint)
        canvas.drawLine(left, top + CHART_HEIGHT, left + width, top + CHART_HEIGHT, lightLinePaint)
        val targetY = py(trend.targetAngle)
        canvas.drawLine(left, targetY, left + width, targetY, targetPaint)
        for (i in 1 until points.size) {
            canvas.drawLine(px(i - 1), py(points[i - 1].angle), px(i), py(points[i].angle), chartLinePaint)
        }
        points.forEachIndexed { i, point -> canvas.drawCircle(px(i), py(point.angle), 1.6f, chartDotPaint) }
        canvas.withTranslation(left, top + CHART_HEIGHT + 2f) { datesOf(trend, width).draw(this) }
    }

    private fun drawMedicines() {
        heading(ctx.getString(R.string.report_medicines), keepWith = 40f)
        if (data.medicines.isEmpty()) {
            text(ctx.getString(R.string.report_no_medicines), bodyPaint)
        } else {
            table(
                widths = floatArrayOf(0.62f, 0.38f),
                header = listOf(R.string.col_medicine, R.string.col_doses),
                rows = data.medicines.map { m ->
                    listOf(
                        medicine(m),
                        ctx.getString(R.string.report_done_of, m.taken, m.scheduled),
                    )
                },
            )
        }
        y += SECTION_GAP
    }

    /** The name and how much of it, in the words of the medicine cards (see MedicineRow). */
    private fun medicine(m: MedicineReportRow): String = when {
        m.dose.isBlank() -> m.name
        m.timesADay > 1 -> m.name + "  ·  " + ctx.getString(R.string.med_total_dose_each, m.dose)
        else -> m.name + "  ·  " + ctx.getString(R.string.med_total_dose, m.dose)
    }

    private fun drawDays() {
        heading(ctx.getString(R.string.report_days), keepWith = 80f)   // all of it, so no page holds one last line
        val days = data.days
        text(
            if (days.planned == 0) ctx.getString(R.string.report_days_none)
            else ctx.getString(R.string.report_days_line, days.complete, days.partial, days.missed) +
                "  " + ctx.getString(R.string.report_streak, data.currentStreak),
            bodyPaint,
        )
        text(stepsLine(data.steps), bodyPaint)
        text(walkingLine(data.walking), bodyPaint)
    }

    private fun drawFooter() {
        var fy = footerTop + 10f
        canvas.drawLine(margin, fy, margin + contentWidth, fy, linePaint)
        fy += 5f
        val created = ctx.getString(R.string.report_generated_on, date(LocalDate.now().toEpochDay()))
        val pages = if (pageCount > 1) "  ·  " + ctx.getString(R.string.report_page_of, pageNumber, pageCount) else ""
        val madeFrom = data.savedAtMillis?.let { ctx.getString(R.string.doctor_report_footer, dateAndTime(it)) }
            ?: ctx.getString(R.string.report_footer)
        for (line in listOf(madeFrom, ctx.getString(R.string.disclaimer_text), created + pages)) {
            val layout = layout(line, smallPaint, contentWidth)
            canvas.withTranslation(margin, fy) { layout.draw(this) }
            fy += layout.height + 1f
        }
    }

    // ---------- The words in the cells ----------

    private fun period(): String {
        val days = (data.toDay - data.fromDay + 1).toInt()
        return ctx.getString(R.string.report_period, date(data.fromDay), date(data.toDay)) +
            " (" + ctx.resources.getQuantityString(R.plurals.progress_streak_days, days, days) + ")"
    }

    private fun doneOf(figure: DoneOf?): String =
        figure?.let { ctx.getString(R.string.report_done_of, it.done, it.planned) } ?: DASH

    private fun percent(figure: DoneOf?): String =
        figure?.takeIf { it.planned > 0 }?.let { "${(100f * it.done / it.planned).roundToInt()}%" }.orEmpty()

    /**
     * "143° → 121° (119°)": the first day, the last day and the best. Only the best when there was
     * one day of it, and a dash when it was never measured. The last day is there because a joint
     * that moves less than it did has a best that says nothing of the kind.
     */
    private fun angles(row: ExerciseReportRow): String {
        val best = row.bestAngle?.roundToInt() ?: return DASH
        val trend = data.trendOf(row)?.takeIf { it.points.size >= 2 } ?: return "($best°)"
        return "${firstToLast(trend)} ($best°)"
    }

    private fun firstToLast(trend: RomTrend) = "${trend.first.roundToInt()}° → ${trend.latest.roundToInt()}°"

    private fun warnings(row: ExerciseReportRow): String {
        if (row.totalReps == 0) return DASH
        if (row.repsWithWarning == 0) return ctx.getString(R.string.report_none)
        val reps = ctx.resources.getQuantityString(R.plurals.report_warning_reps, row.repsWithWarning, row.repsWithWarning)
        val most = row.mostCommonWarning?.let(Exercises::warningMessageRes)?.let(ctx::getString) ?: return reps
        return "$reps: $most"
    }

    private fun name(exerciseId: String, side: Side): String {
        val name = Exercises.nameRes(exerciseId)?.let(ctx::getString) ?: CustomExercise.nameOf(exerciseId) ?: exerciseId
        if (Exercises.byId(exerciseId)?.oneSided != true) return name
        return when (side) {
            Side.LEFT -> name + " – " + ctx.getString(R.string.side_left)
            Side.RIGHT -> name + " – " + ctx.getString(R.string.side_right)
            Side.EITHER -> name
        }
    }

    private fun titleOf(trend: RomTrend, width: Float) = layout(
        name(trend.exerciseId, trend.side) + ": " + firstToLast(trend),
        bodyPaint, width,
    )

    private fun datesOf(trend: RomTrend, width: Float) = layout(
        date(trend.points.first().day) + " – " + date(trend.points.last().day) + "\n" +
            ctx.getString(R.string.report_chart_target, trend.targetAngle.roundToInt()),
        smallPaint, width,
    )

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

    private fun dateAndTime(millis: Long): String {
        val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val time = at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        return date(at.toLocalDate().toEpochDay()) + ", " + time
    }

    private fun date(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

    // ---------- Small drawing helpers ----------

    /** A section heading, moved to the next page if [keepWith] points under it would not fit here. */
    private fun heading(s: String, keepWith: Float) {
        val layout = layout(s, headingPaint, contentWidth)
        makeRoom(layout.height + 5f + keepWith)
        draw(layout)
        y += 2f
    }

    /** Draws wrapped text across the full width and moves the cursor down. */
    private fun text(s: String, paint: TextPaint) {
        val layout = layout(s, paint, contentWidth)
        if (y > TOP) makeRoom(layout.height.toFloat())
        draw(layout)
    }

    private fun draw(layout: StaticLayout) {
        canvas.withTranslation(margin, y) { layout.draw(this) }
        y += layout.height + 3f
    }

    /** A table that goes on to the next page when it has to, with its header again at the top. */
    private fun table(widths: FloatArray, header: List<Int>, rows: List<List<String>>) {
        val head = cells(header.map(ctx::getString), widths, boldBodyPaint)
        drawRow(head, widths, linePaint)
        for (row in rows) {
            val cells = cells(row, widths, bodyPaint)
            if (makeRoom(cells.maxOf { it.height } + ROW_SPACE)) drawRow(head, widths, linePaint)
            drawRow(cells, widths, lightLinePaint)
        }
    }

    private fun cells(words: List<String>, widths: FloatArray, paint: TextPaint): List<StaticLayout> =
        words.mapIndexed { i, cell -> layout(cell, paint, contentWidth * widths[i] - 8f) }

    /** One table row, as tall as its tallest cell, with a line under it. */
    private fun drawRow(cells: List<StaticLayout>, widths: FloatArray, line: Paint) {
        var x = margin
        cells.forEachIndexed { i, cell ->
            canvas.withTranslation(x, y) { cell.draw(this) }
            x += contentWidth * widths[i]
        }
        y += cells.maxOf { it.height } + 1.5f
        canvas.drawLine(margin, y, margin + contentWidth, y, line)
        y += ROW_SPACE - 1.5f
    }

    private fun layout(s: String, paint: TextPaint, width: Float): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()

    private fun textPaint(size: Float, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private companion object {
        /** Not measured. Never a zero, which would be a measurement. */
        const val DASH = "–"
        const val TOP = 32f
        const val ROW_SPACE = 4.5f      // what a table row takes besides its words
        const val SECTION_GAP = 8f
        const val CHART_HEIGHT = 40f    // the drawn line itself; the rest is measured
        const val CHART_GAP = 20f       // between two charts side by side
    }
}
