package com.physiosaathi.sync

import com.physiosaathi.domain.DoctorPlan
import com.physiosaathi.domain.PlanExercise
import com.physiosaathi.domain.PlanMedicine
import com.physiosaathi.domain.PlanNews
import com.physiosaathi.domain.StoredPlan
import com.physiosaathi.engine.Side
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * A doctor's plan as JSON, and back.
 *
 * Written out by hand like BackupJson, because the format is a promise between two phones.
 * Reading is strict on purpose: a plan takes the place of the one before it, so a medicine
 * skipped because its line made no sense would be a medicine stopped. Anything that does not
 * add up makes the whole plan unreadable, and an unreadable plan changes nothing.
 */
object PlanJson {

    fun write(plan: DoctorPlan): String = JSONObject()
        .put("note", plan.note)
        .put(
            "exercises",
            JSONArray(
                plan.exercises.map {
                    JSONObject()
                        .put("exerciseId", it.exerciseId)
                        .put("side", it.side.name)
                        .put("sets", it.sets)
                        .put("reps", it.reps)
                        .put("timesPerDay", it.timesPerDay)
                        // Left out, not null, when there is none: put() drops a null value.
                        .put("holdSeconds", it.holdSeconds)
                },
            ),
        )
        .put(
            "medicines",
            JSONArray(
                plan.medicines.map {
                    JSONObject().put("name", it.name).put("dose", it.dose).put("times", JSONArray(it.times))
                },
            ),
        )
        .toString()

    /**
     * The plan, or null if any part of it is missing, unknown or out of range.
     *
     * An exercise the app has deleted is left out, on both phones: the patient's must not ask for
     * an update that will never bring it back, and the doctor's must not send it again.
     */
    fun read(text: String): DoctorPlan? = try {
        val json = JSONObject(text)
        DoctorPlan(
            note = json.getString("note"),
            exercises = json.getJSONArray("exercises").objects().map {
                PlanExercise(
                    exerciseId = it.getString("exerciseId"),
                    side = Side.valueOf(it.getString("side")),
                    sets = it.getInt("sets"),
                    reps = it.getInt("reps"),
                    timesPerDay = it.getInt("timesPerDay"),
                    // Not there in a plan from an older app, nor for most exercises.
                    holdSeconds = if (it.has("holdSeconds")) it.getInt("holdSeconds") else null,
                )
            },
            medicines = json.getJSONArray("medicines").objects().map {
                val times = it.getJSONArray("times")
                PlanMedicine(
                    name = it.getString("name"),
                    dose = it.getString("dose"),
                    times = (0 until times.length()).map(times::getInt),
                )
            },
        ).takeIf { it.problem() == null }?.withoutDeleted()
    } catch (e: JSONException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

    // ----- the copy the patient's phone keeps, to show with no connection ---------------------

    fun writeStored(stored: StoredPlan): String = JSONObject()
        .put("rev", stored.rev)
        .put("plan", stored.plan?.let(::write) ?: JSONObject.NULL)
        .put("doctorName", stored.doctorName)
        .put("updatedAt", stored.updatedAtMillis)
        .put("receivedRev", stored.receivedRev)
        .toString()

    fun readStored(text: String?): StoredPlan? = text?.let {
        runCatching {
            val json = JSONObject(it)
            StoredPlan(
                rev = json.getInt("rev"),
                plan = if (json.isNull("plan")) null else read(json.getString("plan")),
                doctorName = json.optString("doctorName"),
                updatedAtMillis = json.optLong("updatedAt"),
                receivedRev = json.optInt("receivedRev"),
            )
        }.getOrNull()
    }

    private val newsFields = listOf<Pair<String, (PlanNews) -> List<String>>>(
        "addedExercises" to PlanNews::addedExercises,
        "changedExercises" to PlanNews::changedExercises,
        "stoppedExercises" to PlanNews::stoppedExercises,
        "addedMedicines" to PlanNews::addedMedicines,
        "changedMedicines" to PlanNews::changedMedicines,
        "stoppedMedicines" to PlanNews::stoppedMedicines,
    )

    fun writeNews(news: PlanNews): String = JSONObject().also { json ->
        newsFields.forEach { (name, of) -> json.put(name, JSONArray(of(news))) }
    }.toString()

    fun readNews(text: String?): PlanNews? = text?.let {
        runCatching {
            val json = JSONObject(it)
            val lists = newsFields.map { (name, _) ->
                val array = json.optJSONArray(name) ?: JSONArray()
                (0 until array.length()).map(array::getString)
            }
            PlanNews(lists[0], lists[1], lists[2], lists[3], lists[4], lists[5])
        }.getOrNull()
    }
}
