package com.physiosaathi.sync

import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.data.db.Converters
import com.physiosaathi.data.db.DayStepsEntity
import com.physiosaathi.data.db.DoseLogEntity
import com.physiosaathi.data.db.MedicineEntity
import com.physiosaathi.data.db.PlanExerciseEntity
import com.physiosaathi.data.db.SessionEntity
import com.physiosaathi.data.db.WalkEntity
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.domain.Gait
import com.physiosaathi.domain.StrideSource
import com.physiosaathi.engine.Side
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns a snapshot into JSON and back.
 *
 * Written out by hand rather than generated. The format is a promise to every phone that has
 * ever uploaded a backup: a field renamed by a refactoring somewhere else in the app must not
 * silently change what a year-old backup means. Writing it here makes that promise visible,
 * and breaking it requires editing this file on purpose.
 *
 * Enums are stored by NAME, and an unknown name falls back rather than throwing. A backup made
 * by a newer version that added an activity type should restore everything else it can, not
 * refuse the lot over one row.
 */
object BackupJson {

    fun write(snapshot: BackupSnapshot, updatedAtMillis: Long): JSONObject = JSONObject().apply {
        put(Backup.Keys.FORMAT_VERSION, Backup.FORMAT)
        put(Backup.Keys.UPDATED_AT, updatedAtMillis)
        put(Backup.Keys.PLAN, array(snapshot.planExercises) { it.toJson() })
        put(Backup.Keys.MEDICINES, array(snapshot.medicines) { it.toJson() })
        put(Backup.Keys.SESSIONS, array(snapshot.sessions) { it.toJson() })
        put(Backup.Keys.DOSES, array(snapshot.doseLogs) { it.toJson() })
        put(Backup.Keys.WALKS, array(snapshot.walks) { it.toJson() })
        put(Backup.Keys.DAY_STEPS, array(snapshot.daySteps) { it.toJson() })
    }

    /** Null when the backup was written by a version of the app that this one cannot read. */
    fun read(json: JSONObject): BackupSnapshot? {
        if (json.optInt(Backup.Keys.FORMAT_VERSION, 0) > Backup.FORMAT) return null
        return BackupSnapshot(
            planExercises = list(json, Backup.Keys.PLAN) { toPlanExercise() },
            medicines = list(json, Backup.Keys.MEDICINES) { toMedicine() },
            sessions = list(json, Backup.Keys.SESSIONS) { toSession() },
            doseLogs = list(json, Backup.Keys.DOSES) { toDoseLog() },
            walks = list(json, Backup.Keys.WALKS) { toWalk() },
            daySteps = list(json, Backup.Keys.DAY_STEPS) { toDaySteps() },
        )
    }

    // ----- rows ---------------------------------------------------------------------------

    private fun PlanExerciseEntity.toJson() = JSONObject()
        .put("id", id).put("exerciseId", exerciseId).put("side", side.name)
        .put("sets", sets).put("repsPerSet", repsPerSet).put("timesPerDay", timesPerDay)
        .put("startDay", startDay).putOrNull("endDay", endDay)

    private fun JSONObject.toPlanExercise() = PlanExerciseEntity(
        id = getLong("id"),
        exerciseId = getString("exerciseId"),
        side = enum(getString("side"), Side.EITHER),
        sets = getInt("sets"),
        repsPerSet = getInt("repsPerSet"),
        timesPerDay = getInt("timesPerDay"),
        startDay = getLong("startDay"),
        endDay = longOrNull("endDay"),
    )

    private fun MedicineEntity.toJson() = JSONObject()
        .put("id", id).put("name", name).put("dose", dose).put("timesOfDay", Converters().intListToText(timesOfDay))
        .put("startDay", startDay).putOrNull("endDay", endDay)

    private fun JSONObject.toMedicine() = MedicineEntity(
        id = getLong("id"),
        name = getString("name"),
        dose = getString("dose"),
        timesOfDay = Converters().textToIntList(getString("timesOfDay")),
        startDay = getLong("startDay"),
        endDay = longOrNull("endDay"),
    )

