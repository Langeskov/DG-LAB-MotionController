package com.motioncontroller.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Phase 6 Stage 6.1：唯一日志环 + 250ms 批量发布（纯 JVM，假时钟）。
 */
class ControllerLogBufferTest {

    @Test
    fun `容量120并保留最后120条且顺序无重复`() {
        val buffer = ControllerLogBuffer()
        (1..150).forEach { buffer.append("line-$it") }
        val snap = buffer.snapshot()
        assertEquals(120, snap.size)
        assertEquals("line-31", snap.first())
        assertEquals("line-150", snap.last())
        assertEquals(120, snap.toSet().size)
        assertEquals((31..150).map { "line-$it" }, snap)
        assertEquals("未 flush 前 published 为空", emptyList<String>(), buffer.published.value)
    }

    @Test
    fun `服务日志与协议日志按真实发生顺序交错`() {
        val buffer = ControllerLogBuffer()
        listOf("P1", "S1", "P2", "S2", "P3").forEach { buffer.append(it) }
        assertEquals(listOf("P1", "S1", "P2", "S2", "P3"), buffer.snapshot())
        assertTrue(buffer.flushNow())
        assertEquals(listOf("P1", "S1", "P2", "S2", "P3"), buffer.published.value)
    }

    @Test
    fun `250ms窗口内多点追加只发布一次且不重复`() {
        val buffer = ControllerLogBuffer()
        buffer.append("P1")
        assertTrue(buffer.flushIfDue(1_000L))
        assertEquals(listOf("P1"), buffer.published.value)

        buffer.append("P2")
        buffer.append("S1")
        buffer.append("P3")
        assertFalse("249ms 未到窗口", buffer.flushIfDue(1_249L))
        assertEquals("窗口内 published 保持旧值", listOf("P1"), buffer.published.value)
        assertTrue("250ms 到期发布整批", buffer.flushIfDue(1_250L))
        assertEquals(listOf("P1", "P2", "S1", "P3"), buffer.published.value)

        // 无新行：不产生新发布、不重复发射同一批。
        assertFalse(buffer.flushIfDue(1_500L))
        assertFalse(buffer.flushNow())
        assertEquals(listOf("P1", "P2", "S1", "P3"), buffer.published.value)
    }

    @Test
    fun `旧累计快照合并缺陷不再复现`() {
        val buffer = ControllerLogBuffer()
        buffer.append("P1")
        assertTrue(buffer.flushIfDue(1_000L))
        buffer.append("P2")
        assertTrue(buffer.flushIfDue(1_250L))
        buffer.append("S_LATE")
        assertTrue(buffer.flushNow())
        // 旧实现会变成 [P1, P1, P2, ...] 且 S_LATE 可能被下一批协议日志冲掉。
        assertEquals(listOf("P1", "P2", "S_LATE"), buffer.snapshot())
        assertEquals(listOf("P1", "P2", "S_LATE"), buffer.published.value)
        buffer.append("P3")
        assertTrue(buffer.flushIfDue(1_500L))
        assertEquals(listOf("P1", "P2", "S_LATE", "P3"), buffer.published.value)
    }

    @Test
    fun `snapshot立即包含未批量发布的最近日志`() {
        val buffer = ControllerLogBuffer()
        buffer.append("A")
        assertTrue(buffer.flushIfDue(1_000L))
        buffer.append("B")
        buffer.append("C")
        assertEquals(listOf("A", "B", "C"), buffer.snapshot())
        assertEquals("published 仍停留在上一批", listOf("A"), buffer.published.value)
    }

    @Test
    fun `flushNow立即发布且不影响常规节拍`() {
        val buffer = ControllerLogBuffer()
        buffer.append("A")
        assertTrue(buffer.flushIfDue(1_000L))
        buffer.append("B")
        assertTrue(buffer.flushNow())
        assertEquals(listOf("A", "B"), buffer.published.value)
        buffer.append("C")
        // 上次常规发布仍是 1000ms；flushNow 不重置它。
        assertFalse(buffer.flushIfDue(1_100L))
        assertTrue(buffer.flushIfDue(1_250L))
        assertEquals(listOf("A", "B", "C"), buffer.published.value)
    }

    @Test
    fun `时钟倒退按未到窗口处理`() {
        val buffer = ControllerLogBuffer()
        buffer.append("A")
        assertTrue(buffer.flushIfDue(5_000L))
        buffer.append("B")
        assertFalse(buffer.flushIfDue(4_000L))
        assertTrue(buffer.flushIfDue(5_250L))
        assertEquals(listOf("A", "B"), buffer.published.value)
    }

    @Test
    fun `clear清空环与已发布状态后可重新使用`() {
        val buffer = ControllerLogBuffer()
        buffer.append("A")
        assertTrue(buffer.flushNow())
        buffer.clear()
        assertEquals(emptyList<String>(), buffer.snapshot())
        assertEquals(emptyList<String>(), buffer.published.value)
        buffer.append("B")
        assertTrue("clear 后首次 flush 不应被旧节拍阻塞", buffer.flushIfDue(1_000L))
        assertEquals(listOf("B"), buffer.published.value)
    }

    @Test
    fun `空行忽略且容量为1时只保留最新行`() {
        val buffer = ControllerLogBuffer(capacity = 1)
        buffer.append("")
        buffer.append("   ")
        buffer.append("A")
        buffer.append("B")
        assertEquals(listOf("B"), buffer.snapshot())
    }

    @Test
    fun `并发追加无异常且环仍受容量约束`() {
        val buffer = ControllerLogBuffer()
        val threads = 4
        val perThread = 300
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val workers = (0 until threads).map { t ->
            Thread {
                ready.countDown()
                go.await(5, TimeUnit.SECONDS)
                repeat(perThread) { i -> buffer.append("t$t-$i") }
            }.also { it.start() }
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        go.countDown()
        workers.forEach { it.join(10_000L) }
        val snap = buffer.snapshot()
        assertEquals(120, snap.size)
        assertEquals(120, snap.toSet().size)
        assertTrue(buffer.flushNow())
        assertEquals(snap, buffer.published.value)
        // 同一线程内的相对顺序必须保持。
        val t0 = snap.filter { it.startsWith("t0-") }
        assertEquals(t0.sortedBy { it.substringAfter('-').toInt() }, t0)
    }
}
