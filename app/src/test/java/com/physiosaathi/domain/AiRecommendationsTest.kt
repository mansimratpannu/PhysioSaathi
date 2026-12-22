package com.physiosaathi.domain

import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Effort
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import com.physiosaathi.sync.AiAdvisorRepository
import com.physiosaathi.sync.AiModel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AiRecommendationsTest {

    private val readyProfile = PatientProfile(
        goal = Goal.RECOVER, ageYears = 45, heightCm = 170, weightKg = 70f,
        affectedAreas = setOf(BodyPart.KNEE), affectedSide = Side.LEFT,
        stage = RecoveryStage.SETTLED,
    )
    private val readySignals = AdvisorSignals(
        sessionsLast14 = 20, completedLast14 = 18, adherenceRate = 0.9f,
        recentPainAverage = 1f,
    )
    private fun gate(profile: PatientProfile = readyProfile, signals: AdvisorSignals = readySignals) =
        Recommender.advise(profile, signals = signals)

    @Test fun `valid AI reply is accepted and merged first`() {
        val picks = AiRecommendations.parse(
            """{"suggestions":[{"exerciseId":"mini_squat","sets":2,"reps":8,"timesPerDay":1,"side":"EITHER","reason":"Suits your knee goal.","reasonEn":"Suits your knee goal."}]}""",
            gate(), emptySet(),
        )
        assertNotNull(picks)
        val merged = AiRecommendations.merge(gate(), picks!!)
        assertEquals("mini_squat", merged.suggestions.first().exercise.id)
        assertEquals("Suits your knee goal.", merged.suggestions.first().aiReason)
    }

    @Test fun `unknown, custom and invented exercises are rejected`() {
        val picks = AiRecommendations.parse(
            """{"suggestions":[
              {"exerciseId":"backflip","sets":1,"reps":5,"timesPerDay":1,"side":"EITHER","reason":"Fun.","reasonEn":"Fun."},
              {"exerciseId":"custom:Wall slides","sets":1,"reps":5,"timesPerDay":1,"side":"EITHER","reason":"Fun.","reasonEn":"Fun."}
            ]}""",
            gate(), emptySet(),
        )
        assertNull(picks)
    }

    @Test fun `AI cannot override a NOT_NOW blocker`() {
        // Fresh injury: high-activity and weight-bearing work are blocked.
        val fresh = readyProfile.copy(stage = RecoveryStage.FRESH, painAtRest = PainAtRest.BAD)
        val freshGate = gate(fresh, AdvisorSignals())
        assertEquals(
            Verdict.NOT_NOW,
            freshGate.suggestions.first { it.exercise.id == "step_up" }.verdict,
        )
        val picks = AiRecommendations.parse(
            """{"suggestions":[{"exerciseId":"step_up","sets":3,"reps":20,"timesPerDay":3,"side":"LEFT","reason":"Great for you.","reasonEn":"Great for you."}]}""",
            freshGate, emptySet(),
        )
        assertNull(picks)
    }

    @Test fun `dose is clamped to the on-device ceiling`() {
        val g = gate()
        val ceiling = g.suggestions.first { it.exercise.id == "mini_squat" }.dose
        val picks = AiRecommendations.parse(
            """{"suggestions":[{"exerciseId":"mini_squat","sets":99,"reps":99,"timesPerDay":99,"side":"EITHER","reason":"More is better.","reasonEn":"More is better."}]}""",
            g, emptySet(),
        )!!
        assertTrue(picks.first().dose.sets <= ceiling.sets)
        assertTrue(picks.first().dose.repsPerSet <= ceiling.repsPerSet)
        assertTrue(picks.first().dose.timesPerDay <= ceiling.timesPerDay)
    }

    @Test fun `malformed and diagnosis language are rejected`() {
        assertNull(AiRecommendations.parse("not json at all", gate(), emptySet()))
        assertNull(AiRecommendations.parse(null, gate(), emptySet()))
        assertNull(
            AiRecommendations.parse(
                """{"suggestions":[{"exerciseId":"mini_squat","sets":1,"reps":5,"timesPerDay":1,"side":"EITHER","reason":"You have arthritis, this will cure it.","reasonEn":"You have arthritis, this will cure it."}]}""",
                gate(), emptySet(),
            ),
        )
    }

    @Test fun `prompt contains no identifying details and excludes blocked exercises`() {
        val fresh = readyProfile.copy(stage = RecoveryStage.FRESH)
        val prompt = AiRecommendations.prompt(fresh, AdvisorSignals(), gate(fresh, AdvisorSignals()), "en")
        assertTrue(!prompt.contains("@"))
        assertTrue(!prompt.contains("step_up:"))
        assertTrue(prompt.contains("heel_slide:"))
    }

    @Test fun `cache key changes with day and profile but not with noise`() {
        val a = AiRecommendations.cacheKey(readyProfile, readySignals, "en", 100)
        val b = AiRecommendations.cacheKey(readyProfile, readySignals, "en", 100)
        val c = AiRecommendations.cacheKey(readyProfile, readySignals, "en", 101)
        val d = AiRecommendations.cacheKey(readyProfile.copy(weightKg = 71f), readySignals, "en", 100)
        assertEquals(a, b)
        assertTrue(a != c && a != d)
    }

    @Test fun `repository falls back honestly on failure and caches success`() = runTest {
        var calls = 0
        val failing = AiAdvisorRepository(AiModel { calls++; null }, null) { 100L }
        val fallback = failing.recommend(readyProfile, readySignals, gate(), "en")
        assertEquals(AdviceSource.AI_UNAVAILABLE_FALLBACK, fallback.source)

        val cache = java.io.File.createTempFile("ai-cache", ".txt")
        val good = AiAdvisorRepository(
            AiModel {
                calls++
                """{"suggestions":[{"exerciseId":"heel_slide","sets":1,"reps":8,"timesPerDay":2,"side":"LEFT","reason":"Gentle for your knee.","reasonEn":"Gentle for your knee."}]}"""
            },
            cache,
        ) { 100L }
        val first = good.recommend(readyProfile, readySignals, gate(), "en")
        assertEquals(AdviceSource.AI, first.source)
        val callsAfterFirst = calls
        val second = good.recommend(readyProfile, readySignals, gate(), "en")
        assertEquals(AdviceSource.AI_CACHED, second.source)
        assertEquals(callsAfterFirst, calls)
        cache.delete()
    }

    @Test fun `diagnosis language is caught in a Punjabi reply through its English copy`() {
        // The shown sentence is Gurmukhi, which no BANNED substring can match. The
        // English copy is the only thing standing between the patient and a diagnosis.
        assertNull(
            AiRecommendations.parse(
                """{"suggestions":[{"exerciseId":"mini_squat","sets":1,"reps":5,"timesPerDay":1,
                   "side":"EITHER","reason":"ਤੁਹਾਡੇ ਗੋਡੇ ਲਈ ਵਧੀਆ ਹੈ।",
                   "reasonEn":"You have arthritis and this will cure it."}]}""",
                gate(), emptySet(),
            ),
        )
    }

    @Test fun `a pick with no English reason is discarded`() {
        assertNull(
            AiRecommendations.parse(
                """{"suggestions":[{"exerciseId":"mini_squat","sets":1,"reps":5,"timesPerDay":1,
                   "side":"EITHER","reason":"ਤੁਹਾਡੇ ਗੋਡੇ ਲਈ ਵਧੀਆ ਹੈ।"}]}""",
                gate(), emptySet(),
            ),
        )
    }

    @Test fun `merge re-ranks without relabelling an OPTIONAL exercise`() {
        val g = gate()
        val optional = g.suggestions.first { it.verdict == Verdict.OPTIONAL }
        val picks = AiRecommendations.parse(
            """{"suggestions":[{"exerciseId":"${optional.exercise.id}","sets":1,"reps":5,
               "timesPerDay":1,"side":"EITHER","reason":"Worth a try.","reasonEn":"Worth a try."}]}""",
            g, emptySet(),
        )
        assertNotNull(picks)
        val merged = AiRecommendations.merge(g, picks!!)
        val first = merged.suggestions.first()
        // Moved to the front, which is the whole point -- but still OPTIONAL, because
        // the gate said this is not what the patient came for and the AI does not vote.
        assertEquals(optional.exercise.id, first.exercise.id)
        assertEquals(Verdict.OPTIONAL, first.verdict)
    }

    @Test fun `high activity gating - blocked early, in pain, and without a record`() {
        fun verdict(profile: PatientProfile, signals: AdvisorSignals) =
            Recommender.advise(profile, signals = signals)
                .suggestions.first { it.exercise.id == "step_up" }.verdict
        assertEquals(Verdict.NOT_NOW, verdict(readyProfile.copy(stage = RecoveryStage.FRESH), readySignals))
        assertEquals(Verdict.NOT_NOW, verdict(readyProfile.copy(painAtRest = PainAtRest.SOME), readySignals))
        assertEquals(Verdict.NOT_NOW, verdict(readyProfile, AdvisorSignals()))
        assertEquals(
            Verdict.NOT_NOW,
            verdict(readyProfile, readySignals.copy(painStoppedLast14 = 2, recentPainAverage = 8f)),
        )
        assertTrue(verdict(readyProfile, readySignals) != Verdict.NOT_NOW)
    }

    @Test fun `catalog has at least thirty exercises, new ones moderate or high only`() {
        assertTrue(Exercises.ALL.size >= 30)
        assertEquals(Exercises.ALL.size, Exercises.ALL.map { it.id }.toSet().size)
        val original = setOf(
            "mini_squat", "seated_knee_extension", "shoulder_abduction", "hip_abduction",
            "heel_slide", "sit_to_stand", "ankle_pump", "calf_raise", "shoulder_flexion",
            "neck_side_bend", "straight_leg_raise", "prone_knee_bend",
        )
        val new = Exercises.ALL.filter { it.id !in original }
        assertTrue(new.size >= 18)
        assertTrue(new.all { it.effort != Effort.GENTLE_RANGE })
        assertTrue(new.any { it.effort == Effort.HIGH_ACTIVITY })
        // Every exercise has a verified-format YouTube id.
        val idPattern = Regex("^[A-Za-z0-9_-]{11}$")
        Exercises.ALL.forEach { exercise ->
            assertTrue("${exercise.id} youtube id", idPattern.matches(exercise.youtubeId))
        }
    }

    @Test fun `signals builder distils pain, adherence and steps`() {
        val today = 20_000L
        val sessions = (0 until 14).map { i ->
            SessionSignal("mini_squat", today - i, completed = i < 12,
                stoppedForPain = false, painScore = 2, bestAngle = 130f)
        }
        val signals = AdvisorSignalBuilder.build(
            sessions, today, expectedSessions14 = 14,
            stepsByDay = (0..6).associate { (today - it) to 7_000 },
            weightsByDay = mapOf(today - 30 to 72f, today to 70f),
            plannedExerciseIds = setOf("mini_squat"),
        )
        assertEquals(14, signals.sessionsLast14)
        assertTrue(signals.goodAdherence)
        assertTrue(signals.painSettled)
        assertEquals(7_000, signals.averageSteps7)
        assertEquals(-2f, signals.weightChange30Kg!!, 0.01f)
    }
}
