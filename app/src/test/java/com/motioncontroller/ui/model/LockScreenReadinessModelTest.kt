package com.motioncontroller.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5.1 Iteration 3：锁屏快捷控制就绪状态（通知权限/通知渠道/磁贴引导）的纯逻辑测试。
 */
class LockScreenReadinessModelTest {

    private fun input(
        permissionGranted: Boolean = true,
        notificationsEnabled: Boolean = true,
        channelState: LockScreenChannelState = LockScreenChannelState.OK,
        tileAddSupported: Boolean = true,
    ) = LockScreenReadinessInput(
        notificationPermissionGranted = permissionGranted,
        notificationsEnabled = notificationsEnabled,
        channelState = channelState,
        tileAddSupported = tileAddSupported,
    )

    @Test
    fun `权限缺失优先于应用通知开关`() {
        val r = LockScreenReadinessModel.derive(
            input(permissionGranted = false, notificationsEnabled = false),
        )
        assertEquals(LockScreenPermissionState.NOT_GRANTED, r.permission)
        assertFalse(r.notificationReady)
        assertTrue(r.needsAttention)
    }

    @Test
    fun `权限已授予但应用通知关闭`() {
        val r = LockScreenReadinessModel.derive(input(notificationsEnabled = false))
        assertEquals(LockScreenPermissionState.APP_NOTIFICATIONS_DISABLED, r.permission)
        assertFalse(r.notificationReady)
        assertTrue(r.needsAttention)
    }

    @Test
    fun `权限通知与渠道全部正常时已就绪`() {
        val r = LockScreenReadinessModel.derive(input())
        assertEquals(LockScreenPermissionState.GRANTED, r.permission)
        assertEquals(LockScreenChannelState.OK, r.channel)
        assertTrue(r.notificationReady)
        assertFalse(r.needsAttention)
        assertTrue(r.tileAddSupported)
    }

    @Test
    fun `渠道尚未创建只是提示不判为需要注意`() {
        val r = LockScreenReadinessModel.derive(input(channelState = LockScreenChannelState.NOT_CREATED))
        assertEquals(LockScreenChannelState.NOT_CREATED, r.channel)
        assertFalse(r.notificationReady)
        assertFalse(r.needsAttention)
    }

    @Test
    fun `渠道关闭重要性过低或锁屏隐藏均需要处理`() {
        for (state in listOf(
            LockScreenChannelState.BLOCKED,
            LockScreenChannelState.IMPORTANCE_LOW,
            LockScreenChannelState.LOCKSCREEN_HIDDEN,
        )) {
            val r = LockScreenReadinessModel.derive(input(channelState = state))
            assertEquals(state, r.channel)
            assertFalse("state=$state", r.notificationReady)
            assertTrue("state=$state", r.needsAttention)
        }
    }

    @Test
    fun `磁贴添加支持能力透传且不影响通知就绪`() {
        val unsupported = LockScreenReadinessModel.derive(input(tileAddSupported = false))
        assertFalse(unsupported.tileAddSupported)
        assertTrue(unsupported.notificationReady)
        assertFalse(unsupported.needsAttention)
    }
}
