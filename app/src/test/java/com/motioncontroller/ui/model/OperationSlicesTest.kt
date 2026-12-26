package com.motioncontroller.ui.model

import com.motioncontroller.dglab.DglabDevice
import com.motioncontroller.dglab.DglabState
import com.motioncontroller.mapping.MappingConfig
import com.motioncontroller.mapping.WaveConfig
import com.motioncontroller.mapping.WaveShape
import com.motioncontroller.ml.MotionClass
import com.motioncontroller.ml.MotionPipelineStatus
import com.motioncontroller.ml.MotionPrediction
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.i18n.EnUiStrings
import com.motioncontroller.ui.i18n.ZhUiStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 6 Stage 6.3：OPERATION 面板状态切片（纯 JVM）。
 * 重点验证：字段映射与原模型一致；无关 UiState 变化不改变快照（面板可跳过前提）。
 */
class OperationSlicesTest {

    private val strings = EnUiStrings

    private fun connectedLink(
        relay: Boolean = true,
        apps: List<String> = listOf("client-1"),
        devices: List<DglabDevice> = listOf(DglabDevice(slotId = "slot-1", name = "COYOTE_030", type = "1")),
        activeSlot: String? = "slot-1",
    ) = DglabState(
        relayRunning = relay,
        appClientIds = apps,
        devices = devices,
        activeSlotId = activeSlot,
    )

    private fun baseState() = UiState(
        serviceRunning = true,
        armed = true,
        link = connectedLink(),
        pipeline = MotionPipelineStatus(
            running = true,
            modelLoaded = true,
            scalerValid = true,
            gpsAvailable = true,
            gpsEverFix = true,
            gpsSpeedKmh = 42.5f,
            gpsFixAgeMs = 100L,
            bufferedFrames = 150,
            lastInferenceMs = 3,
        ),
        prediction = MotionPrediction(probs = floatArrayOf(0.1f, 0.1f, 0.8f), classIndex = MotionClass.CYCLING.ordinal, timestampMs = 1L),
        stableClass = MotionClass.CYCLING.ordinal,
        effectiveClass = MotionClass.CYCLING.ordinal,
        mapping = MappingConfig(classBase = listOf(0f, 10f, 30f), safetyMax = 60),
        manualOffset = 12.5f,
        targetIntensity = 30,
        currentIntensity = 30,
        wave = WaveConfig(enabled = true, shape = WaveShape.SINE, frequencyHz = 0.8f, depthPercent = 50, durationSec = 0),
        waveActive = true,
        waveGain = 0.75f,
        waveBaseIntensity = 30,
        waveRemainingSec = 0,
        scalerValid = true,
    )

    private fun allSlices(state: UiState, s: com.motioncontroller.ui.i18n.UiStrings = strings): List<Any> {
        val control = ControlModel.derive(state, s)
        return listOf(
            OperationSlices.top(state),
            OperationSlices.alerts(state),
            OperationSlices.speedGauge(state),
            OperationSlices.motion(state, s),
            OperationSlices.controlAuthority(state, s, control),
            OperationSlices.outputProfile(state),
            OperationSlices.startStop(state, s, control),
            OperationSlices.wave(state),
            OperationSlices.readiness(state),
            OperationSlices.emergencyStop(state),
        )
    }

