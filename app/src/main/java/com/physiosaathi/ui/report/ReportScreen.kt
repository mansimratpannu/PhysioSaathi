package com.physiosaathi.ui.report

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.physiosaathi.R
import com.physiosaathi.domain.DoneOf
import com.physiosaathi.domain.ExerciseReportRow
import com.physiosaathi.domain.PeriodChoice
import com.physiosaathi.domain.ReportData
import com.physiosaathi.domain.ReportPeriod
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.ui.caregiver.LoadingState
import com.physiosaathi.ui.caregiver.exerciseName
import com.physiosaathi.ui.components.BottomActions
import com.physiosaathi.ui.components.ChoicePill
import com.physiosaathi.ui.components.DateField
import com.physiosaathi.ui.components.IconBadge
import com.physiosaathi.ui.components.Panel
import com.physiosaathi.ui.components.PhysioTopBar
import com.physiosaathi.ui.components.ProgressBar
import com.physiosaathi.ui.components.ScreenColumn
import com.physiosaathi.ui.components.SectionHeading
import com.physiosaathi.ui.components.WarningCard
import com.physiosaathi.ui.components.formatDate
import com.physiosaathi.ui.session.sideLabel
import com.physiosaathi.ui.theme.PanelTone
import com.physiosaathi.util.todayEpochDay
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlin.math.roundToInt

/**
 * Report: choose the days, read what it says, see the pages themselves, and send them.
 *
 * One screen for two people. A patient makes it to give to their doctor; a doctor makes the same one
 * about a patient, when [patientEmail] says which, without waiting to be sent it.
 */
