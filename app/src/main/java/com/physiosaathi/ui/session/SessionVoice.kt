package com.physiosaathi.ui.session

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale

/** How the spoken coaching is doing. The screen only ever needs to know whether it is [READY]. */
enum class VoiceStatus {
    /** Turned off in Settings. */
    OFF,

    /** Waiting for the phone's speech engine to start. */
    STARTING,

    /** Speaking. */
    READY,

    /** This phone has no speech engine, or none for any language we can write sentences in. */
    NO_VOICE,
}

/**
 * Spoken coaching during an exercise session: the repetition count, the form corrections and
 * the set announcements, said out loud.
 *
 * WHY: the patient props the phone two or three metres away and, for a knee exercise, stands
 * SIDEWAYS to it. From there the screen cannot be read at all — which is exactly when the app
 * has something to say ("Keep your back straighter"). A beep can only mean "something
 * happened"; a voice can say what. Many of our patients are also elderly or read little, so
 * for them speech is not a convenience but the only channel that works.
 *
 * It uses the speech engine already on the phone (`android.speech.tts`), so the app ships no
 * recordings, needs no internet and stays the same size. Nothing is sent anywhere: the text
 * goes to the phone's own engine.
 *
 * [strings] is the Context the sentences are read from. It is NOT always the app's own
 * Context: if the app is in Punjabi and the phone only has an English voice, an English voice
 * reading Punjabi words is unintelligible, so we fall back to English *text* as well. See
 * [rememberSessionVoice].
 */
class SessionVoice(
    private val tts: TextToSpeech?,
    val status: VoiceStatus,
    val strings: Context,
) {
    private var lastWarning: String? = null
    private var lastWarningAtMs = 0L
    private var muteCountsUntilMs = 0L

    val ready: Boolean get() = status == VoiceStatus.READY && tts != null

    /**
     * Says a repetition number ("one", "two", …) in the voice's own language.
     *
     * Counting is flushed rather than queued: a patient who speeds up should hear where they
     * are NOW, not work through a backlog of old numbers.
     */
    fun count(repInSet: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
        if (nowMs < muteCountsUntilMs) return      // a correction is being spoken; it matters more
        speak(repInSet.toString(), flush = true)
    }

    /** A sentence that must be heard in full: the set finished, the rest, "well done". */
    fun announce(@StringRes res: Int, vararg args: Any) {
        speak(runCatching { strings.getString(res, *args) }.getOrNull() ?: return, flush = true)
    }

    /**
     * A form correction.
     *
     * Said at most once every [WARNING_GAP_MS] while it is the same problem: the engine reports
     * a warning on every frame it persists, and a voice repeating "Keep your back straighter"
     * fifteen times a second would make the app unusable. Counting is held back briefly
     * afterwards so the correction is not cut off mid-word by the next repetition.
     */
    fun warn(@StringRes res: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
        val text = runCatching { strings.getString(res) }.getOrNull() ?: return
        if (text == lastWarning && nowMs - lastWarningAtMs < WARNING_GAP_MS) return
        lastWarning = text
        lastWarningAtMs = nowMs
        muteCountsUntilMs = nowMs + CORRECTION_MS
        speak(text, flush = true)
    }

    /** Reads out a block of text, e.g. the steps of the exercise on the instructions page. */
    fun read(text: String) = speak(text, flush = true)

    /** Stops talking at once (leaving the screen, or the patient pressing stop). */
    fun silence() {
        lastWarning = null
        muteCountsUntilMs = 0L
        runCatching { tts?.stop() }
    }

    private fun speak(text: String, flush: Boolean) {
        val engine = tts ?: return
        if (status != VoiceStatus.READY || text.isBlank()) return
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        try {
            engine.speak(text, mode, null, null)
        } catch (e: RuntimeException) {
            // A phone whose speech engine dies mid-session is not worth an error screen:
            // the beeps and the on-screen banner are still there.
            Log.w(TAG, "Could not speak", e)
        }
    }

    companion object {
        private const val TAG = "SessionVoice"

        /** Don't repeat the same correction more often than this. */
        const val WARNING_GAP_MS = 5_000L

        /** Roughly how long a correction takes to say. */
        const val CORRECTION_MS = 1_800L
    }
}

/**
 * Starts the phone's speech engine while the session screen is open and shuts it down on the
 * way out (an engine left running holds the audio hardware).
 *
 * Language: the app's own language first, then the same language without a country, then
 * English. Whichever one the phone can actually pronounce decides which language the
 * sentences are written in, so voice and words always match.
 */
@Composable
fun rememberSessionVoice(enabled: Boolean): SessionVoice {
    val context = LocalContext.current
    val appConfiguration = LocalConfiguration.current
    val appLocale = appConfiguration.locales[0]

    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var status by remember { mutableStateOf(VoiceStatus.OFF) }
    var spokenLocale by remember { mutableStateOf<Locale?>(null) }

    DisposableEffect(enabled, appLocale) {
        if (!enabled) {
            status = VoiceStatus.OFF
            spokenLocale = null
            engine = null
            onDispose { }
        } else {
            status = VoiceStatus.STARTING
            // The engine answers on a background thread, so every result is posted to the main
            // thread before it touches Compose state.
            val main = ContextCompat.getMainExecutor(context)
            var tts: TextToSpeech? = null
            tts = TextToSpeech(context.applicationContext) { result ->
                val started = tts
                main.execute {
                    if (result != TextToSpeech.SUCCESS || started == null) {
                        Log.w("SessionVoice", "No speech engine on this phone (result $result)")
                        status = VoiceStatus.NO_VOICE
                        return@execute
                    }
                    val usable = firstUsableLocale(started, appLocale)
                    if (usable == null) {
                        status = VoiceStatus.NO_VOICE
                        return@execute
                    }
                    started.language = usable
                    // A little slower than normal speech: these are instructions, often to an
                    // older patient, in a language the voice may read stiffly.
                    started.setSpeechRate(0.9f)
                    spokenLocale = usable
                    engine = started
                    status = VoiceStatus.READY
                }
            }
            onDispose {
                engine = null
                status = VoiceStatus.OFF
                runCatching { tts?.stop(); tts?.shutdown() }
            }
        }
    }

    // Sentences come from the language the voice can pronounce, which is usually — but not
    // always — the app's own language.
    val strings = remember(spokenLocale, context, appConfiguration) {
        val locale = spokenLocale
        if (locale == null || locale.language == appLocale.language) {
            context
        } else {
            // Read from LocalConfiguration, not context.resources: this way the sentences
            // follow the user switching the phone's language without a restart.
            context.createConfigurationContext(
                Configuration(appConfiguration).apply { setLocale(locale) },
            )
        }
    }
    return remember(engine, status, strings) { SessionVoice(engine, status, strings) }
}

/**
 * The first of (app language, app language without a country, English) that this phone can
 * actually speak, or null if it can speak none of them.
 *
 * Punjabi voices in particular are missing from many phones, so this fallback is the
 * difference between "the app talks" and "the app is silent" for a lot of our users.
 */
private fun firstUsableLocale(tts: TextToSpeech, appLocale: Locale): Locale? {
    val candidates = listOf(appLocale, Locale.forLanguageTag(appLocale.language), Locale.ENGLISH)
    return candidates.distinct().firstOrNull { locale ->
        val result = runCatching { tts.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        result >= TextToSpeech.LANG_AVAILABLE
    }
}
