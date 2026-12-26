package com.motioncontroller.service

/**
 * Detects a wall-clock gap in a periodic liveness loop.
 *
 * Uses `SystemClock.uptimeMillis()`: deep CPU sleep does not advance uptime, so a
 * normal screen-off suspend does not look like a stall. If the CPU is awake while
 * this process is frozen by an OEM background freezer, uptime advances and the
 * next tick observes the full freeze duration. This is diagnostic evidence for
 * "occasional unable to connect" reports; it does not itself prevent freezing.
 */
internal class ProcessStallDetector(
    private val thresholdMs: Long = DEFAULT_THRESHOLD_MS,
) {
    private var lastUptimeMs = NO_TICK

    init {
        require(thresholdMs > 0L)
    }

    /** Returns the stall gap in milliseconds when this tick reveals a stall, otherwise null. */
    fun onTick(nowUptimeMs: Long): Long? {
        val previous = lastUptimeMs
        lastUptimeMs = nowUptimeMs
        if (previous == NO_TICK) return null
        val gap = nowUptimeMs - previous
        return if (gap >= thresholdMs) gap else null
    }

    fun reset() {
        lastUptimeMs = NO_TICK
    }

    companion object {
        const val DEFAULT_THRESHOLD_MS = 6_000L
        private const val NO_TICK = Long.MIN_VALUE
    }
}
