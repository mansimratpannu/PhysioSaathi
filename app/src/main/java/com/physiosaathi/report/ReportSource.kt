package com.physiosaathi.report

import com.physiosaathi.data.HistoryRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.ReportBuilder
import com.physiosaathi.domain.ReportData
import com.physiosaathi.sync.CaregiverRepository
import com.physiosaathi.sync.PatientSnapshot
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** What has to be known before the first report can be made. */
data class ReportBasis(
    val patientName: String,
    /** The last day anything is known about. A report never goes past it. */
    val lastDay: Long,
    val lastVisit: Long?,
    val planStarts: List<Long>,
)

/** Whose records a report is made from. */
interface ReportSource {
    suspend fun basis(): ReportBasis
    suspend fun report(fromDay: Long, toDay: Long): ReportData
}

/** The records on this phone: the patient's own report. */
class OwnReportSource(private val settings: SettingsRepository, private val history: HistoryRepository) : ReportSource {

    override suspend fun basis(): ReportBasis {
        val s = settings.settings.first()
        return ReportBasis(s.patientName, todayEpochDay(), s.lastVisit?.toEpochDay(), history.planStartDays())
    }

    override suspend fun report(fromDay: Long, toDay: Long): ReportData {
        val s = settings.settings.first()
        return history.buildReport(s.patientName, s.doctorName, fromDay, toDay, todayEpochDay())
    }
}

/**
 * A linked patient's records, as their doctor's phone last fetched them (opening the patient's page
 * does that).
 *
 * They end where the patient's phone last saved them. What happened after that is not known here,
 * and counting those days would tell the doctor that nothing was done on them.
 */
class PatientReportSource(private val caregiver: CaregiverRepository, private val patientEmail: String) : ReportSource {

    private class Records(val name: String, val snapshot: PatientSnapshot, val savedAtMillis: Long, val lastDay: Long)

    override suspend fun basis(): ReportBasis = read().run {
        ReportBasis(
            patientName = name,
            lastDay = lastDay,
            lastVisit = snapshot.profile?.lastVisitEpochDay,
            planStarts = snapshot.snapshot.run { planExercises.map { it.startDay } + medicines.map { it.startDay } },
        )
    }

    override suspend fun report(fromDay: Long, toDay: Long): ReportData = read().run {
        ReportBuilder.build(name, snapshot.profile?.doctorName.orEmpty(), fromDay, toDay, lastDay, snapshot.snapshot)
            .copy(savedAtMillis = savedAtMillis)
    }

    private suspend fun read(): Records = withContext(Dispatchers.IO) {
        val patient = checkNotNull(caregiver.cachedPatients().firstOrNull { it.email == patientEmail }) { "not linked" }
        val (snapshot, fetchedAt) = checkNotNull(caregiver.cachedSnapshot(patient)) { "no saved records" }
        val savedAt = snapshot.backupUpdatedAtMillis ?: fetchedAt
        Records(
            name = snapshot.profile?.patientName?.takeIf { it.isNotBlank() } ?: patient.name ?: patient.email,
            snapshot = snapshot,
            savedAtMillis = savedAt,
            lastDay = minOf(Instant.ofEpochMilli(savedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay(), todayEpochDay()),
        )
    }
}
