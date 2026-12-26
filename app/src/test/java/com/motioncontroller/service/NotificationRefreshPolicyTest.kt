package com.motioncontroller.service

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 5.1 Iteration 2 / G15：通知节流补发按“剩余窗口”计时（纯 JVM）。
 */
class NotificationRefreshPolicyTest {

    @Test
    fun `尚未发布过时不等待`() {
        assertEquals(0L, NotificationRefreshPolicy.remainingThrottleMs(5_000L, 0L, 1_000L))
    }

    @Test
    fun `窗口内返回剩余毫秒`() {
        assertEquals(600L, NotificationRefreshPolicy.remainingThrottleMs(5_400L, 5_000L, 1_000L))
        assertEquals(1L, NotificationRefreshPolicy.remainingThrottleMs(5_999L, 5_000L, 1_000L))
    }

    @Test
    fun `窗口已满或超过时立即可发布`() {
        assertEquals(0L, NotificationRefreshPolicy.remainingThrottleMs(6_000L, 5_000L, 1_000L))
        assertEquals(0L, NotificationRefreshPolicy.remainingThrottleMs(9_000L, 5_000L, 1_000L))
    }

    @Test
    fun `时钟倒退时按完整间隔处理`() {
        assertEquals(1_000L, NotificationRefreshPolicy.remainingThrottleMs(4_000L, 5_000L, 1_000L))
    }

    @Test
    fun `间隔为非正数时不节流`() {
        assertEquals(0L, NotificationRefreshPolicy.remainingThrottleMs(5_100L, 5_000L, 0L))
        assertEquals(0L, NotificationRefreshPolicy.remainingThrottleMs(5_100L, 5_000L, -10L))
    }
}
