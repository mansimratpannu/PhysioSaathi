package com.physiosaathi.domain

import com.physiosaathi.R
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Effort
import com.physiosaathi.engine.Exercises
import com.physiosaathi.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The advisor's rules, checked the way a physiotherapist would check them: not "does the
 * number come out", but "would this exercise ever be put in front of a patient who must not
 * do it".
 */
class RecommenderTest {

    private fun profile(
        age: Int? = null,
        height: Int? = null,
        weight: Float? = null,
        areas: Set<BodyPart> = emptySet(),
        side: Side = Side.EITHER,
        pain: PainAtRest = PainAtRest.NONE,
        stage: RecoveryStage = RecoveryStage.UNKNOWN,
        mobility: Mobility = Mobility.STANDS_FREELY,
        unsteady: Boolean = false,
        goal: Goal? = null,
        // Named, not positional: the goal was added to the front of PatientProfile later, and
        // positional arguments would have silently slid one place along.
    ) = PatientProfile(
        goal = goal,
        ageYears = age,
        heightCm = height,
        weightKg = weight,
        affectedAreas = areas,
        affectedSide = side,
        painAtRest = pain,
        stage = stage,
        mobility = mobility,
        unsteady = unsteady,
    )

    private fun Advice.of(id: String) = suggestions.first { it.exercise.id == id }

    // ----- Body mass index ------------------------------------------------------------------

    @Test
    fun `bmi is weight over height squared`() {
        // 72 kg at 1.70 m = 72 / 2.89 = 24.9
        assertEquals(24.9f, profile(height = 170, weight = 72f).bmi!!, 0.05f)
    }

    @Test
    fun `bmi bands follow the WHO cut-offs`() {
        // 1.70 m: 53 kg = 18.3, 55 kg = 19.0, 75 kg = 26.0, 90 kg = 31.1
        assertEquals(BmiBand.UNDERWEIGHT, profile(height = 170, weight = 53f).bmiBand)
        assertEquals(BmiBand.HEALTHY, profile(height = 170, weight = 55f).bmiBand)
        assertEquals(BmiBand.OVERWEIGHT, profile(height = 170, weight = 75f).bmiBand)
        assertEquals(BmiBand.HIGH, profile(height = 170, weight = 90f).bmiBand)
    }

    @Test
    fun `bmi is unknown rather than wrong when a figure is missing or impossible`() {
        assertNull(profile(height = 170).bmi)
        assertNull(profile(weight = 70f).bmi)
        assertNull("a 7 cm patient is a typing slip", profile(height = 7, weight = 70f).bmi)
        assertNull("500 kg is a typing slip", profile(height = 170, weight = 500f).bmi)
        assertNotNull(profile(height = 170, weight = 70f).bmi)
    }

    @Test
    fun `the advisor stays quiet until it has been told something`() {
        assertFalse(PatientProfile().isAnswered)
        assertTrue(profile(areas = setOf(BodyPart.KNEE)).isAnswered)
        assertTrue(profile(height = 170, weight = 70f).isAnswered)
        assertTrue(profile(age = 40).isAnswered)
    }

    // ----- Every exercise is accounted for --------------------------------------------------

