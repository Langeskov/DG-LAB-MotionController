package com.motioncontroller.service

import com.motioncontroller.mapping.MappingConfig
import com.motioncontroller.mapping.MappingJson
import com.motioncontroller.mapping.MappingSnapshot
import com.motioncontroller.mapping.WaveConfig
import com.motioncontroller.mapping.WaveShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 6 Stage 6.2：250ms 尾沿去抖、单 pending、generation 守卫、强制 flush、最新完整快照。
 */
class MappingPersistDebouncerTest {

    private class FakeTimer : MappingPersistDebouncer.Timer {
        data class Entry(
            val delayMs: Long,
            val onDue: () -> Unit,
            var cancelled: Boolean = false,
        )

        val entries = mutableListOf<Entry>()

        override fun schedule(delayMs: Long, onDue: () -> Unit): MappingPersistDebouncer.Cancellable {
            val entry = Entry(delayMs, onDue)
            entries += entry
            return MappingPersistDebouncer.Cancellable { entry.cancelled = true }
        }

        /** 模拟定时器到期（即使旧 entry 被 cancel 也手动调用 onDue，验证 generation 守卫）。 */
        fun fire(entry: Entry) = entry.onDue()
    }

    private val customConfig = MappingConfig(
        classBase = listOf(1f, 12f, 23f),
        manualLimit = 25f,
        safetyMax = 80,
        switchWindows = 3,
        probEma = 0.5f,
        slewPerSecond = 25f,
        slewDownPerSecond = 90f,
        restOverrideEnabled = false,
        restGyroThreshold = 0.03f,
        restAccStdThreshold = 0.07f,
        restWindows = 3,
        restOverrideClasses = setOf(1, 2),
    )
    private val customWave = WaveConfig(
        enabled = true,
        shape = WaveShape.BURST,
        frequencyHz = 1.25f,
        depthPercent = 80,
        durationSec = 60,
    )

    private fun newHarness(
        initial: MappingSnapshot = MappingSnapshot(customConfig, 7f, customWave),
    ): Harness {
        val timer = FakeTimer()
        val writes = mutableListOf<MappingSnapshot>()
        var state = initial
        val debouncer = MappingPersistDebouncer(
            debounceMs = 250L,
            timer = timer,
            snapshot = { state },
            write = { writes += it },
        )
        return Harness(debouncer, timer, writes, { state = it }, { state })
    }

    private data class Harness(
        val debouncer: MappingPersistDebouncer,
        val timer: FakeTimer,
        val writes: MutableList<MappingSnapshot>,
        val setState: (MappingSnapshot) -> Unit,
        val getState: () -> MappingSnapshot,
    )

    @Test
    fun `连续变更只在250ms尾沿落盘一次`() {
        val h = newHarness()
        repeat(12) { i ->
            h.setState(h.getState().copy(manualOffset = i.toFloat()))
            h.debouncer.onChanged()
        }
        assertTrue(h.writes.isEmpty())
        assertEquals(12, h.timer.entries.size)
        assertTrue(h.timer.entries.dropLast(1).all { it.cancelled })
        assertEquals(250L, h.timer.entries.last().delayMs)
        assertFalse(h.timer.entries.last().cancelled)

        h.timer.fire(h.timer.entries.last())
        assertEquals(1, h.writes.size)
        assertEquals(11f, h.writes.single().manualOffset)
        assertFalse(h.debouncer.hasPending)
    }

    @Test
    fun `旧generation即使被手动触发也无效`() {
        val h = newHarness()
        h.setState(h.getState().copy(manualOffset = 10f))
        h.debouncer.onChanged()
        val old = h.timer.entries.last()
        h.setState(h.getState().copy(manualOffset = 20f))
        h.debouncer.onChanged()
        val latest = h.timer.entries.last()
        assertTrue(old.cancelled)

        h.timer.fire(old)
        assertTrue("旧 generation 不得写入", h.writes.isEmpty())
        h.timer.fire(latest)
        assertEquals(1, h.writes.size)
        assertEquals(20f, h.writes.single().manualOffset)
    }

    @Test
    fun `flush立即写最新值并取消待执行定时器`() {
        val h = newHarness()
        repeat(3) { i ->
            h.setState(h.getState().copy(manualOffset = (i + 1) * 10f))
            h.debouncer.onChanged()
        }
        val pendingEntry = h.timer.entries.last()
        assertTrue(h.debouncer.flush())
        assertEquals(1, h.writes.size)
        assertEquals(30f, h.writes.single().manualOffset)
        assertTrue(pendingEntry.cancelled)
        h.timer.fire(pendingEntry)
        assertEquals("flush 后旧定时器不得重复写", 1, h.writes.size)
        assertFalse(h.debouncer.hasPending)
    }

