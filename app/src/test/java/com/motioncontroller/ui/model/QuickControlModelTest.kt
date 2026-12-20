package com.motioncontroller.ui.model

import com.motioncontroller.dglab.DglabDevice
import com.motioncontroller.dglab.DglabState
import com.motioncontroller.service.ControlTransition
import com.motioncontroller.service.EstopResetPhase
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.i18n.EnUiStrings
import com.motioncontroller.ui.i18n.ZhUiStrings
import org.junit.Assert.assertEquals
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
        effectiveClass = 3,
    )

    // ───────────────────────── derive：状态行 ─────────────────────────

    @Test
    fun `服务未运行时磁贴不可用且显示服务未运行`() {
        val snap = QuickControlModel.derive(UiState(), strings)
        assertEquals(QuickTileState.UNAVAILABLE, snap.tileState)
        assertEquals(strings.quickTileStopped, snap.headline)
    }

    @Test
    fun `运行中显示强度且磁贴激活`() {
        val snap = QuickControlModel.derive(runningState(), strings)
        assertEquals("RUNNING · INTENSITY 7", snap.headline)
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
        assertEquals("AUTO · CAR", auto.detailLine)
        val manual = QuickControlModel.derive(
            runningState().copy(manualClass = 2, effectiveClass = 2),
            strings,
        )
        assertEquals("MANUAL OVERRIDE · CYCLING", manual.detailLine)
    }

    @Test
    fun `识别暂停出现在详情行`() {
        val snap = QuickControlModel.derive(runningState().copy(recognitionPaused = true), strings)
        assertTrue("detail=${snap.detailLine}", snap.detailLine.endsWith(" · ${strings.quickStatusPaused}"))
    }

    @Test
    fun `中文文案随界面语言显示`() {
        val zh = QuickControlModel.derive(runningState().copy(currentIntensity = 5), ZhUiStrings)
        assertEquals("控制运行中 · 强度 5", zh.headline)
        assertEquals("APP 已连接 · 设备就绪", zh.connectionLine)
        val estop = QuickControlModel.derive(
            runningState().copy(emergencyStopped = true, armed = false),
            ZhUiStrings,
        )
        assertEquals("急停锁存", estop.headline)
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
