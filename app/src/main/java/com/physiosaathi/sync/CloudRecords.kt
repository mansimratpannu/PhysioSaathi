package com.physiosaathi.sync

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate

/**
 * How a patient's records are laid out in Firestore, under `users/{uid}/records`:
 *
 *   profile          who they are and what the app knows about their body
 *   plan             their exercises and medicines
 *   day_2026-12-22   everything that happened that day: sessions, doses, walks, steps, weight
 *
 * One document per day rather than one per row, because reads and writes are what Firestore
 * counts. A finished session rewrites one small document, and a year of history is 365 reads
 * for a new phone rather than several thousand.
 *
 * Pure JSON in and out, so the layout can be tested without a phone or a network.
 */
object CloudRecords {

    /** Written in the backup's meta document, so a reader knows which layout it is looking at. */
    const val ENCODING = "records-v1"

    const val PROFILE_ID = "profile"
    const val PLAN_ID = "plan"
    private const val DAY_PREFIX = "day_"

    /** The parts of a snapshot whose rows each belong to one day. */
    private val DAILY = listOf(
        Backup.Keys.SESSIONS,
        Backup.Keys.DOSES,
        Backup.Keys.WALKS,
        Backup.Keys.DAY_STEPS,
        Backup.Keys.WEIGHTS,
    )

    /** Splits a [BackupJson] snapshot into the documents it is stored as, by document id. */
    fun split(snapshot: JSONObject): Map<String, JSONObject> {
        val documents = linkedMapOf<String, JSONObject>()
        snapshot.optJSONObject(Backup.Keys.PROFILE)?.let { documents[PROFILE_ID] = it }
        documents[PLAN_ID] = JSONObject()
            .put(Backup.Keys.PLAN, snapshot.optJSONArray(Backup.Keys.PLAN) ?: JSONArray())
            .put(Backup.Keys.MEDICINES, snapshot.optJSONArray(Backup.Keys.MEDICINES) ?: JSONArray())
        for (key in DAILY) {
            val rows = snapshot.optJSONArray(key) ?: continue
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val date = LocalDate.ofEpochDay(row.getLong("day")).toString()
                val document = documents.getOrPut(DAY_PREFIX + date) { JSONObject().put("date", date) }
                val list = document.optJSONArray(key) ?: JSONArray().also { document.put(key, it) }
                list.put(row)
            }
        }
        return documents
    }

    /** Puts the documents back together as the snapshot [BackupJson] reads. */
    fun join(documents: Map<String, JSONObject>, formatVersion: Int, updatedAtMillis: Long): JSONObject {
        val snapshot = JSONObject()
            .put(Backup.Keys.FORMAT_VERSION, formatVersion)
            .put(Backup.Keys.UPDATED_AT, updatedAtMillis)
        documents[PROFILE_ID]?.let { snapshot.put(Backup.Keys.PROFILE, it) }
        val plan = documents[PLAN_ID]
        for (key in listOf(Backup.Keys.PLAN, Backup.Keys.MEDICINES)) {
            snapshot.put(key, plan?.optJSONArray(key) ?: JSONArray())
        }
        // ISO dates sort in calendar order, so the history comes back oldest first.
        val days = documents.keys.filter { it.startsWith(DAY_PREFIX) }.sorted()
        for (key in DAILY) {
            val all = JSONArray()
            for (day in days) {
                val rows = documents.getValue(day).optJSONArray(key) ?: continue
                for (i in 0 until rows.length()) all.put(rows.getJSONObject(i))
            }
            snapshot.put(key, all)
        }
        return snapshot
    }

    /** A short fingerprint of each document, so an upload sends only the ones that changed. */
    fun hashes(documents: Map<String, JSONObject>): Map<String, String> =
        documents.mapValues { (_, json) -> hash(json.toString()) }

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }

    // ----- JSON <-> the plain maps Firestore stores ------------------------------------------

    fun toFirestore(json: JSONObject): Map<String, Any?> =
        json.keys().asSequence().associateWith { toPlain(json.get(it)) }

    fun fromFirestore(data: Map<String, Any?>): JSONObject =
        JSONObject().also { json -> data.forEach { (key, value) -> json.put(key, toJson(value)) } }

    private fun toPlain(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> toFirestore(value)
        is JSONArray -> (0 until value.length()).map { toPlain(value.get(it)) }
        is Float -> value.toDouble()
        else -> value
    }

    private fun toJson(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { json -> value.forEach { (k, v) -> json.put(k.toString(), toJson(v)) } }
        is List<*> -> JSONArray().also { array -> value.forEach { array.put(toJson(it)) } }
        else -> value
    }
}
