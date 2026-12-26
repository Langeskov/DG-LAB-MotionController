package com.motioncontroller.service

/** Normalized callbacks emitted by Android's remote-volume provider. */
internal enum class VolumeKeySignal { RAISE, LOWER, RELEASE }

internal enum class VolumeKeyDecision { IGNORED, FIRST_PRESS, RELEASED, TRIGGER_ESTOP, CANCELLED }

/**
 * Fail-closed double-press recognizer for VolumeProvider callbacks.
 *
 * A second RAISE is accepted only after a RELEASE (ADJUST_SAME) callback separated the
 * two presses. Repeated RAISE callbacks while a key is held are treated as long-press
 * repeats and ignored. Some OEMs may not deliver the RELEASE callback; on those devices
 * this deliberately fails closed (the shortcut will not trigger) rather than mistaking
 * a long press for an emergency stop.
 */
internal class VolumeKeyEstopPolicy(
    private val doubleTapWindowMs: Long = 450L,
    private val stalePressMs: Long = 900L,
) {
    private var firstPressAtMs = NO_PRESS
    private var lastRaiseAtMs = NO_PRESS
    private var awaitingRelease = false

    init {
        require(doubleTapWindowMs > 0L)
        require(stalePressMs > doubleTapWindowMs)
    }

    fun onSignal(signal: VolumeKeySignal, nowMs: Long): VolumeKeyDecision {
        return when (signal) {
            VolumeKeySignal.LOWER -> {
                reset()
                VolumeKeyDecision.CANCELLED
            }
            VolumeKeySignal.RELEASE -> {
                if (!awaitingRelease) return VolumeKeyDecision.IGNORED
                awaitingRelease = false
                if (firstPressAtMs != NO_PRESS && nowMs - firstPressAtMs > doubleTapWindowMs) {
                    firstPressAtMs = NO_PRESS
                }
                VolumeKeyDecision.RELEASED
            }
            VolumeKeySignal.RAISE -> onRaise(nowMs)
        }
    }

    private fun onRaise(nowMs: Long): VolumeKeyDecision {
        if (awaitingRelease) {
            // Repeated RAISE without an intervening RELEASE is a held-key repeat, not a second tap.
            if (lastRaiseAtMs != NO_PRESS && nowMs - lastRaiseAtMs > stalePressMs) {
                startFirstPress(nowMs)
                return VolumeKeyDecision.FIRST_PRESS
            }
            lastRaiseAtMs = nowMs
            return VolumeKeyDecision.IGNORED
        }

        val elapsed = if (firstPressAtMs == NO_PRESS) Long.MAX_VALUE else nowMs - firstPressAtMs
        if (elapsed in 0L..doubleTapWindowMs) {
            reset()
            return VolumeKeyDecision.TRIGGER_ESTOP
        }

        startFirstPress(nowMs)
        return VolumeKeyDecision.FIRST_PRESS
    }

    /** Clears abandoned key state after the last callback has gone quiet. */
    fun expire(nowMs: Long): Boolean {
        if (lastRaiseAtMs == NO_PRESS || nowMs - lastRaiseAtMs <= stalePressMs) return false
        reset()
        return true
    }

    fun reset() {
        firstPressAtMs = NO_PRESS
        lastRaiseAtMs = NO_PRESS
        awaitingRelease = false
    }

    private fun startFirstPress(nowMs: Long) {
        firstPressAtMs = nowMs
        lastRaiseAtMs = nowMs
        awaitingRelease = true
    }

    private companion object {
        const val NO_PRESS = -1L
    }
}
