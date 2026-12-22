package com.physiosaathi.domain

import com.physiosaathi.engine.Effort
import com.physiosaathi.engine.Side
import org.json.JSONObject
import java.security.MessageDigest

/**
 * The optional cloud-AI layer, kept on a short leash.
 *
 * The on-device [Recommender] is the safety gate: it decides what may be
 * suggested at all (verdicts, blockers, dose ceilings). The AI may only
 * re-rank and explain exercises the gate already allows, at doses no larger
 * than the gate's. Anything outside that — unknown exercise, blocked
 * exercise, invented dose, diagnosis language, malformed JSON — is rejected
 * here, in pure code, before it can reach the screen.
 *
 * No name, email or phone number is ever put in the prompt: age, height,
 * weight, goal, affected area, pain and progress numbers only.
 */
object AiRecommendations {

    const val MAX_PICKS = 6
    const val MAX_REASON_CHARS = 240

    /**
     * Words that turn a suggestion into a diagnosis or prescription.
     *
     * English only, which is why every pick must carry an English copy of its reason
     * ([Pick.reasonEn]) for this to read. The shown sentence is written in the
     * patient's own language, and most of this app's patients read Punjabi or Hindi:
     * matched against Gurmukhi or Devanagari text these substrings find nothing, so
     * checking only the shown sentence would leave the filter off for the very people
     * it is here to protect.
     *
     * A backstop, not a guarantee: it rests on the model rendering the same sentence
     * in both fields. The checklist's note about a native speaker reading the
     * Punjabi and Hindi strings covers this path too.
     */
    private val BANNED = listOf(
        "diagnos", "prescrib", "you have ", "you suffer", "cure", "treat your",
        "must do", "guarantee", "stop taking", "increase your medicine",
    )

    data class Pick(
        val exerciseId: String,
        val dose: Dose,
        val side: Side,
        val reason: String,
        /** The same sentence in English, read by [BANNED] and never shown. */
        val reasonEn: String,
    )

    /** Builds the prompt. [gate] is the on-device advice; blocked/planned ids are excluded. */
    fun prompt(
        profile: PatientProfile,
        signals: AdvisorSignals,
        gate: Advice,
        languageTag: String,
    ): String {
        val allowed = gate.suggestions.filter {
            it.verdict != Verdict.NOT_NOW && it.exercise.id !in signals.plannedExerciseIds
        }
        val catalogue = allowed.joinToString("\n") { s ->
            val e = s.exercise
            "- ${e.id}: area=${e.bodyPart}, effort=${e.effort}, posture=${e.posture}, " +
                "oneSided=${e.oneSided}, maxSets=${s.dose.sets}, maxReps=${s.dose.repsPerSet}, " +
                "maxTimesPerDay=${s.dose.timesPerDay}, side=${s.side}"
        }
        return """
            You help a physiotherapy companion app rank exercises it already allows.
            Reply with JSON only: {"suggestions":[{"exerciseId":"...","sets":1,"reps":8,"timesPerDay":1,"side":"LEFT|RIGHT|EITHER","reason":"...","reasonEn":"..."}]}
            Rules:
            - Choose at most $MAX_PICKS exercises, ONLY from the allowed list below. Never invent an exercise.
            - sets/reps/timesPerDay must not exceed that exercise's max values.
            - reason: one short sentence in language "$languageTag", under $MAX_REASON_CHARS characters,
              explaining why it suits this person. No diagnosis, no prescription, no promises.
            - reasonEn: that same sentence in English, always, even when "$languageTag" is English.
              A safety check reads it and nobody sees it. A suggestion without it is discarded.
            - Advanced (HIGH_ACTIVITY) exercises only if the record clearly supports them.
            Patient (no identifying details): age=${profile.ageYears ?: "unknown"},
            heightCm=${profile.heightCm ?: "unknown"}, weightKg=${profile.weightKg ?: "unknown"},
            bmi=${profile.bmi?.let { "%.1f".format(it) } ?: "unknown"}, goal=${profile.goal},
            affectedAreas=${profile.affectedAreas}, affectedSide=${profile.affectedSide},
            painAtRest=${profile.painAtRest}, stage=${profile.stage}, mobility=${profile.mobility},
            unsteady=${profile.unsteady}.
            Recent record: sessions14d=${signals.sessionsLast14}, completed14d=${signals.completedLast14},
            painStopped14d=${signals.painStoppedLast14}, adherence=${signals.adherenceRate},
            recentPainAverage0to10=${signals.recentPainAverage}, painTrend=${signals.painTrendDelta},
            averageSteps7d=${signals.averageSteps7}, weightChange30dKg=${signals.weightChange30Kg}.
            Allowed exercises:
            $catalogue
        """.trimIndent()
    }