    private fun SessionEntity.toJson() = JSONObject()
        .put("id", id).putOrNull("planExerciseId", planExerciseId)
        .put("exerciseId", exerciseId).put("side", side.name).put("day", day)
        .put("startedAtMillis", startedAtMillis).put("durationMs", durationMs)
        .put("targetReps", targetReps).put("reps", reps).put("repsWithWarning", repsWithWarning)
        .put("warningCounts", Converters().countsToText(warningCounts)).put("stoppedForPain", stoppedForPain)
        .putOrNull("bestAngle", bestAngle).putOrNull("painLevel", painLevel)

    private fun JSONObject.toSession() = SessionEntity(
        id = getLong("id"),
        planExerciseId = longOrNull("planExerciseId"),
        exerciseId = getString("exerciseId"),
        side = enum(getString("side"), Side.EITHER),
        day = getLong("day"),
        startedAtMillis = getLong("startedAtMillis"),
        durationMs = getLong("durationMs"),
        targetReps = getInt("targetReps"),
        reps = getInt("reps"),
        repsWithWarning = getInt("repsWithWarning"),
        warningCounts = Converters().textToCounts(getString("warningCounts")),
        stoppedForPain = getBoolean("stoppedForPain"),
        bestAngle = if (isNull("bestAngle")) null else getDouble("bestAngle").toFloat(),
        painLevel = if (isNull("painLevel")) null else getInt("painLevel"),
    )

    private fun DoseLogEntity.toJson() = JSONObject()
        .put("id", id).put("medicineId", medicineId).put("day", day)
        .put("timeOfDay", timeOfDay).put("takenAtMillis", takenAtMillis)

    private fun JSONObject.toDoseLog() = DoseLogEntity(
        id = getLong("id"),
        medicineId = getLong("medicineId"),
        day = getLong("day"),
        timeOfDay = getInt("timeOfDay"),
        takenAtMillis = getLong("takenAtMillis"),
    )

    private fun WalkEntity.toJson() = JSONObject()
        .put("id", id).put("day", day).put("startedAtMillis", startedAtMillis)
        .put("durationMs", durationMs).put("steps", steps).put("metres", metres)
        .putOrNull("kilocalories", kilocalories).put("activity", activity.name)
        .put("gait", gait.name).put("strideCm", strideCm.toDouble())
        .put("strideSource", strideSource.name)

    private fun JSONObject.toWalk() = WalkEntity(
        id = getLong("id"),
        day = getLong("day"),
        startedAtMillis = getLong("startedAtMillis"),
        durationMs = getLong("durationMs"),
        steps = getInt("steps"),
        metres = getInt("metres"),
        kilocalories = if (isNull("kilocalories")) null else getInt("kilocalories"),
        activity = enum(optString("activity"), ActivityType.WALK),
        gait = enum(getString("gait"), Gait.WALK),
        strideCm = getDouble("strideCm").toFloat(),
        strideSource = enum(getString("strideSource"), StrideSource.HEIGHT),
    )

    private fun DayStepsEntity.toJson() = JSONObject().put("day", day).put("steps", steps)

    private fun JSONObject.toDaySteps() = DayStepsEntity(day = getLong("day"), steps = getInt("steps"))

    // ----- helpers ------------------------------------------------------------------------

    private fun <T> array(rows: List<T>, write: (T) -> JSONObject) =
        JSONArray().also { array -> rows.forEach { array.put(write(it)) } }

    private fun <T> list(json: JSONObject, key: String, read: JSONObject.() -> T): List<T> {
        val array = json.optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                // One unreadable row does not cost somebody the rest of their history.
                runCatching { array.getJSONObject(i).read() }.getOrNull()?.let { add(it) }
            }
        }
    }

    private fun JSONObject.putOrNull(key: String, value: Any?): JSONObject =
        if (value == null) put(key, JSONObject.NULL) else put(key, value)

    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)

    private inline fun <reified E : Enum<E>> enum(name: String, fallback: E): E =
        runCatching { enumValueOf<E>(name) }.getOrDefault(fallback)
}
