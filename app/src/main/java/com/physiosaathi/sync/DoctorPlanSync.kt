package com.physiosaathi.sync

import com.physiosaathi.data.PlanRepository
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanChanges
import com.physiosaathi.domain.PlanNews
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Exercises
import com.physiosaathi.util.todayEpochDay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The doctor's latest plan as this phone last saw it, or null if there never was one. */
val SettingsRepository.storedDoctorPlan: Flow<StoredPlan?>
    get() = doctorPlan.map(PlanJson::readStored).distinctUntilChanged()

/**
 * Fetches the doctor's plan and puts it to use on this phone.
 *
 * There are no push messages (that would need a server of our own), so it looks: when the app
 * opens, each time Home comes back into view, and every couple of hours in between. Looking is
 * harmless, because the plan is compared with what is here and only differences are written.
 * With no connection, or nobody logged in, nothing changes and the plan on the phone goes on.
 */
class DoctorPlanSync(
    private val caregiver: CaregiverRepository,
    private val plan: PlanRepository,
    private val settings: SettingsRepository,
    private val today: () -> Long = ::todayEpochDay,
    private val now: () -> Long = System::currentTimeMillis,
    /** Called when a new version has just changed something, to tell the patient. */
    private val onNews: suspend (StoredPlan) -> Unit = {},
) {
    private val onlyOne = Mutex()

    /** What it changed, until the patient has looked. */
    val news: Flow<PlanNews?> = settings.planNews.map(PlanJson::readNews).distinctUntilChanged()

    suspend fun newsSeen() = settings.setPlanNews(null)

    /** For the half-hourly alarm: looks only if it is a while since the last time. */
    suspend fun checkIfDue() {
        val last = settings.planCheckedAt() ?: 0L
        if (now() - last !in 0 until CHECK_EVERY_MILLIS) check()
    }

    suspend fun check(): Unit = onlyOne.withLock {
        // First, and with or without a connection: there is no screen left to do one on.
        plan.endDeleted(today())
        val result = caregiver.doctorPlan()
        if (result !is CaregiverResult.Ok) return
        settings.setPlanCheckedAt(now())
        val stored = result.value ?: return
        // A plan this build cannot read is not used, and not confirmed either: the doctor goes
        // on seeing that it has not arrived. The one already here stays in force.
        val wanted = stored.plan ?: return

        withContext(NonCancellable) { use(stored, wanted) }
        if (!stored.isReceived) caregiver.confirmPlan(stored.rev)
    }

    /** In one go: a plan put to use without the patient being told would be the worst of both. */
    private suspend fun use(stored: StoredPlan, wanted: DoctorPlan) {
        val before = PlanJson.readStored(settings.currentDoctorPlan())
        val changes = plan.follow(wanted, today(), KNOWN_EXERCISES)
        val saved = stored.copy(receivedRev = stored.rev)
        if (before != saved) settings.setDoctorPlan(PlanJson.writeStored(saved))

        // Only a version not seen here before is news. Fetching the same one again after a
        // restore may put rows right, and that is nothing the doctor has just done.
        val isNew = before?.rev != stored.rev
        if (isNew && (!changes.isEmpty || before?.plan?.note.orEmpty() != wanted.note)) {
            val unread = PlanJson.readNews(settings.currentPlanNews()) ?: PlanNews()
            settings.setPlanNews(PlanJson.writeNews(unread.then(PlanNews.from(changes))))
            onNews(stored)
        }
    }

    companion object {
        const val CHECK_EVERY_MILLIS = 2L * 60 * 60 * 1000
        val KNOWN_EXERCISES: Set<String> = Exercises.KNOWN.map { it.id }.toSet()

        fun unknownIn(stored: StoredPlan?): Int =
            stored?.plan?.let { PlanChanges.unknownExercises(it, KNOWN_EXERCISES).size } ?: 0
    }
}
