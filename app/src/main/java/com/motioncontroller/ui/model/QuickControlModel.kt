package com.motioncontroller.ui.model

import com.motioncontroller.service.ControlTransition
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.i18n.UiStrings
import com.motioncontroller.ui.i18n.fmt

/** Quick Settings Tile 的可视状态（语义与 android.service.quicksettings.Tile 对齐）。 */
enum class QuickTileState { UNAVAILABLE, INACTIVE, ACTIVE }

/** 锁屏/快捷控制可触发的动作（通知按钮与 Tile 点击共用同一套语义）。 */
enum class QuickAction { NONE, OPEN_OPERATION, QUICK_STOP }

/**
 * 锁屏快捷控制（前台通知 + Quick Settings Tile）的展示派生。
 *
 * 纯函数（JVM 可测）：只读 [UiState] + [UiStrings]，不伪造业务状态、不产生副作用。
 * Phase 5 范围与安全语义（见 docs/lockscreen-quick-control.md）：
 *  - 通知在锁屏展示**连接 / 运行 / 急停**三类状态（VISIBILITY_PUBLIC）；
 *  - 锁屏只提供**停止类**快捷操作：STOP（disarm 归零）与 E-STOP（急停锁存）；不做锁屏启动；
 *  - 解锁后任意快捷入口点击 → 进入完整 OPERATION（仍受 MainActivity.enterOperation 门禁约束）；
 *  - E-STOP 锁存期间：Tile 点击无动作（复位是多步安全流程，必须解锁后在紧急页完成），
 *    通知上的急停按钮退化为「重发停止命令」（幂等安全，同 EmergencyScreen 的重发入口）。
 */
data class QuickControlSnapshot(
    /** 主状态行：控制阶段（运行时含当前强度；急停/复位中直接可见）。 */
    val headline: String,
    /** 连接行：APP / 设备连接状态。 */
    val connectionLine: String,
    /** 次要行：控制来源（自动/人工接管）+ 有效类别 + 识别暂停标记。 */
    val detailLine: String,
    val tileState: QuickTileState,
)

object QuickControlModel {

    /**
     * 从真实 [UiState] 派生锁屏展示。复用 [ControlModel] 的控制阶段判定（同一状态机，
     * 不允许通知/Tile 另起一套），文案全部来自 [UiStrings]（跟随界面语言设置）。
     */
    fun derive(state: UiState, strings: UiStrings): QuickControlSnapshot {
        val control = ControlModel.derive(state, strings)
        val serviceUp = state.serviceRunning || state.engineLoading
        val headline = when {
            !serviceUp -> strings.quickTileStopped
            state.emergencyStopped && state.estopResetInProgress -> strings.quickStatusEstopResetting
            state.emergencyStopped -> strings.estopLatched
            state.engineLoading -> strings.phaseStarting
            control.phase == ControlPhase.RUNNING -> fmt(strings.quickStatusRunning, state.currentIntensity)
            else -> strings.controlPhase(control.phase)
        }
        val connectionLine = listOf(
            if (state.appConnected) strings.quickConnAppOn else strings.quickConnAppOff,
            if (state.deviceReady) strings.quickConnDeviceOn else strings.quickConnDeviceOff,
        ).joinToString(" · ")
        val detailLine = buildList {
            add(
                strings.mappingSource(
                    if (state.manualOverrideActive) MappingSource.MANUAL else MappingSource.AUTO,
                ),
            )
            add(strings.motionClassLabel(state.effectiveClass))
            if (state.recognitionPaused) add(strings.quickStatusPaused)
        }.joinToString(" · ")
        val tileState = when {
            !serviceUp -> QuickTileState.UNAVAILABLE
            state.emergencyStopped || state.armed -> QuickTileState.ACTIVE
            else -> QuickTileState.INACTIVE
        }
        return QuickControlSnapshot(
            headline = headline,
            connectionLine = connectionLine,
            detailLine = detailLine,
            tileState = tileState,
        )
    }

    /**
     * Tile 点击决策（纯函数）。
     *
     *  - **解锁**（[locked] = false）→ [QuickAction.OPEN_OPERATION]：进入完整 OPERATION
     *    （门禁仍由 MainActivity.enterOperation 把守；服务未运行时顺带冷启动服务）。
     *  - **锁屏** → 只允许停止类操作，且必须是「有东西可停」才动作：
     *    运行中/启动中 → [QuickAction.QUICK_STOP]（disarm 归零，可恢复、非锁存）；
     *    已急停 → [QuickAction.NONE]（复位不在锁屏做）；空闲/服务未运行 → [QuickAction.NONE]
     *    （锁屏启动控制明确不在本轮范围）。
     *  - 锁屏 E-STOP 不放 Tile 单击（单击是易误触的粗粒度手势，急停会锁存并需要完整复位流程）；
     *    锁屏 E-STOP 由通知上的「急停」按钮提供（明确的带标签动作）。
     */
    fun tileAction(state: UiState, locked: Boolean): QuickAction {
        if (!locked) return QuickAction.OPEN_OPERATION
        return when {
            state.emergencyStopped -> QuickAction.NONE
            state.armed || state.controlTransition == ControlTransition.STARTING -> QuickAction.QUICK_STOP
            else -> QuickAction.NONE
        }
    }
}
