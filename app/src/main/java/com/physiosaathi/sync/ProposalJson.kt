package com.physiosaathi.sync

import com.physiosaathi.domain.DoctorProposal
import com.physiosaathi.domain.ProposalAction
import com.physiosaathi.domain.ProposalExercise
import com.physiosaathi.domain.StoredProposal
import com.physiosaathi.engine.Side
import org.json.JSONArray
import org.json.JSONObject

/**
 * A doctor's proposal as JSON, and back.
 *
 * Written out by hand like BackupJson, for the same reason: the format is a promise
 * between the doctor's phone, the server and the patient's phone, and it should change
 * only by editing this file on purpose. Reading is forgiving about what is missing or
 * unknown (an action this build does not know is dropped, not fatal), because the
 * patient's phone may be older than the doctor's; the safety rules about what may then
 * be applied live in domain/DoctorProposal.kt, not here.
 */
object ProposalJson {

    fun write(proposal: DoctorProposal): JSONObject = JSONObject()
        .put("note", proposal.note)
        .put(
            "exercises",
            JSONArray().also { array ->
                proposal.exercises.forEach { item ->
                    array.put(
                        JSONObject()
                            .put("exerciseId", item.exerciseId)
                            .put("action", item.action.name.lowercase())
                            .put("sets", item.sets)
                            .put("reps", item.reps)
                            .put("timesPerDay", item.timesPerDay)
                            .put("side", item.side.name),
                    )
                }
            },
        )

    fun read(json: JSONObject?): DoctorProposal {
        if (json == null) return DoctorProposal()
        val array = json.optJSONArray("exercises")
        return DoctorProposal(
            note = json.optString("note"),
            exercises = buildList {
                for (i in 0 until (array?.length() ?: 0)) {
                    val row = array!!.optJSONObject(i) ?: continue
                    val action = ProposalAction.entries.firstOrNull {
                        it.name.equals(row.optString("action"), ignoreCase = true)
                    } ?: continue
                    val exerciseId = row.optString("exerciseId")
                    if (exerciseId.isBlank()) continue
                    add(
                        ProposalExercise(
                            exerciseId = exerciseId,
                            action = action,
                            sets = row.optInt("sets", 1),
                            reps = row.optInt("reps", 10),
                            timesPerDay = row.optInt("timesPerDay", 1),
                            side = Side.entries.firstOrNull {
                                it.name.equals(row.optString("side"), ignoreCase = true)
                            } ?: Side.EITHER,
                        ),
                    )
                }
            },
        )
    }

    /**
     * One stored proposal from a list response. The proposal itself may be nested under
     * "proposal" (as sent) or flattened into the row; both are read, so a server that
     * stores it either way still works.
     */
    fun readStored(row: JSONObject): StoredProposal? {
        val id = when {
            row.has("id") && !row.isNull("id") -> row.optString("id").ifBlank { row.optLong("id").toString() }
            else -> return null
        }
        if (id.isBlank() || id == "0") return null
        return StoredProposal(
            id = id,
            doctorEmail = row.optString("doctorEmail").takeIf { it.isNotBlank() }
                ?: row.optString("doctor_email").takeIf { it.isNotBlank() },
            createdAtMillis = epochToMillis(
                when {
                    row.has("createdAt") -> row.optLong("createdAt")
                    row.has("created_at") -> row.optLong("created_at")
                    else -> 0L
                },
            ),
            proposal = read(row.optJSONObject("proposal") ?: row),
            status = row.optString("status", StoredProposal.STATUS_PENDING)
                .ifBlank { StoredProposal.STATUS_PENDING },
        )
    }

    fun readStoredList(json: JSONObject): List<StoredProposal> {
        val array = json.optJSONArray("proposals") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { row -> readStored(row)?.let { add(it) } }
            }
        }
    }
}