    @Test
    fun `基础切片字段映射正确`() {
        val state = baseState()
        val control = ControlModel.derive(state, strings)
        assertEquals(OperationTopSnapshot(true, true, true), OperationSlices.top(state))
        assertEquals(OperationAlertsSnapshot(false, null, false), OperationSlices.alerts(state))
        assertEquals(SpeedGaugeSnapshot(SpeedModel.derive(state.pipeline), true, false), OperationSlices.speedGauge(state))

        val motion = OperationSlices.motion(state, strings)
        assertEquals("CYCLING", motion.motion.code)
        assertEquals(strings.motionClassLabel(MotionClass.CYCLING.ordinal), motion.label)
        assertFalse(motion.isManual)

        val output = OperationSlices.outputProfile(state)
        assertEquals(OutputModel.derive(state), output.output)
        assertEquals(12.5f, output.manualOffsetValue)
        assertEquals(13, output.output.manualOffset) // 显示值仍按旧模型四舍五入
        assertEquals(40f, output.manualLimit)
        assertEquals(30, output.output.appliedIntensity)

        val wave = OperationSlices.wave(state)
        assertEquals(state.wave, wave.wave)
        assertTrue(wave.active)
        assertEquals(0.75f, wave.gain)
        assertEquals(30, wave.baseIntensity)
        assertEquals(30, wave.targetIntensity)

        val ready = OperationSlices.readiness(state)
        assertTrue(ready.relayRunning && ready.appConnected && ready.deviceReady)
        assertTrue(ready.modelLoaded && ready.pipelineScalerValid && ready.gpsAvailable && ready.gpsEverFix)
        assertFalse(ready.emergencyStopped)

        assertEquals(EmergencyStopSnapshot(false, true), OperationSlices.emergencyStop(state))
        assertEquals(StartStopSnapshot(
            phase = control.phase,
            armed = true,
            startEnabled = control.startEnabled,
            stopEnabled = control.stopEnabled,
            primaryBlocker = control.blockers.firstOrNull(),
            extraBlockersText = null,
            mappingSource = MappingSource.AUTO,
        ), OperationSlices.startStop(state, strings, control))
        assertEquals(ControlAuthoritySnapshot(
            manualClass = null,
            effectiveClass = MotionClass.CYCLING.ordinal,
            armed = true,
            estopLatched = false,
            returnToAutoBlocker = null,
        ), OperationSlices.controlAuthority(state, strings, control))
    }

    @Test
    fun `无关高频与诊断字段变化不改变任何面板快照`() {
        val base = baseState()
        val changed = base.copy(
            // 明确不属于任何 OPERATION 面板的字段
            currentIntensity = 0,
            smoothedProbs = listOf(0.2f, 0.2f, 0.2f),
            restOverrideActive = true,
            predictionAgeMs = 500L, // AUTO 下 authority blocker 不看 age
            scalerValid = false, // 顶层 scalerValid 不用于 Readiness（它看 pipeline.scalerValid）
            address = "ws://192.168.1.5:9998/?tid=abcd1234",
            qrPayload = "https://example.invalid/qr",
            bindHost = "0.0.0.0",
            port = 1234,
            pipeline = base.pipeline.copy(
                gpsFixAgeMs = 9_999L,
                bufferedFrames = 160,
                lastInferenceMs = 99,
                lastError = "noise",
                gyroAvailable = false,
                rotationAvailable = false,
            ),
            link = base.link.copy(
                targetId = "deadbeef",
                queuedOutboundCount = 9,
                droppedOpCount = 3,
                handshakeCount = 12,
                lastError = "noise",
                bindHost = "0.0.0.0",
                port = 1234,
                estopAckReason = "noise",
            ),
            mapping = base.mapping.copy(slewPerSecond = 99f, restOverrideEnabled = false),
            engineLoading = false,
            serviceRunning = true,
        )
        assertEquals("无关字段不得改变任何切片", allSlices(base), allSlices(changed))
    }

    @Test
    fun `targetIntensity变化只影响输出与波形切片`() {
        val base = baseState()
        val changed = base.copy(targetIntensity = 55, waveGain = 0.35f, waveBaseIntensity = 55, waveRemainingSec = 12)
        val control = ControlModel.derive(base, strings)
        val controlChanged = ControlModel.derive(changed, strings)
        assertEquals(OperationSlices.top(base), OperationSlices.top(changed))
        assertEquals(OperationSlices.alerts(base), OperationSlices.alerts(changed))
        assertEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(changed))
        assertEquals(OperationSlices.motion(base, strings), OperationSlices.motion(changed, strings))
        assertEquals(OperationSlices.controlAuthority(base, strings, control), OperationSlices.controlAuthority(changed, strings, controlChanged))
        assertEquals(OperationSlices.startStop(base, strings, control), OperationSlices.startStop(changed, strings, controlChanged))
        assertEquals(OperationSlices.readiness(base), OperationSlices.readiness(changed))
        assertEquals(OperationSlices.emergencyStop(base), OperationSlices.emergencyStop(changed))

