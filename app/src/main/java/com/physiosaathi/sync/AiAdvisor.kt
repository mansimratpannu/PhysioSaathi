package com.physiosaathi.sync

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.generationConfig
import com.physiosaathi.BuildConfig
import com.physiosaathi.domain.Advice
import com.physiosaathi.domain.AdviceSource
import com.physiosaathi.domain.AdvisorSignals
import com.physiosaathi.domain.AiRecommendations
import com.physiosaathi.domain.PatientProfile
import java.io.File

/** One AI round trip. Faked in tests; the real one is [FirebaseAiAdvisor]. */
fun interface AiModel {
    suspend fun generate(prompt: String): String?
}

/**
 * Optional AI recommendations via Firebase AI Logic (Gemini Developer API,
 * Spark free tier). No API key in the app: Firebase identifies the project.
 *
 * Only ever called from an explicit patient tap after a consent dialog.
 * Any failure — not configured, AI Logic not enabled in the console, quota
 * exhausted, offline, invalid reply — returns the on-device advice with an
 * honest source label. The AI can never widen what the on-device gate allows
 * (see [AiRecommendations]).
 */
class AiAdvisorRepository(
    private val model: AiModel,
    private val cacheFile: File?,
    private val todayEpochDay: () -> Long,
) {
    data class Result(val advice: Advice, val source: AdviceSource)

    suspend fun recommend(
        profile: PatientProfile,
        signals: AdvisorSignals,
        gate: Advice,
        languageTag: String,
    ): Result {
        val key = AiRecommendations.cacheKey(profile, signals, languageTag, todayEpochDay())
        readCache(key)?.let { cached ->
            AiRecommendations.parse(cached, gate, signals.plannedExerciseIds)?.let { picks ->
                return Result(AiRecommendations.merge(gate, picks), AdviceSource.AI_CACHED)
            }
        }
        val raw = runCatching {
            model.generate(AiRecommendations.prompt(profile, signals, gate, languageTag))
        }.getOrNull()
        val picks = AiRecommendations.parse(raw, gate, signals.plannedExerciseIds)
            ?: return Result(gate, AdviceSource.AI_UNAVAILABLE_FALLBACK)
        writeCache(key, AiRecommendations.encodePicks(picks))
        return Result(AiRecommendations.merge(gate, picks), AdviceSource.AI)
    }

    private fun readCache(key: String): String? = runCatching {
        val file = cacheFile ?: return null
        if (!file.exists()) return null
        val lines = file.readText().split("\n", limit = 2)
        if (lines.size == 2 && lines[0] == key) lines[1] else null
    }.getOrNull()

    private fun writeCache(key: String, payload: String) {
        runCatching { cacheFile?.writeText("$key\n$payload") }
    }

    companion object {
        /** Flash-Lite: the free tier's 500-requests/day model (Flash is 20/day). */
        const val MODEL = "gemini-3.5-flash-lite"

        fun create(context: Context, todayEpochDay: () -> Long): AiAdvisorRepository {
            val model = AiModel { prompt ->
                if (!BuildConfig.FIREBASE_CONFIGURED) return@AiModel null
                val generative = Firebase.ai(backend = GenerativeBackend.googleAI())
                    .generativeModel(
                        modelName = MODEL,
                        generationConfig = generationConfig {
                            responseMimeType = "application/json"
                            temperature = 0.2f
                            maxOutputTokens = 1024
                        },
                    )
                generative.generateContent(prompt).text
            }
            return AiAdvisorRepository(
                model = model,
                cacheFile = File(context.filesDir, "ai-advice-cache.txt"),
                todayEpochDay = todayEpochDay,
            )
        }
    }
}
