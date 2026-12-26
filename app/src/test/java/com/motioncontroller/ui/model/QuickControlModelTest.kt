package com.motioncontroller.ui.model

import com.motioncontroller.dglab.DglabDevice
import com.motioncontroller.dglab.DglabState
import com.motioncontroller.service.ControlTransition
import com.motioncontroller.service.EstopResetFailure
import com.motioncontroller.service.EstopResetFailureCode
import com.motioncontroller.service.EstopResetPhase
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.i18n.EnUiStrings
import com.motioncontroller.ui.i18n.ZhUiStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5 锁屏快捷控制（前台通知 + Quick Settings Tile）派生与 Tile 点击决策的纯逻辑测试。
 */
class QuickControlModelTest {

    private val strings = EnUiStrings

    private fun connectedLink() = DglabState(
        relayRunning = true,
        appClientIds = listOf("client-1"),
        devices = listOf(DglabDevice(slotId = "slot-1", name = "COYOTE_030", type = "1")),
        activeSlotId = "slot-1",
    )

    private fun runningState() = UiState(
        serviceRunning = true,
        armed = true,
        link = connectedLink(),
        currentIntensity = 7,
        effectiveClass = 2,
    )

    // ───────────────────────── derive：状态行 ─────────────────────────

    @Test
    fun `服务未运行时磁贴不可用且显示服务未运行`() {
        val snap = QuickControlModel.derive(UiState(), strings)
        assertEquals(QuickTileState.UNAVAILABLE, snap.tileState)
        assertEquals(strings.quickTileStopped, snap.headline)
    }

    @Test
    fun `运行中显示控制侧输出指令且磁贴激活`() {
        val snap = QuickControlModel.derive(runningState(), strings)
        assertEquals("RUNNING · OUTPUT CMD 7", snap.headline)
        assertEquals(QuickTileState.ACTIVE, snap.tileState)
    }

    @Test
    fun `服务故障显示 FAULT 而不是服务未运行并带出原因`() {
        val state = UiState(
            serviceRunning = false,
            engineLoading = false,
            engineError = "引擎启动失败: bind failed",
        )
        val snap = QuickControlModel.derive(state, strings)
        assertEquals("FAULT", snap.headline)
        assertEquals("引擎启动失败: bind failed", snap.detailLine)
        assertEquals(QuickTileState.UNAVAILABLE, snap.tileState)
    }

    @Test
    fun `识别暂停时主标题为已暂停输出指令0且不在详情行重复`() {
        val state = runningState().copy(recognitionPaused = true, currentIntensity = 0)
        val snap = QuickControlModel.derive(state, strings)
        assertEquals("PAUSED · OUTPUT CMD 0", snap.headline)
        assertEquals("AUTO · CYCLING", snap.detailLine)
        assertFalse(snap.headline.contains("RUNNING"))
        assertEquals(QuickTileState.ACTIVE, snap.tileState)
    }

    @Test
    fun `待机显示 STANDBY 且磁贴未激活`() {
        val snap = QuickControlModel.derive(UiState(serviceRunning = true), strings)
        assertEquals(strings.phaseStandby, snap.headline)
        assertEquals(QuickTileState.INACTIVE, snap.tileState)
    }

    @Test
    fun `引擎启动中显示 STARTING`() {
        val snap = QuickControlModel.derive(UiState(engineLoading = true), strings)
        assertEquals(strings.phaseStarting, snap.headline)
        assertEquals(QuickTileState.INACTIVE, snap.tileState)
    }

    @Test
    fun `急停锁存优先于其他状态显示`() {
        val snap = QuickControlModel.derive(
            runningState().copy(emergencyStopped = true, armed = false, currentIntensity = 0),
            strings,
        )
        assertEquals(strings.estopLatched, snap.headline)
        assertEquals(QuickTileState.ACTIVE, snap.tileState)
    }

    @Test
    fun `急停复位中显示复位状态`() {
        val snap = QuickControlModel.derive(
            runningState().copy(
                emergencyStopped = true,
                armed = false,
                estopResetPhase = EstopResetPhase.RESETTING,
            ),
            strings,
        )
        assertEquals(strings.quickStatusEstopResetting, snap.headline)
    }