@Composable
fun ReportScreen(
    onBack: () -> Unit,
    patientEmail: String? = null,
    viewModel: ReportViewModel = viewModel(
        factory = if (patientEmail == null) ReportViewModel.Factory else ReportViewModel.factory(patientEmail),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val forDoctor = patientEmail != null
    val chooserTitle = stringResource(if (forDoctor) R.string.report_share else R.string.report_share_title)
    ReportContent(
        state = state,
        forDoctor = forDoctor,
        onBack = onBack,
        onChoose = viewModel::choose,
        onOther = viewModel::chooseOther,
        onDates = viewModel::setDates,
        onTryAgain = viewModel::tryAgain,
        onShare = { state.report?.let { ReportFiles.share(context, it.file, chooserTitle) } },
    )
}

@Composable
internal fun ReportContent(
    state: ReportUiState,
    onBack: () -> Unit,
    onChoose: (PeriodChoice) -> Unit,
    onOther: () -> Unit,
    onDates: (Long, Long) -> Unit,
    onTryAgain: () -> Unit,
    onShare: () -> Unit,
    forDoctor: Boolean = false,
) {
    val report = state.report
    // A doctor has several patients, so the bar says whose figures these are.
    val title = when {
        !forDoctor -> stringResource(R.string.nav_report)
        state.patientName.isEmpty() -> stringResource(R.string.doctor_report)
        else -> stringResource(R.string.doctor_report_of, state.patientName)
    }
    Scaffold(
        topBar = { PhysioTopBar(title, onBack = onBack) },
        bottomBar = { ShareBar(report, onShare) },
    ) { padding ->
        ScreenColumn(padding) {
            if (state.fromDay != null && state.toDay != null) {
                PeriodPanel(state, state.fromDay, state.toDay, onChoose, onOther, onDates)
            }
            report?.data?.savedAtMillis?.let { RecordsUntil(it) }
            when {
                state.error -> WarningCard(stringResource(R.string.report_error), stringResource(R.string.action_try_again), onTryAgain)
                report == null -> LoadingState(stringResource(R.string.report_creating))
                report.data.isEmpty -> NothingRecorded()
                else -> {
                    Summary(report.data, forDoctor)
                    Pages(report.pages, if (forDoctor) R.string.doctor_report_pages else R.string.report_preview)
                }
            }
        }
    }
}

// ----- which days ------------------------------------------------------------------------

@Composable
private fun PeriodPanel(
    state: ReportUiState,
    from: Long,
    to: Long,
    onChoose: (PeriodChoice) -> Unit,
    onOther: () -> Unit,
    onDates: (Long, Long) -> Unit,
) {
    Panel(spacing = 12.dp) {
        Text(stringResource(R.string.report_range), style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.choices.forEach { choice ->
                ChoicePill(
                    selected = choice.period == state.period,
                    onClick = { onChoose(choice) },
                    label = { Text(stringResource(choice.period.label)) },
                )
            }
            ChoicePill(
                selected = state.period == ReportPeriod.OTHER,
                onClick = onOther,
                label = { Text(stringResource(ReportPeriod.OTHER.label)) },
            )
        }
        val count = (to - from + 1).toInt()
        val days = pluralStringResource(R.plurals.progress_streak_days, count, count)
        if (state.period == ReportPeriod.OTHER) {
            DateField(
                stringResource(R.string.report_first_day),
                LocalDate.ofEpochDay(from),
                { picked -> picked?.let { onDates(it.toEpochDay(), to) } },
                allowed = Long.MIN_VALUE..to,
            )
            DateField(
                stringResource(R.string.report_last_day),
                LocalDate.ofEpochDay(to),
                { picked -> picked?.let { onDates(from, it.toEpochDay()) } },
                allowed = from..(state.lastDay ?: todayEpochDay()),
            )
            Text(days, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(periodText(from, to) + " · " + days, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private val ReportPeriod.label: Int
    get() = when (this) {
        ReportPeriod.SINCE_VISIT -> R.string.report_since_last_visit
        ReportPeriod.SINCE_PLAN -> R.string.report_since_plan
        ReportPeriod.WEEK -> R.string.report_last_7
        ReportPeriod.MONTH -> R.string.report_last_30
        ReportPeriod.QUARTER -> R.string.report_last_90
        ReportPeriod.OTHER -> R.string.report_other_dates
    }

@Composable
private fun periodText(from: Long, to: Long): String =
    stringResource(R.string.report_period_short, formatDate(LocalDate.ofEpochDay(from)), formatDate(LocalDate.ofEpochDay(to)))

/** A doctor reads what the patient's phone last saved. Where that ends, the report ends. */
@Composable
private fun RecordsUntil(savedAtMillis: Long) {
    val locale = LocalLocale.current.platformLocale
    Text(
        stringResource(
            R.string.doctor_report_until,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(savedAtMillis)),
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ----- what it says ----------------------------------------------------------------------

/** The same figures as at the top of the PDF, in the patient's own language and at a size they can read. */
@Composable
private fun Summary(data: ReportData, forDoctor: Boolean) {
    val sessions = data.sessions
    if (sessions != null) {
        Panel(tone = PanelTone.DEEP, spacing = 12.dp) {
            Text(stringResource(R.string.report_figure_sessions), style = MaterialTheme.typography.bodyLarge)
            Text(doneOf(sessions), style = MaterialTheme.typography.headlineSmall)
            ProgressBar(sessions.done.toFloat() / sessions.planned)
        }
    }
    Panel(spacing = 12.dp) {
        Fact(stringResource(R.string.report_figure_doses), data.doses?.let { doneOf(it) })
        HorizontalDivider()
        Fact(
            stringResource(R.string.report_figure_pain),
            data.painScoreAverage?.let { stringResource(R.string.report_out_of_ten, "%.1f".format(LocalLocale.current.platformLocale, it)) },
            data.painScoreHighest?.let { stringResource(R.string.report_pain_highest, it) },
        )
        HorizontalDivider()
        Fact(stringResource(R.string.report_figure_stops), data.painStopCount?.toString())
        HorizontalDivider()
        Fact(
            stringResource(R.string.report_figure_steps),
            data.steps?.let { "%,d".format(LocalLocale.current.platformLocale, it.perDay) },
        )
        HorizontalDivider()
        Fact(stringResource(R.string.report_figure_walks), data.walking.walks.toString())
    }
    if (data.exercises.isNotEmpty()) {
        SectionHeading(stringResource(R.string.report_exercises), trailing = stringResource(R.string.col_sessions))
        Panel(spacing = 12.dp) {
            data.exercises.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider()
                Fact(exerciseAndSide(row), stringResource(R.string.report_done_of, row.sessionsDone, row.sessionsPlanned), movement(data, row, forDoctor))
            }
        }
    }
}

/** One "label … value" line, read out as one. A dash stands for something that was not measured. */
@Composable
private fun Fact(label: String, value: String?, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
    }
}

@Composable
private fun doneOf(figure: DoneOf): String = stringResource(R.string.report_done_of, figure.done, figure.planned)

@Composable
private fun exerciseAndSide(row: ExerciseReportRow): String {
    val name = exerciseName(row.exerciseId)
    val oneSided = Exercises.byId(row.exerciseId)?.oneSided == true && row.side != Side.EITHER
    return if (oneSided) name + " · " + stringResource(sideLabel(row.side)) else name
}

/** How far the joint moved, on the first day and at its best. Null when it was never measured. */
@Composable
private fun movement(data: ReportData, row: ExerciseReportRow, forDoctor: Boolean): String? {
    val best = row.bestAngle?.roundToInt() ?: return null
    val trend = data.trendOf(row)?.takeIf { it.points.size >= 2 }
        ?: return stringResource(if (forDoctor) R.string.doctor_report_best_angle else R.string.summary_best_angle, best)
    return stringResource(R.string.progress_first_best, trend.first.roundToInt(), best)
}

/** No plan and no record on these days. */
@Composable
private fun NothingRecorded() {
    Panel(spacing = 12.dp) {
        IconBadge(R.drawable.ic_calendar)
        Text(stringResource(R.string.report_empty), style = MaterialTheme.typography.bodyLarge)
    }
}

// ----- the pages themselves --------------------------------------------------------------

@Composable
private fun Pages(pages: List<Bitmap>, @StringRes title: Int) {
    var enlarged by rememberSaveable { mutableStateOf(false) }
    SectionHeading(stringResource(title))
    Text(
        pluralStringResource(R.plurals.report_pages, pages.size, pages.size) + " · " + stringResource(R.string.report_preview_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    pages.forEachIndexed { index, page ->
        PageImage(
            page,
            stringResource(R.string.report_page_of, index + 1, pages.size),
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                .clickable(onClickLabel = stringResource(R.string.report_enlarge), role = Role.Button) { enlarged = true },
        )
    }
    if (enlarged) EnlargedPages(pages, title, onClose = { enlarged = false })
}

@Composable
private fun PageImage(page: Bitmap, description: String, modifier: Modifier) =
    Image(remember(page) { page.asImageBitmap() }, contentDescription = description, modifier = modifier, contentScale = ContentScale.FillWidth)

/** The pages at twice the width of the phone, to move around in with one finger. No pinching needed. */
@Composable
private fun EnlargedPages(pages: List<Bitmap>, @StringRes title: Int, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
            PhysioTopBar(stringResource(title), onBack = onClose)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val width = maxWidth * 2
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pages.forEachIndexed { index, page ->
                        PageImage(page, stringResource(R.string.report_page_of, index + 1, pages.size), Modifier.width(width))
                    }
                }
            }
        }
    }
}

// ----- sending it ------------------------------------------------------------------------

/** Always in reach. Off while there is no report, and for days with nothing on them, which the page itself explains. */
@Composable
private fun ShareBar(report: BuiltReport?, onShare: () -> Unit) {
    BottomActions {
        Button(
            onClick = onShare,
            enabled = report != null && !report.data.isEmpty,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.report_share), style = MaterialTheme.typography.titleMedium) }
    }
}
