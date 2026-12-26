package com.motioncontroller.dglab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLeaseTest {

    @Test
    fun doesNotExpireBeforeDeadline() {
        val lease = ControlLease(timeoutMs = 600L)
        lease.activate(nowMs = 100L)

        assertFalse(lease.consumeExpiration(699L))
        assertTrue(lease.consumeExpiration(700L))
        assertFalse(lease.consumeExpiration(701L))
    }

    @Test
    fun renewalMovesDeadlineForward() {
        val lease = ControlLease(timeoutMs = 600L)
        lease.activate(nowMs = 100L)
        lease.renew(nowMs = 500L)

        assertFalse(lease.consumeExpiration(1_099L))
        assertTrue(lease.consumeExpiration(1_100L))
    }

    @Test
    fun inactiveLeaseNeverExpires() {
        val lease = ControlLease(timeoutMs = 600L)
        lease.activate(nowMs = 100L)
        lease.deactivate()

        assertFalse(lease.consumeExpiration(10_000L))
    }

    @Test
    fun renewalDoesNotReenableExpiredLease() {
        val lease = ControlLease(timeoutMs = 600L)
        lease.activate(nowMs = 100L)
        assertTrue(lease.consumeExpiration(700L))

        lease.renew(nowMs = 701L)
        assertFalse(lease.consumeExpiration(2_000L))
    }
}
