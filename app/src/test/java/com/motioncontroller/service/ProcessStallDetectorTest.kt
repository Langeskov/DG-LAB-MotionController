package com.motioncontroller.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProcessStallDetectorTest {

    @Test
    fun firstTickNeverReportsStall() {
        val detector = ProcessStallDetector(thresholdMs = 6_000L)
        assertNull(detector.onTick(1_000L))
    }

    @Test
    fun normalTickGapIsIgnored() {
        val detector = ProcessStallDetector(thresholdMs = 6_000L)
        assertNull(detector.onTick(1_000L))
        assertNull(detector.onTick(3_000L))
        assertNull(detector.onTick(5_000L))
    }

    @Test
    fun uptimeGapReportsFreezeDuration() {
        val detector = ProcessStallDetector(thresholdMs = 6_000L)
        assertNull(detector.onTick(1_000L))
        assertEquals(102_000L, detector.onTick(103_000L))
    }

    @Test
    fun gapExactlyAtThresholdReports() {
        val detector = ProcessStallDetector(thresholdMs = 6_000L)
        assertNull(detector.onTick(10_000L))
        assertEquals(6_000L, detector.onTick(16_000L))
    }

    @Test
    fun resetStartsOverWithoutReporting() {
        val detector = ProcessStallDetector(thresholdMs = 6_000L)
        assertNull(detector.onTick(1_000L))
        detector.reset()
        assertNull(detector.onTick(50_000L))
        assertEquals(7_000L, detector.onTick(57_000L))
    }
}