    @Test
    fun `every built-in exercise gets exactly one verdict`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE)))
        assertEquals(Exercises.ALL.size, advice.suggestions.size)
        assertEquals(Exercises.ALL.map { it.id }.toSet(), advice.suggestions.map { it.exercise.id }.toSet())
    }

    @Test
    fun `a verdict and its sentences always agree`() {
        for (p in everyProfile()) {
            for (s in Recommender.advise(p).suggestions) {
                val where = "${s.exercise.id} for $p"
                if (s.verdict == Verdict.NOT_NOW) {
                    assertTrue("$where: told to wait with no reason given", s.blockers.isNotEmpty())
                    assertTrue("$where: a blocked exercise must not also be sold", s.reasons.isEmpty())
                } else {
                    assertTrue("$where: offered despite a blocker", s.blockers.isEmpty())
                }
            }
        }
    }

    @Test
    fun `the groups come out in order`() {
        val verdicts = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), mobility = Mobility.SITTING_ONLY))
            .suggestions.map { it.verdict.ordinal }
        assertEquals(verdicts.sorted(), verdicts)
    }

    // ----- What is being treated decides the order ------------------------------------------

    @Test
    fun `the knee patient is shown the knee exercises first`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), stage = RecoveryStage.SETTLED))
        val recommended = advice.recommended.map { it.exercise.id }
        assertEquals(
            listOf("mini_squat", "seated_knee_extension", "heel_slide", "sit_to_stand", "prone_knee_bend").sorted(),
            recommended.sorted(),
        )
        assertTrue(advice.optional.all { it.exercise.bodyPart != BodyPart.KNEE })
    }

    @Test
    fun `two affected parts are both recommended`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.SHOULDER, BodyPart.NECK)))
        assertEquals(
            setOf(BodyPart.SHOULDER, BodyPart.NECK),
            advice.recommended.map { it.exercise.bodyPart }.toSet(),
        )
    }

    @Test
    fun `told nothing about the problem, it offers only gentle movement`() {
        val advice = Recommender.advise(profile(age = 40))
        assertTrue(advice.recommended.all { it.exercise.effort == Effort.GENTLE_RANGE })
        assertTrue(advice.recommended.isNotEmpty())
        assertTrue(advice.notes.any { it.messageRes == R.string.rec_note_no_area })
    }

    // ----- The hard rules -------------------------------------------------------------------

    @Test
    fun `a patient who cannot stand is never offered a standing exercise`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), mobility = Mobility.SITTING_ONLY))
        val offered = advice.recommended + advice.optional
        assertTrue(
            "offered while unable to stand: " + offered.filter { it.exercise.posture.needsStanding }.map { it.exercise.id },
            offered.none { it.exercise.posture.needsStanding },
        )
        assertTrue(advice.of("mini_squat").blockers.any { it.messageRes == R.string.rec_block_standing })
        // ...and is still given something to do.
        assertTrue(advice.recommended.isNotEmpty())
    }

    @Test
    fun `an unsteady patient is never asked to balance on one leg`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.HIP), unsteady = true))
        for (id in listOf("hip_abduction", "calf_raise")) {
            val s = advice.of(id)
            assertEquals(id, Verdict.NOT_NOW, s.verdict)
            assertTrue(id, s.blockers.any { it.messageRes == R.string.rec_block_balance })
        }
    }

    @Test
    fun `bad pain takes the weight off the joint`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), pain = PainAtRest.BAD))
        val offered = advice.recommended + advice.optional
        assertTrue(offered.none { it.exercise.carriesBodyWeight })
        assertTrue(advice.of("sit_to_stand").blockers.any { it.messageRes == R.string.rec_block_weight_pain })
        assertEquals(Verdict.RECOMMENDED, advice.of("heel_slide").verdict)
    }

    @Test
    fun `the first two weeks take the weight off the joint`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.ANKLE), stage = RecoveryStage.FRESH))
        assertTrue(advice.of("calf_raise").blockers.any { it.messageRes == R.string.rec_block_weight_fresh })
        assertEquals(Verdict.RECOMMENDED, advice.of("ankle_pump").verdict)
    }

    @Test
    fun `nothing is blocked for a well patient`() {
        // Healthy goal, no injury: even advanced work is allowed. A recovering
        // patient with no track record yet is gated (see AiRecommendationsTest).
        val advice = Recommender.advise(profile(age = 30, height = 170, weight = 65f, goal = Goal.STAY_HEALTHY, stage = RecoveryStage.SETTLED))
        assertTrue(advice.notNow.isEmpty())
        // Advanced work always carries its "only if your physiotherapist
        // agrees" caution; nothing else is cautioned for a well patient.
        assertTrue(advice.suggestions.all { s -> s.cautions.all { it.messageRes == R.string.rec_caution_advanced } })
    }

    // ----- Weight for height changes the order, never the safety ----------------------------

    @Test
    fun `extra weight puts the non-weight-bearing knee exercises first`() {
        val heavy = Recommender.advise(
            profile(height = 165, weight = 95f, areas = setOf(BodyPart.KNEE), stage = RecoveryStage.SETTLED),
        )
        val order = heavy.recommended.map { it.exercise.id }
        assertTrue(
            "expected the three that do not carry weight at the top, got $order",
            order.take(3).toSet() == setOf("heel_slide", "prone_knee_bend", "seated_knee_extension"),
        )
        // Still offered, with a warning rather than a ban: they are how a knee gets strong again.
        val squat = heavy.of("mini_squat")
        assertEquals(Verdict.RECOMMENDED, squat.verdict)
        assertTrue(squat.cautions.any { it.messageRes == R.string.rec_caution_weight })
    }

    @Test
    fun `a healthy weight adds no warning`() {
        val advice = Recommender.advise(profile(height = 165, weight = 60f, areas = setOf(BodyPart.KNEE)))
        assertTrue(advice.of("mini_squat").cautions.none { it.messageRes == R.string.rec_caution_weight })
    }

    @Test
    fun `being underweight is said once, at the top, not against each exercise`() {
        val advice = Recommender.advise(profile(height = 170, weight = 48f, areas = setOf(BodyPart.KNEE)))
        assertTrue(advice.notes.any { it.messageRes == R.string.rec_note_underweight })
        assertTrue(advice.suggestions.all { s -> s.cautions.none { it.messageRes == R.string.rec_note_underweight } })
    }

    // ----- Age ------------------------------------------------------------------------------

    @Test
    fun `an older patient is pushed towards getting out of a chair`() {
        val areas = setOf(BodyPart.KNEE)
        val old = Recommender.advise(profile(age = 74, areas = areas, stage = RecoveryStage.SETTLED))
        val young = Recommender.advise(profile(age = 30, areas = areas, stage = RecoveryStage.SETTLED))
        assertTrue(
            "the everyday movement should rank higher for the older patient",
            old.of("sit_to_stand").score > young.of("sit_to_stand").score,
        )
        assertTrue(old.of("sit_to_stand").reasons.any { it.messageRes == R.string.rec_reason_everyday })
    }

    @Test
    fun `an older patient gets the balance warning even without saying they are unsteady`() {
        val advice = Recommender.advise(profile(age = 80, areas = setOf(BodyPart.ANKLE), stage = RecoveryStage.SETTLED))
        assertTrue(advice.of("calf_raise").cautions.any { it.messageRes == R.string.rec_caution_balance })
    }

    // ----- How much to do -------------------------------------------------------------------

    @Test
    fun `every suggested amount fits the plan editor`() {
        for (p in everyProfile()) {
            for (s in Recommender.advise(p).suggestions) {
                val d = s.dose
                val where = "${s.exercise.id} for $p"
                assertTrue("$where sets ${d.sets}", d.sets in Recommender.MIN_SETS..Recommender.MAX_SETS)
                assertTrue("$where reps ${d.repsPerSet}", d.repsPerSet in Recommender.MIN_REPS..Recommender.MAX_REPS)
                assertTrue("$where times ${d.timesPerDay}", d.timesPerDay in Recommender.MIN_TIMES..Recommender.MAX_TIMES)
            }
        }
    }

    @Test
    fun `bad pain cuts the amount right back`() {
        val dose = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), pain = PainAtRest.BAD)).of("heel_slide").dose
        assertEquals(1, dose.sets)
        assertEquals(5, dose.repsPerSet)
    }

    @Test
    fun `gentle movement goes little and often, strength work goes in bigger helpings`() {
        val settled = profile(areas = setOf(BodyPart.KNEE), stage = RecoveryStage.SETTLED)
        val advice = Recommender.advise(settled)
        assertEquals(3, advice.of("heel_slide").dose.timesPerDay)
        assertEquals(3, advice.of("mini_squat").dose.sets)
        assertEquals(2, advice.of("mini_squat").dose.timesPerDay)
    }

    @Test
    fun `a frail patient is not asked for long sets`() {
        val old = Recommender.advise(profile(age = 78, areas = setOf(BodyPart.KNEE), stage = RecoveryStage.SETTLED))
        assertTrue(old.suggestions.all { it.dose.repsPerSet <= 8 })
        val thin = Recommender.advise(profile(height = 170, weight = 48f, areas = setOf(BodyPart.KNEE), stage = RecoveryStage.SETTLED))
        assertTrue(thin.suggestions.all { it.dose.repsPerSet <= 8 })
    }

    // ----- Which side -----------------------------------------------------------------------

    @Test
    fun `a one-sided exercise is suggested for the side being treated`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), side = Side.RIGHT))
        assertEquals(Side.RIGHT, advice.of("seated_knee_extension").side)
        assertEquals("both legs work together here", Side.EITHER, advice.of("mini_squat").side)
    }

    @Test
    fun `with no side given, a one-sided exercise falls back to the editor's own default`() {
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE)))
        assertEquals(Side.LEFT, advice.of("seated_knee_extension").side)
    }

    // ----- What the screen says above the list ----------------------------------------------

    @Test
    fun `the advice always carries the disclaimer and the review warning`() {
        for (p in everyProfile()) {
            val notes = Recommender.advise(p).notes.map { it.messageRes }
            assertTrue("$p", R.string.rec_note_disclaimer in notes)
            assertTrue("$p", R.string.rec_note_review in notes)
        }
    }

    @Test
    fun `the weight line appears only when the weight is known`() {
        assertTrue(
            Recommender.advise(profile(height = 170, weight = 70f)).notes.any { it.messageRes == R.string.rec_note_bmi },
        )
        assertTrue(
            Recommender.advise(profile(areas = setOf(BodyPart.KNEE))).notes.none { it.messageRes == R.string.rec_note_bmi },
        )
    }

    @Test
    fun `when everything is ruled out it says so instead of showing an empty page`() {
        // A patient who cannot stand, against a list that happens to hold only standing work.
        val standingOnly = Exercises.ALL.filter { it.posture.needsStanding }
        val advice = Recommender.advise(profile(mobility = Mobility.SITTING_ONLY), standingOnly)
        assertTrue(advice.nothingFits)
        assertTrue(advice.notes.any { it.messageRes == R.string.rec_note_nothing })
    }

    @Test
    fun `the full built-in list always leaves a patient something to do`() {
        for (p in everyProfile()) {
            assertFalse("nothing at all offered for $p", Recommender.advise(p).nothingFits)
        }
    }

    /** A spread of patients wide enough to catch a rule that goes wrong at the edges. */
    private fun everyProfile(): List<PatientProfile> {
        val out = mutableListOf<PatientProfile>()
        for (pain in PainAtRest.entries) {
            for (stage in RecoveryStage.entries) {
                for (mobility in Mobility.entries) {
                    for (unsteady in listOf(false, true)) {
                        for (body in listOf(null to null, 170 to 48f, 170 to 70f, 160 to 95f)) {
                            for (areas in listOf(emptySet(), setOf(BodyPart.KNEE), BodyPart.entries.toSet())) {
                                for (age in listOf(null, 25, 80)) {
                                    out += PatientProfile(
                                        ageYears = age,
                                        heightCm = body.first,
                                        weightKg = body.second,
                                        affectedAreas = areas,
                                        painAtRest = pain,
                                        stage = stage,
                                        mobility = mobility,
                                        unsteady = unsteady,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    // ----- The goal: why the person came -----------------------------------------------------

    @Test
    fun `knowing only the goal is enough to give advice`() {
        // Before the goal existed this needed an age, a body part or a height AND weight, so
        // somebody who answered nothing got a blank screen and no explanation.
        assertFalse(profile().isAnswered)
        assertTrue(profile(goal = Goal.STAY_HEALTHY).isAnswered)
    }

    @Test
    fun `only someone recovering is asked about an injury`() {
        assertTrue(Goal.RECOVER.asksAboutInjury)
        Goal.entries.filter { it != Goal.RECOVER }.forEach {
            assertFalse("$it should not be asked which knee hurts", it.asksAboutInjury)
        }
    }

    @Test
    fun `the camera is only asked for up front when the goal uses it`() {
        assertTrue(Goal.RECOVER.needsCamera)
        assertTrue(Goal.GET_STRONGER.needsCamera)
        // Someone losing weight lives on the walk screen; asking for the camera on day one
        // would collect a refusal for a feature they have not met.
        assertFalse(Goal.LOSE_WEIGHT.needsCamera)
        assertFalse(Goal.STAY_HEALTHY.needsCamera)
    }

    @Test
    fun `wanting to get stronger puts strengthening work first`() {
        val advice = Recommender.advise(profile(goal = Goal.GET_STRONGER))
        assertTrue(
            "a strength goal should not be answered with only gentle movement",
            advice.recommended.all { it.exercise.effort != Effort.GENTLE_RANGE },
        )
        assertTrue(advice.recommended.isNotEmpty())
    }

    @Test
    fun `wanting to recover still puts the gentle work first`() {
        val advice = Recommender.advise(profile(goal = Goal.RECOVER))
        assertTrue(advice.recommended.all { it.exercise.effort == Effort.GENTLE_RANGE })
    }

    @Test
    fun `the treated joint still outranks the goal`() {
        // Somebody recovering a knee who also wants to get stronger: the knee comes first.
        val advice = Recommender.advise(profile(areas = setOf(BodyPart.KNEE), goal = Goal.GET_STRONGER))
        val first = advice.suggestions.first()
        assertEquals(BodyPart.KNEE, first.exercise.bodyPart)
    }

    @Test
    fun `a goal never unblocks an exercise`() {
        // The whole safety argument in one test: wanting to get stronger must not put an
        // unsteady person onto one leg.
        val keen = profile(unsteady = true, goal = Goal.GET_STRONGER)
        val plain = profile(unsteady = true)
        val blockedForKeen = Recommender.advise(keen).notNow.map { it.exercise.id }.toSet()
        val blockedForPlain = Recommender.advise(plain).notNow.map { it.exercise.id }.toSet()
        assertEquals(blockedForPlain, blockedForKeen)
        assertTrue("something should be blocked for an unsteady person", blockedForKeen.isNotEmpty())
    }

    @Test
    fun `nobody is told they named no body part unless they had one to name`() {
        val weight = Recommender.advise(profile(goal = Goal.LOSE_WEIGHT))
        assertFalse(weight.notes.any { it.messageRes == R.string.rec_note_no_area })

        val recovering = Recommender.advise(profile(goal = Goal.RECOVER))
        assertTrue(recovering.notes.any { it.messageRes == R.string.rec_note_no_area })
    }

    @Test
    fun `losing weight is pointed at the walk screen`() {
        // Walking does more for it than any exercise in the list, and saying so matters more
        // than ordering the list well.
        val advice = Recommender.advise(profile(goal = Goal.LOSE_WEIGHT))
        assertTrue(advice.notes.any { it.messageRes == R.string.rec_note_walking })
        assertFalse(
            Recommender.advise(profile(goal = Goal.GET_STRONGER))
                .notes.any { it.messageRes == R.string.rec_note_walking },
        )
    }

    @Test
    fun `every goal leaves somebody something to do`() {
        // The advisor must never answer a healthy person with an empty screen.
        Goal.entries.forEach { goal ->
            val advice = Recommender.advise(profile(goal = goal))
            assertFalse("$goal was left with nothing", advice.nothingFits)
            assertTrue("$goal got no recommendation", advice.recommended.isNotEmpty())
        }
    }

}
