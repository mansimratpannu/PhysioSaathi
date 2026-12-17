package com.physiosaathi.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The order of [OnboardingStep] is the order of the pages -- next() and back() walk the
 * ordinals -- so these are not tests of an enum for its own sake. Each one pins a decision
 * that reordering the entries would quietly undo.
 */
class OnboardingStepOrderTest {

    @Test
    fun `the disclaimer is the first thing anybody sees`() {
        assertEquals(OnboardingStep.DISCLAIMER, OnboardingStep.entries.first())
    }

    @Test
    fun `the account is asked about before any question about the patient`() {
        // Somebody replacing a lost phone has to meet "I already have an account" before they
        // answer anything, because recovering overwrites whatever they typed first.
        val account = OnboardingStep.ACCOUNT.ordinal
        assertTrue(account < OnboardingStep.GOAL.ordinal)
        assertTrue(account < OnboardingStep.DETAILS.ordinal)
        assertTrue(account < OnboardingStep.ABOUT_YOU.ordinal)
        assertTrue(account < OnboardingStep.PLAN.ordinal)
    }

    @Test
    fun `the language is chosen before the account page has to be read`() {
        assertTrue(OnboardingStep.LANGUAGE.ordinal < OnboardingStep.ACCOUNT.ordinal)
    }

    @Test
    fun `the plan is built after the questions it is built from`() {
        assertTrue(OnboardingStep.PLAN.ordinal > OnboardingStep.ABOUT_YOU.ordinal)
        assertTrue(OnboardingStep.PLAN.ordinal > OnboardingStep.GOAL.ordinal)
    }
}
