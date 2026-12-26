package com.motioncontroller.ui.model

import com.motioncontroller.service.ControlTransition
import com.motioncontroller.service.EstopResetPhase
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
    /**
     * 主状态行：控制阶段；运行时为控制侧输出指令（OUTPUT CMD，不代表 APP 上报或设备实测值），
     * 暂停/故障/急停复位失败等异常状态直接作为主标题。
     */
    val headline: String,
    /** 连接行：APP / 设备连接状态。 */
    val connectionLine: String,
    /** 次要行：控制来源（自动/人工接管）+ 有效类别；故障/复位失败时展示原因。 */
    val detailLine: String,
    val tileState: QuickTileState,
)

object QuickControlModel {

    /**
     * 从真实 [UiState] 派生锁屏展示。复用 [ControlModel] 的控制阶段判定（同一状态机，
     * 不允许通知/Tile 另起一套），文案全部来自 [UiStrings]（跟随界面语言设置）。
     *
     * 状态优先级：急停复位失败 / 复位中 / 锁存 → 故障 → 服务未运行 → 启动中 → 识别暂停 →
     * 运行中 → 其他控制阶段。安全相关状态优先，避免被“服务未运行”吞掉。
     */
    fun derive(state: UiState, strings: UiStrings): QuickControlSnapshot {
        val control = ControlModel.derive(state, strings)
        val serviceUp = state.serviceRunning || state.engineLoading
        val faulted = control.phase == ControlPhase.FAULT
        val resetFailed = state.emergencyStopped && state.estopResetPhase == EstopResetPhase.FAILED
        val paused = state.armed && state.recognitionPaused
        val headline = when {
            resetFailed -> strings.quickStatusEstopResetFailed
            state.emergencyStopped && state.estopResetInProgress -> strings.quickStatusEstopResetting
            state.emergencyStopped -> strings.estopLatched
            faulted -> strings.phaseFault
            !serviceUp -> strings.quickTileStopped
            state.engineLoading -> strings.phaseStarting
            paused -> strings.quickStatusPaused
            control.phase == ControlPhase.RUNNING -> fmt(strings.quickStatusRunning, state.currentIntensity)
            else -> strings.controlPhase(control.phase)
        }
        val connectionLine = listOf(
            if (state.appConnected) strings.quickConnAppOn else strings.quickConnAppOff,
            if (state.deviceReady) strings.quickConnDeviceOn else strings.quickConnDeviceOff,
        ).joinToString(" · ")
        val normalDetail = buildList {
            add(
                strings.mappingSource(
                    if (state.manualOverrideActive) MappingSource.MANUAL else MappingSource.AUTO,
                ),
            )
            add(strings.motionClassLabel(state.effectiveClass))
        }.joinToString(" · ")
        // 故障 / 复位失败优先展示真实原因；识别暂停已由主标题表达，不再在详情行重复。
        val detailLine = when {
            resetFailed -> state.estopResetFailure
                ?.let { strings.estopResetFailureText(it) }
                ?: normalDetail
            faulted -> state.engineError?.takeIf { it.isNotBlank() } ?: normalDetail
            else -> normalDetail
        }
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
     * 展开通知的大文本内容。标题已由 NotificationCompat 的 contentTitle 展示，
     * 这里不再重复 headline，只放第二、三行（避免展开后标题出现两次）。
     */
    fun notificationBigText(snap: QuickControlSnapshot): String =
        listOf(snap.connectionLine, snap.detailLine)
            .filter { it.isNotBlank() }
            .joinToString("\n")

    /**
     * Tile 的无障碍内容描述：紧凑 1×1 磁贴只显示图标时，TalkBack 仍能读出应用 + 当前状态 + 连接状态。
     * 纯函数，供 [com.motioncontroller.service.QuickControlTileService] 使用。
     */
    fun tileContentDescription(snap: QuickControlSnapshot, strings: UiStrings): String =
        listOf(strings.appName, snap.headline, snap.connectionLine)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

    /** Tile 的无障碍状态描述（仅当前状态行，避免与内容描述重复朗读连接行）。 */
    fun tileStateDescription(snap: QuickControlSnapshot): String = snap.headline

    /**
     * Tile 渲染签名：只有展示相关字段变化时才调用系统 `updateTile()`（Phase 5.1 Iteration 2）。
     * 刻意不包含 logs / predictionAgeMs 等与磁贴无关的 UiState 字段。
     */
    fun tileRenderKey(snap: QuickControlSnapshot, strings: UiStrings): String =
        listOf(
            snap.tileState.name,
            strings.appName,
            snap.headline,
            tileStateDescription(snap),
            tileContentDescription(snap, strings),
        ).joinToString("|")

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
