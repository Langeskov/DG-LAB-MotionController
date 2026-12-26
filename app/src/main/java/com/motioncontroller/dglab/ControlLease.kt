package com.motioncontroller.dglab

/**
 * Monotonic control-session lease.
 *
 * The relay ticker owns the expiry check; the Android service periodically renews it.
 * This protects against a stalled service control coroutine while the process and relay
 * ticker remain alive. It cannot survive process death and is not a device-side watchdog.
 *
 * Callers serialize access (V4Controller uses its controller lock).
 */
internal class ControlLease(
    private val timeoutMs: Long,
) {
    private var active = false
    private var deadlineMs = 0L

    init {
        require(timeoutMs > 0L)
    }

    fun activate(nowMs: Long) {
        active = true
        deadlineMs = nowMs + timeoutMs
    }

    fun renew(nowMs: Long) {
        if (active) deadlineMs = nowMs + timeoutMs
    }

    fun deactivate() {
        active = false
        deadlineMs = 0L
    }

    /** Returns true exactly once after an enabled lease reaches its deadline. */
    fun consumeExpiration(nowMs: Long): Boolean {
        if (!active || nowMs < deadlineMs) return false
        deactivate()
        return true
    }
}