    @Test
    fun `无dirty时flush不重复写且之后新编辑重新开始窗口`() {
        val h = newHarness()
        h.debouncer.onChanged()
        assertTrue(h.debouncer.flush())
        assertFalse("无 dirty 不重复写", h.debouncer.flush())
        assertEquals(1, h.writes.size)

        h.setState(h.getState().copy(manualOffset = 99f))
        h.debouncer.onChanged()
        assertTrue(h.debouncer.hasPending)
        h.timer.fire(h.timer.entries.last())
        assertEquals(2, h.writes.size)
        assertEquals(99f, h.writes.last().manualOffset)
    }

    @Test
    fun `写盘取写时刻最新快照而不是onChanged时旧值`() {
        val h = newHarness(MappingSnapshot(customConfig, 1f, customWave))
        h.debouncer.onChanged()
        // 没有新的 onChanged：模拟其他字段直接在底层状态更新（例如到期自动关闭）。
        h.setState(h.getState().copy(manualOffset = 2f, wave = customWave.copy(enabled = false)))
        h.timer.fire(h.timer.entries.last())
        assertEquals(1, h.writes.size)
        assertEquals(2f, h.writes.single().manualOffset)
        assertFalse(h.writes.single().wave.enabled)
    }

    @Test
    fun `多字段合并保存不丢配置与波形`() {
        val h = newHarness()
        h.setState(h.getState().copy(manualOffset = 12f))
        h.debouncer.onChanged()
        assertTrue(h.debouncer.flush())
        var saved = h.writes.last()
        assertEquals(customConfig, saved.config)
        assertEquals(12f, saved.manualOffset)
        assertEquals(customWave, saved.wave)

        h.setState(
            MappingSnapshot(
                config = customConfig.copy(safetyMax = 55),
                manualOffset = 3f,
                wave = customWave.copy(frequencyHz = 0.7f, depthPercent = 20),
            ),
        )
        h.debouncer.onChanged()
        h.timer.fire(h.timer.entries.last())
        saved = h.writes.last()
        assertEquals(2, h.writes.size)
        assertEquals(55, saved.config.safetyMax)
        assertEquals(customConfig.classBase, saved.config.classBase)
        assertEquals(setOf(1, 2), saved.config.restOverrideClasses)
        assertEquals(3f, saved.manualOffset)
        assertEquals(0.7f, saved.wave.frequencyHz)
        assertEquals(20, saved.wave.depthPercent)
        assertEquals(WaveShape.BURST, saved.wave.shape)
        assertEquals(60, saved.wave.durationSec)
        // JSON 往返仍保持完整字段（不改变 schema）。
        val decoded = MappingJson.decode(MappingJson.encode(saved))
        assertEquals(saved.config.safetyMax, decoded.config.safetyMax)
        assertEquals(saved.manualOffset, decoded.manualOffset)
        assertEquals(saved.wave.frequencyHz, decoded.wave.frequencyHz)
        assertEquals(saved.wave.depthPercent, decoded.wave.depthPercent)
        assertEquals(saved.wave.shape, decoded.wave.shape)
    }

    @Test
    fun `wave到期自动关闭与并发偏移合并且旧disabled不覆盖新启用`() {
        val h = newHarness()
        // 到期自动关闭 + 同时拖动 offset：最终一次写入应同时包含 disabled 和新 offset。
        h.setState(h.getState().copy(wave = customWave.copy(enabled = false)))
        h.debouncer.onChanged()
        h.setState(h.getState().copy(manualOffset = 15f))
        h.debouncer.onChanged()
        h.timer.fire(h.timer.entries.last())
        assertEquals(1, h.writes.size)
        assertEquals(15f, h.writes.single().manualOffset)
        assertFalse(h.writes.single().wave.enabled)
        assertEquals(customWave.copy(enabled = false), h.writes.single().wave)

        // 到期 disabled 之后用户立刻重新启用并改频率：最终写入以最新用户配置为准。
        h.setState(h.getState().copy(wave = customWave.copy(enabled = true, frequencyHz = 1.1f)))
        h.debouncer.onChanged()
        assertTrue(h.debouncer.flush())
        val saved = h.writes.last()
        assertTrue(saved.wave.enabled)
        assertEquals(1.1f, saved.wave.frequencyHz)
        assertEquals(15f, saved.manualOffset)
        assertEquals(customConfig, saved.config)
    }

    @Test
    fun `flush与已排队定时器竞态只写一次`() {
        val h = newHarness()
        h.setState(h.getState().copy(manualOffset = 5f))
        h.debouncer.onChanged()
        val entry = h.timer.entries.last()
        assertTrue(h.debouncer.flush())
        h.timer.fire(entry)
        assertFalse("已 flush 且旧定时器无效后不应再有 dirty", h.debouncer.flush())
        assertEquals(1, h.writes.size)
        assertEquals(5f, h.writes.single().manualOffset)
    }
}