    @Test
    fun `急停复位失败显示独立标题并带出失败原因`() {
        val failure = EstopResetFailure(
            EstopResetFailureCode.STOP_COMMAND_NOT_ACKED,
            "timeout",
        )
        val snap = QuickControlModel.derive(
            runningState().copy(
                emergencyStopped = true,
                armed = false,
                currentIntensity = 0,
                estopResetPhase = EstopResetPhase.FAILED,
                estopResetFailure = failure,
            ),
            strings,
        )
        assertEquals("E-STOP RESET FAILED", snap.headline)
        assertEquals(strings.estopResetFailureText(failure), snap.detailLine)
        assertEquals(QuickTileState.ACTIVE, snap.tileState)
    }

    @Test
    fun `急停状态优先于服务未运行显示`() {
        val latched = UiState(serviceRunning = false, emergencyStopped = true)
        assertEquals("E-STOP LATCHED", QuickControlModel.derive(latched, strings).headline)

        val failure = EstopResetFailure(EstopResetFailureCode.SERVICE_OFFLINE)
        val failed = UiState(
            serviceRunning = false,
            emergencyStopped = true,
            estopResetPhase = EstopResetPhase.FAILED,
            estopResetFailure = failure,
        )
        val snap = QuickControlModel.derive(failed, strings)
        assertEquals("E-STOP RESET FAILED", snap.headline)
        assertEquals(strings.estopResetFailureText(failure), snap.detailLine)
    }

    @Test
    fun `展开通知大文本不重复标题`() {
        val snap = QuickControlModel.derive(runningState(), strings)
        val big = QuickControlModel.notificationBigText(snap)
        assertEquals("APP CONNECTED · DEVICE READY\nAUTO · CYCLING", big)
        assertFalse(big.contains(snap.headline))
    }

    @Test
    fun `STANDBY 类别变化会改变派生详情行`() {
        val stationary = UiState(
            serviceRunning = true,
            effectiveClass = 0,
            link = connectedLink(),
        )
        val cycling = stationary.copy(effectiveClass = 2)
        assertEquals("AUTO · STATIONARY", QuickControlModel.derive(stationary, strings).detailLine)
        assertEquals("AUTO · CYCLING", QuickControlModel.derive(cycling, strings).detailLine)
    }

    // ───────────────────────── derive：连接行 / 详情行 ─────────────────────────

    @Test
    fun `连接行反映 APP 与设备状态`() {
        val on = QuickControlModel.derive(runningState(), strings)
        assertEquals("APP CONNECTED · DEVICE READY", on.connectionLine)
        val off = QuickControlModel.derive(
            runningState().copy(link = DglabState(relayRunning = true)),
            strings,
        )
        assertEquals("WAITING FOR APP · DEVICE NOT READY", off.connectionLine)
    }

    @Test
    fun `详情行含控制来源与有效类别`() {
        val auto = QuickControlModel.derive(runningState(), strings)
        assertEquals("AUTO · CYCLING", auto.detailLine)
        val manual = QuickControlModel.derive(
            runningState().copy(manualClass = 2, effectiveClass = 2),
            strings,
        )
        assertEquals("MANUAL OVERRIDE · CYCLING", manual.detailLine)
    }

    @Test
    fun `中文文案随界面语言显示`() {
        val zh = QuickControlModel.derive(runningState().copy(currentIntensity = 5), ZhUiStrings)
        assertEquals("控制运行中 · 输出指令 5", zh.headline)
        assertEquals("APP 已连接 · 设备就绪", zh.connectionLine)
        val paused = QuickControlModel.derive(
            runningState().copy(recognitionPaused = true, currentIntensity = 0),
            ZhUiStrings,
        )
        assertEquals("已暂停 · 输出指令 0", paused.headline)
        val estop = QuickControlModel.derive(
            runningState().copy(emergencyStopped = true, armed = false),
            ZhUiStrings,
        )
        assertEquals("急停锁存", estop.headline)
        val failed = QuickControlModel.derive(
            runningState().copy(
                emergencyStopped = true,
                armed = false,
                estopResetPhase = EstopResetPhase.FAILED,
                estopResetFailure = EstopResetFailure(EstopResetFailureCode.MODEL_NOT_READY),
            ),
            ZhUiStrings,
        )
        assertEquals("急停复位失败", failed.headline)
        assertTrue(failed.detailLine.isNotBlank())
    }

