package com.motioncontroller.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyEstopPolicyTest {

    @Test
    fun twoReleasedPressesWithinWindowTriggerEstop() {
        val policy = VolumeKeyEstopPolicy()

        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 1_000L))
        assertEquals(VolumeKeyDecision.RELEASED, policy.onSignal(VolumeKeySignal.RELEASE, 1_080L))
        assertEquals(VolumeKeyDecision.TRIGGER_ESTOP, policy.onSignal(VolumeKeySignal.RAISE, 1_260L))
    }

    @Test
    fun longPressRepeatsCannotBecomeDoubleTap() {
        val policy = VolumeKeyEstopPolicy()

        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 1_000L))
        assertEquals(VolumeKeyDecision.IGNORED, policy.onSignal(VolumeKeySignal.RAISE, 1_550L))
        assertEquals(VolumeKeyDecision.IGNORED, policy.onSignal(VolumeKeySignal.RAISE, 1_650L))
        assertEquals(VolumeKeyDecision.IGNORED, policy.onSignal(VolumeKeySignal.RAISE, 1_750L))
        assertEquals(VolumeKeyDecision.RELEASED, policy.onSignal(VolumeKeySignal.RELEASE, 1_800L))
    }

    @Test
    fun missingReleaseCallbackFailsClosed() {
        val policy = VolumeKeyEstopPolicy()

        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 100L))
        assertEquals(VolumeKeyDecision.IGNORED, policy.onSignal(VolumeKeySignal.RAISE, 260L))
        assertFalse(policy.expire(900L))
        assertTrue(policy.expire(1_200L))
        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 1_250L))
    }

    @Test
    fun secondPressOutsideWindowStartsNewSequence() {
        val policy = VolumeKeyEstopPolicy()

        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 100L))
        assertEquals(VolumeKeyDecision.RELEASED, policy.onSignal(VolumeKeySignal.RELEASE, 150L))
        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 700L))
    }

    @Test
    fun volumeDownCancelsPendingSequence() {
        val policy = VolumeKeyEstopPolicy()

        policy.onSignal(VolumeKeySignal.RAISE, 100L)
        policy.onSignal(VolumeKeySignal.RELEASE, 150L)
        assertEquals(VolumeKeyDecision.CANCELLED, policy.onSignal(VolumeKeySignal.LOWER, 200L))
        assertEquals(VolumeKeyDecision.FIRST_PRESS, policy.onSignal(VolumeKeySignal.RAISE, 250L))
    }
}
