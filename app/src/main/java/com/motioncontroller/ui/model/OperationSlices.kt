package com.motioncontroller.ui.model

import com.motioncontroller.mapping.WaveConfig
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.i18n.UiStrings

/**
 * OPERATION 各面板的状态切片（Phase 6 Stage 6.3，纯 JVM 可测）。
 *
 * 目的：让每个子面板只接收自己真正读取的字段（稳定 data class、无 List/Array/UiState/prediction），
 * 无关 UiState 变化不会改变对应快照，从而配合稳定回调跳过该面板的重组。
 *
 * 这些类型全部是**只读投影**，不持有业务状态、不改变任何控制/映射/安全判定；公式仍复用
 * [ControlModel] / [SpeedModel] / [MotionDisplayModel] / [OutputModel]。
 */

data class OperationTopSnapshot(
    val relayRunning: Boolean,
    val appConnected: Boolean,
    val deviceReady: Boolean,
)

data class OperationAlertsSnapshot(
    val recognitionPausedWhileArmed: Boolean,
    val engineError: String?,
    val estopUnverifiedWhileDisarmed: Boolean,
)

data class SpeedGaugeSnapshot(
    val speed: SpeedSnapshot,
    val armed: Boolean,
    val recognitionPaused: Boolean,
)

data class MotionModeSnapshot(
    val motion: MotionDisplay,
    /** 已本地化文案：可用→motionClassLabel，否则 waitingForRecognition（与旧 OperationScreen 顶层一致）。 */
    val label: String,
    val isManual: Boolean,
)

data class ControlAuthoritySnapshot(
    val manualClass: Int?,
    val effectiveClass: Int,
    val armed: Boolean,
    val estopLatched: Boolean,
    val returnToAutoBlocker: String?,
)

data class OutputProfilePanelSnapshot(
    val output: OutputProfileSnapshot,
    /** 原始 Float（不是 output.manualOffset 的 rounded Int）：滑杆/草稿 remember key 与初值。 */
    val manualOffsetValue: Float,
    /** 原始 Float（不是 output.manualOffsetLimit 的 Int）：Slider valueRange。 */
    val manualLimit: Float,
)

data class StartStopSnapshot(
    val phase: ControlPhase,
    val armed: Boolean,
    val startEnabled: Boolean,
    val stopEnabled: Boolean,
    val primaryBlocker: String?,
    val extraBlockersText: String?,
    val mappingSource: MappingSource,
)

data class WavePanelSnapshot(
    val wave: WaveConfig,
    val active: Boolean,
    val estopLatched: Boolean,
    val armed: Boolean,
    val gain: Float,
    val baseIntensity: Int,
    val targetIntensity: Int,
    val remainingSec: Int,
)

data class ReadinessSnapshot(
    val relayRunning: Boolean,
    val appConnected: Boolean,
    val deviceReady: Boolean,
    val modelLoaded: Boolean,
    /** 注意：pipeline.scalerValid（不是顶层 UiState.scalerValid）。 */
    val pipelineScalerValid: Boolean,
    val gpsAvailable: Boolean,
    val gpsEverFix: Boolean,
    val emergencyStopped: Boolean,
)

data class EmergencyStopSnapshot(
    val emergencyStopped: Boolean,
    val relayRunning: Boolean,
)

object OperationSlices {

    fun top(state: UiState): OperationTopSnapshot = OperationTopSnapshot(
        relayRunning = state.link.relayRunning,
        appConnected = state.appConnected,
        deviceReady = state.deviceReady,
    )

    fun alerts(state: UiState): OperationAlertsSnapshot = OperationAlertsSnapshot(
        recognitionPausedWhileArmed = state.recognitionPaused && state.armed,
        engineError = state.engineError,
        estopUnverifiedWhileDisarmed = state.estopDeviceStopUnverified && !state.armed,
    )

    fun speedGauge(state: UiState): SpeedGaugeSnapshot = SpeedGaugeSnapshot(
        speed = SpeedModel.derive(state.pipeline),
        armed = state.armed,
        recognitionPaused = state.recognitionPaused,
    )

    fun motion(state: UiState, strings: UiStrings): MotionModeSnapshot {
        val motion = MotionDisplayModel.effective(state)
        return MotionModeSnapshot(
            motion = motion,
            label = if (motion.available) {
                strings.motionClassLabel(motion.classIndex)
            } else {
                strings.waitingForRecognition
            },
            isManual = state.manualClass != null,
        )
    }

    fun controlAuthority(
        state: UiState,
        strings: UiStrings,
        control: ControlSnapshot = ControlModel.derive(state, strings),
    ): ControlAuthoritySnapshot = ControlAuthoritySnapshot(
        manualClass = state.manualClass,
        effectiveClass = state.effectiveClass,
        armed = state.armed,
        estopLatched = control.phase == ControlPhase.ESTOP_LATCHED,
        returnToAutoBlocker = ControlModel.returnToAutoBlocker(state, strings),
    )

    fun outputProfile(state: UiState): OutputProfilePanelSnapshot = OutputProfilePanelSnapshot(
        output = OutputModel.derive(state),
        manualOffsetValue = state.manualOffset,
        manualLimit = state.mapping.manualLimit,
    )

    fun startStop(
        state: UiState,
        strings: UiStrings,
        control: ControlSnapshot = ControlModel.derive(state, strings),
    ): StartStopSnapshot = StartStopSnapshot(
        phase = control.phase,
        armed = state.armed,
        startEnabled = control.startEnabled,
        stopEnabled = control.stopEnabled,
        primaryBlocker = control.blockers.firstOrNull(),
        extraBlockersText = if (!control.startEnabled && control.blockers.size > 1) {
            control.blockers.drop(1).joinToString(" · ")
        } else {
            null
        },
        mappingSource = if (state.manualClass != null) MappingSource.MANUAL else MappingSource.AUTO,
    )

    fun wave(state: UiState): WavePanelSnapshot = WavePanelSnapshot(
        wave = state.wave,
        active = state.waveActive,
        estopLatched = state.emergencyStopped,
        armed = state.armed,
        gain = state.waveGain,
        baseIntensity = state.waveBaseIntensity,
        targetIntensity = state.targetIntensity,
        remainingSec = state.waveRemainingSec,
    )

    fun readiness(state: UiState): ReadinessSnapshot = ReadinessSnapshot(
        relayRunning = state.link.relayRunning,
        appConnected = state.appConnected,
        deviceReady = state.deviceReady,
        modelLoaded = state.pipeline.modelLoaded,
        pipelineScalerValid = state.pipeline.scalerValid,
        gpsAvailable = state.pipeline.gpsAvailable,
        gpsEverFix = state.pipeline.gpsEverFix,
        emergencyStopped = state.emergencyStopped,
    )

    fun emergencyStop(state: UiState): EmergencyStopSnapshot = EmergencyStopSnapshot(
        emergencyStopped = state.emergencyStopped,
        relayRunning = state.link.relayRunning,
    )
}