    // ───────────────────────── Tile 无障碍与更新去重（Phase 5.1 Iteration 2/3） ─────────────────────────

    @Test
    fun `Tile 无障碍描述包含应用与当前状态`() {
        val snap = QuickControlModel.derive(runningState(), strings)
        assertEquals(
            "MOTION CONTROLLER · RUNNING · OUTPUT CMD 7 · APP CONNECTED · DEVICE READY",
            QuickControlModel.tileContentDescription(snap, strings),
        )
        assertEquals("RUNNING · OUTPUT CMD 7", QuickControlModel.tileStateDescription(snap))

        val zhSnap = QuickControlModel.derive(runningState().copy(currentIntensity = 5), ZhUiStrings)
        assertEquals(
            "运动控制器 · 控制运行中 · 输出指令 5 · APP 已连接 · 设备就绪",
            QuickControlModel.tileContentDescription(zhSnap, ZhUiStrings),
        )
        assertEquals("控制运行中 · 输出指令 5", QuickControlModel.tileStateDescription(zhSnap))
    }

    @Test
    fun `Tile 渲染签名忽略无关状态但反映展示变化与语言`() {
        val base = QuickControlModel.derive(runningState(), strings)
        val baseKey = QuickControlModel.tileRenderKey(base, strings)

        // predictionAgeMs / 不影响磁贴展示的 detailLine 变化都不应触发 updateTile（logs 已移出 UiState）。
        val noise = QuickControlModel.derive(
            runningState().copy(predictionAgeMs = 2500, effectiveClass = 0),
            strings,
        )
        assertEquals(baseKey, QuickControlModel.tileRenderKey(noise, strings))

        // 标题中的输出指令变化 → 渲染签名变化。
        val louder = QuickControlModel.derive(runningState().copy(currentIntensity = 8), strings)
        assertNotEquals(baseKey, QuickControlModel.tileRenderKey(louder, strings))

        // 语言变化 → 标签/字幕/无障碍描述变化。
        val zh = QuickControlModel.derive(runningState(), ZhUiStrings)
        assertNotEquals(baseKey, QuickControlModel.tileRenderKey(zh, ZhUiStrings))
    }

    // ───────────────────────── tileAction：点击决策 ─────────────────────────

    @Test
    fun `解锁后点击一律进入完整 OPERATION`() {
        for (state in listOf(
            runningState(),
            UiState(serviceRunning = true),
            runningState().copy(emergencyStopped = true, armed = false),
            UiState(),
        )) {
            assertEquals(
                QuickAction.OPEN_OPERATION,
                QuickControlModel.tileAction(state, locked = false),
            )
        }
    }

    @Test
    fun `锁屏运行中点击为快捷 STOP`() {
        assertEquals(QuickAction.QUICK_STOP, QuickControlModel.tileAction(runningState(), locked = true))
    }

    @Test
    fun `锁屏启动中点击为快捷 STOP`() {
        val state = runningState().copy(controlTransition = ControlTransition.STARTING)
        assertEquals(QuickAction.QUICK_STOP, QuickControlModel.tileAction(state, locked = true))
    }

    @Test
    fun `锁屏空闲点击无动作`() {
        val state = UiState(serviceRunning = true, link = connectedLink())
        assertEquals(QuickAction.NONE, QuickControlModel.tileAction(state, locked = true))
    }

    @Test
    fun `锁屏急停锁存点击无动作`() {
        val state = runningState().copy(emergencyStopped = true, armed = false)
        assertEquals(QuickAction.NONE, QuickControlModel.tileAction(state, locked = true))
    }

    @Test
    fun `锁屏服务未运行点击无动作`() {
        assertEquals(QuickAction.NONE, QuickControlModel.tileAction(UiState(), locked = true))
    }
}