        val out = OperationSlices.outputProfile(changed)
        assertNotEquals(OperationSlices.outputProfile(base), out)
        assertEquals(55, out.output.appliedIntensity)
        assertNotEquals(OperationSlices.wave(base), OperationSlices.wave(changed))
    }

    @Test
    fun `manualOffset变化只影响输出面板且保留原始Float`() {
        val base = baseState()
        val changed = base.copy(manualOffset = 20.25f)
        assertEquals(OperationSlices.top(base), OperationSlices.top(changed))
        assertEquals(OperationSlices.wave(base), OperationSlices.wave(changed))
        assertEquals(OperationSlices.readiness(base), OperationSlices.readiness(changed))
        assertEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(changed))
        assertEquals(OperationSlices.motion(base, strings), OperationSlices.motion(changed, strings))
        val out = OperationSlices.outputProfile(changed)
        assertEquals(20.25f, out.manualOffsetValue)
        assertEquals(20, out.output.manualOffset)
        assertNotEquals(OperationSlices.outputProfile(base), out)
    }

    @Test
    fun `GPS速度与管线诊断字段的依赖边界`() {
        val base = baseState()
        val faster = base.copy(pipeline = base.pipeline.copy(gpsSpeedKmh = 80f))
        assertEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(base))
        assertNotEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(faster))
        assertEquals("速度变化不应改变 Readiness", OperationSlices.readiness(base), OperationSlices.readiness(faster))
        assertEquals(OperationSlices.outputProfile(base), OperationSlices.outputProfile(faster))
        assertEquals(OperationSlices.wave(base), OperationSlices.wave(faster))

        val diagNoise = base.copy(pipeline = base.pipeline.copy(gpsFixAgeMs = 4_000L, bufferedFrames = 160, lastInferenceMs = 33))
        assertEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(diagNoise))
        assertEquals(OperationSlices.readiness(base), OperationSlices.readiness(diagNoise))

        val pipelineScalerBad = base.copy(pipeline = base.pipeline.copy(scalerValid = false))
        assertNotEquals(OperationSlices.readiness(base), OperationSlices.readiness(pipelineScalerBad))
        assertFalse(OperationSlices.readiness(pipelineScalerBad).pipelineScalerValid)
    }

    @Test
    fun `manualClass切换影响运动与权威与输出与启动来源`() {
        val base = baseState()
        val manual = base.copy(manualClass = MotionClass.WALKING.ordinal, effectiveClass = MotionClass.WALKING.ordinal)
        val motion = OperationSlices.motion(manual, strings)
        assertTrue(motion.isManual)
        assertEquals("WALKING", motion.motion.code)
        val authority = OperationSlices.controlAuthority(manual, strings, ControlModel.derive(manual, strings))
        assertEquals(MotionClass.WALKING.ordinal, authority.manualClass)
        assertEquals(MappingSource.MANUAL, OperationSlices.outputProfile(manual).output.source)
        assertEquals(MappingSource.MANUAL, OperationSlices.startStop(manual, strings).mappingSource)

        assertEquals(OperationSlices.top(base), OperationSlices.top(manual))
        assertEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(manual))
        assertEquals(OperationSlices.readiness(base), OperationSlices.readiness(manual))
        assertEquals(OperationSlices.wave(base), OperationSlices.wave(manual))
        assertEquals(OperationSlices.emergencyStop(base), OperationSlices.emergencyStop(manual))
    }

    @Test
    fun `MANUAL归还阻断只在阈值或状态变化时改变`() {
        val base = baseState().copy(manualClass = MotionClass.WALKING.ordinal)
        val fresh = base.copy(predictionAgeMs = 100L)
        val recent = base.copy(predictionAgeMs = 2_999L)
        val stale = base.copy(predictionAgeMs = 3_001L)
        assertNull(OperationSlices.controlAuthority(fresh, strings, ControlModel.derive(fresh, strings)).returnToAutoBlocker)
        assertEquals(
            OperationSlices.controlAuthority(fresh, strings, ControlModel.derive(fresh, strings)),
            OperationSlices.controlAuthority(recent, strings, ControlModel.derive(recent, strings)),
        )
        val staleBlocker = OperationSlices.controlAuthority(stale, strings, ControlModel.derive(stale, strings)).returnToAutoBlocker
        assertEquals(ControlModel.returnToAutoBlocker(stale, strings), staleBlocker)
        assertNotEquals(
            OperationSlices.controlAuthority(fresh, strings, ControlModel.derive(fresh, strings)),
            OperationSlices.controlAuthority(stale, strings, ControlModel.derive(stale, strings)),
        )

        // 仅替换非 null prediction 内容/概率 → 快照不变（只判 null）。
        val anotherPrediction = base.copy(
            prediction = MotionPrediction(probs = floatArrayOf(0.4f, 0.3f, 0.3f), classIndex = 0, timestampMs = 99L),
        )
        assertEquals(
            OperationSlices.controlAuthority(fresh, strings, ControlModel.derive(fresh, strings)),
            OperationSlices.controlAuthority(anotherPrediction.copy(predictionAgeMs = 100L), strings, ControlModel.derive(anotherPrediction.copy(predictionAgeMs = 100L), strings)),
        )
        // prediction null 时出现阻断。
        val noPrediction = fresh.copy(prediction = null)
        assertEquals(
            strings.autoBlockerNoResult,
            OperationSlices.controlAuthority(noPrediction, strings, ControlModel.derive(noPrediction, strings)).returnToAutoBlocker,
        )
    }

    @Test
    fun `急停状态传播到所有安全相关切片`() {
        val base = baseState()
        val estop = base.copy(emergencyStopped = true, armed = false)
        val control = ControlModel.derive(estop, strings)
        assertEquals(OperationTopSnapshot(true, true, true), OperationSlices.top(estop))
        assertNotEquals(OperationSlices.speedGauge(base), OperationSlices.speedGauge(estop))
        val authority = OperationSlices.controlAuthority(estop, strings, control)
        assertTrue(authority.estopLatched)
        assertTrue(OperationSlices.outputProfile(estop).output.estopLatched)
        val startStop = OperationSlices.startStop(estop, strings, control)
        assertEquals(ControlPhase.ESTOP_LATCHED, startStop.phase)
        assertFalse(startStop.startEnabled)
        assertFalse(startStop.stopEnabled)
        assertTrue(OperationSlices.wave(estop).estopLatched)
        assertTrue(OperationSlices.readiness(estop).emergencyStopped)
        assertTrue(OperationSlices.emergencyStop(estop).emergencyStopped)
    }

    @Test
    fun `StartStop聚合多个阻塞原因并保持mapping来源`() {
        val state = baseState().copy(
            armed = false,
            link = connectedLink(relay = false, apps = emptyList(), devices = emptyList(), activeSlot = null),
        )
        val control = ControlModel.derive(state, strings)
        val snap = OperationSlices.startStop(state, strings, control)
        assertEquals(control.blockers.firstOrNull(), snap.primaryBlocker)
        assertEquals(control.blockers.drop(1).joinToString(" · "), snap.extraBlockersText)
        assertEquals(3, control.blockers.size)
        assertFalse(snap.startEnabled)
        assertFalse(snap.stopEnabled)

        val single = baseState().copy(armed = false, serviceRunning = false)
        val singleSnap = OperationSlices.startStop(single, strings, ControlModel.derive(single, strings))
        assertNull("单阻塞不显示额外行", singleSnap.extraBlockersText)
        assertEquals(strings.blockerServiceOffline, singleSnap.primaryBlocker)
    }

    @Test
    fun `语言切换只改变本地化文案不改数值状态`() {
        val manualStale = baseState().copy(manualClass = MotionClass.WALKING.ordinal, predictionAgeMs = 3_500L)
        val en = manualStale
        val enControl = ControlModel.derive(en, EnUiStrings)
        val zhControl = ControlModel.derive(en, ZhUiStrings)
        val enMotion = OperationSlices.motion(en, EnUiStrings)
        val zhMotion = OperationSlices.motion(en, ZhUiStrings)
        assertNotEquals(enMotion.label, zhMotion.label)
        assertEquals(enMotion.motion, zhMotion.motion)
        assertNotEquals(
            OperationSlices.controlAuthority(en, EnUiStrings, enControl).returnToAutoBlocker,
            OperationSlices.controlAuthority(en, ZhUiStrings, zhControl).returnToAutoBlocker,
        )
        assertEquals(OperationSlices.top(en), OperationSlices.top(en))
        assertEquals(OperationSlices.speedGauge(en), OperationSlices.speedGauge(en))
        assertEquals(OperationSlices.outputProfile(en), OperationSlices.outputProfile(en))
        assertEquals(OperationSlices.readiness(en), OperationSlices.readiness(en))

        val offlineEn = baseState().copy(serviceRunning = false, armed = false)
        assertNotEquals(
            OperationSlices.startStop(offlineEn, EnUiStrings).primaryBlocker,
            OperationSlices.startStop(offlineEn, ZhUiStrings).primaryBlocker,
        )
    }
}