    /**
     * Parses and validates the model's reply against the gate. Returns null
     * when nothing usable survives — the caller then shows on-device advice.
     */
    fun parse(raw: String?, gate: Advice, plannedIds: Set<String>): List<Pick>? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching {
            val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            JSONObject(raw.substring(start, end + 1))
        }.getOrNull() ?: return null
        val array = json.optJSONArray("suggestions") ?: return null
        val byId = gate.suggestions.associateBy { it.exercise.id }
        val picks = mutableListOf<Pick>()
        val seen = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            if (picks.size >= MAX_PICKS) break
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("exerciseId").trim()
            val gatePick = byId[id] ?: continue                 // unknown / custom / invented
            if (gatePick.verdict == Verdict.NOT_NOW) continue   // AI cannot override blockers
            if (id in plannedIds || !seen.add(id)) continue
            val reason = item.optString("reason").trim()
                .replace(Regex("\\s+"), " ")
                .take(MAX_REASON_CHARS)
            if (reason.isBlank()) continue
            // Fails closed: no English copy, no pick. The shown sentence is checked
            // too, in case the model answered in English in both fields.
            val reasonEn = item.optString("reasonEn").trim()
                .replace(Regex("\\s+"), " ")
                .take(MAX_REASON_CHARS)
            if (reasonEn.isBlank()) continue
            if (BANNED.any { word ->
                    reasonEn.lowercase().contains(word) || reason.lowercase().contains(word)
                }
            ) {
                continue
            }
            val sets = item.optInt("sets", gatePick.dose.sets)
            val reps = item.optInt("reps", gatePick.dose.repsPerSet)
            val times = item.optInt("timesPerDay", gatePick.dose.timesPerDay)
            if (sets < 1 || reps < 1 || times < 1) continue
            // Clamp to the gate's ceiling: the AI may suggest less, never more.
            val dose = Dose(
                sets = minOf(sets, gatePick.dose.sets).coerceIn(Recommender.MIN_SETS, Recommender.MAX_SETS),
                repsPerSet = minOf(reps, gatePick.dose.repsPerSet).coerceIn(Recommender.MIN_REPS, Recommender.MAX_REPS),
                timesPerDay = minOf(times, gatePick.dose.timesPerDay).coerceIn(Recommender.MIN_TIMES, Recommender.MAX_TIMES),
            )
            val side = if (!gatePick.exercise.oneSided) Side.EITHER else gatePick.side
            picks += Pick(id, dose, side, reason, reasonEn)
        }
        return picks.ifEmpty { null }
    }

    /**
     * Merges validated AI picks into the gate advice: AI order first, gate verdicts kept.
     *
     * The verdict is deliberately left alone. Promoting a pick to [Verdict.RECOMMENDED]
     * here would let the AI relabel, not merely re-rank: [parse] turns away NOT_NOW, but
     * OPTIONAL survives it, and OPTIONAL means the gate judged the exercise safe and
     * *not what this patient came for*. Overwriting that would put a neck exercise in
     * front of a knee patient under the app's own word "Recommended".
     */
    fun merge(gate: Advice, picks: List<Pick>): Advice {
        val byId = gate.suggestions.associateBy { it.exercise.id }
        val aiFirst = picks.mapNotNull { pick ->
            byId[pick.exerciseId]?.copy(
                dose = pick.dose,
                side = pick.side,
                aiReason = pick.reason,
            )
        }
        val rest = gate.suggestions.filter { s -> aiFirst.none { it.exercise.id == s.exercise.id } }
        return Advice(aiFirst + rest, gate.notes)
    }

    /**
     * Cache key: same patient picture on the same day reuses the answer, so
     * reopening the screen does not burn free-tier quota. Material changes
     * (profile, pain, adherence bucket, plan) change the key.
     */
    fun cacheKey(profile: PatientProfile, signals: AdvisorSignals, languageTag: String, epochDay: Long): String {
        val material = listOf(
            epochDay.toString(), languageTag,
            profile.goal.toString(), profile.ageYears.toString(),
            profile.heightCm.toString(), profile.weightKg.toString(),
            profile.affectedAreas.sorted().joinToString(","),
            profile.affectedSide.toString(), profile.painAtRest.toString(),
            profile.stage.toString(), profile.mobility.toString(), profile.unsteady.toString(),
            signals.sessionsLast14.toString(), signals.painStoppedLast14.toString(),
            ((signals.adherenceRate ?: -1f) * 10).toInt().toString(),
            ((signals.recentPainAverage ?: -1f) * 2).toInt().toString(),
            signals.plannedExerciseIds.sorted().joinToString(","),
        ).joinToString("|")
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** Serialises validated picks for the on-device cache. */
    fun encodePicks(picks: List<Pick>): String {
        val array = org.json.JSONArray()
        picks.forEach { p ->
            array.put(JSONObject().apply {
                put("exerciseId", p.exerciseId)
                put("sets", p.dose.sets); put("reps", p.dose.repsPerSet)
                put("timesPerDay", p.dose.timesPerDay); put("side", p.side.name)
                put("reason", p.reason)
                // Kept so a cached answer can be re-checked against the live gate
                // exactly as a fresh one is, rather than failing the English copy.
                put("reasonEn", p.reasonEn)
            })
        }
        return JSONObject().put("suggestions", array).toString()
    }
}

/** Where the suggestions on screen came from. Always labelled honestly. */
enum class AdviceSource { ON_DEVICE, AI, AI_CACHED, AI_UNAVAILABLE_FALLBACK }
