package com.motioncontroller.dglab

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Phase 6 Stage 6.1 / Phase 7：V4Link(logSink=...) 逐行输出日志到唯一展示环，
 * 且停止阶段的日志仍能被 sink 收到（旧 collector 已取消会丢失）。
 * Phase 7 已删除旧 `logLines` 兼容 flow/环形缓冲，本测试只验证唯一 sink 路径。
 */
class V4LogSinkTest {

    private var link: V4Link? = null

    @After
    fun tearDown() {
        link?.stop()
        link = null
    }

    @Test
    fun `协议与停止阶段日志逐行进入sink`() {
        val received = CopyOnWriteArrayList<String>()
        val link = V4Link(logSink = { received.add(it) }).also { this.link = it }
        link.start("127.0.0.1", 0)
        val started = awaitState(link) { it.relayRunning && it.targetId.isNotBlank() }
        val app = FakeDglabApp(URI(link.clientUrl()))
        try {
            assertTrue("假 APP 连接中继失败", app.connectBlocking(FakeDglabApp.TIMEOUT_MS, TimeUnit.MILLISECONDS))
            app.awaitFrame { it.str("type") == "controller_attached" }
            awaitCondition("应收到 APP 接入/握手相关协议日志") {
                received.any { "APP 接入" in it || "中继启动" in it }
            }
            val timestamp = Regex("^\\d{2}:\\d{2}:\\d{2}\\.\\d{3} .+")
            assertTrue("每行应带 HH:mm:ss.SSS 前缀: ${received.firstOrNull()}", received.all { timestamp.matches(it) })
            // 日志文本仍保持关键协议诊断信息。
            awaitCondition("应收到 APP 接入日志") { received.any { "APP 接入 clientId=" in it } }
        } finally {
            app.closeQuietly()
        }
        // 生产路径没有日志 collector；停止阶段日志必须仍进入 sink。
        link.stop()
        awaitCondition("停止阶段日志不应因 collector 取消而丢失") { received.any { "中继已停止" in it } }
        assertTrue("停止后 sink 仍仅保留一次停止日志", received.count { "中继已停止" in it } == 1)
    }

    private fun awaitCondition(message: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (runCatching(predicate).getOrDefault(false)) return
            Thread.sleep(20)
        }
        throw AssertionError("等待条件超时: $message")
    }

    private fun awaitState(
        link: V4Link,
        timeoutMs: Long = 5_000L,
        predicate: (DglabState) -> Boolean,
    ): DglabState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val st = link.state.value
            if (predicate(st)) return st
            Thread.sleep(20)
        }
        throw AssertionError("等待状态超时: ${link.state.value}")
    }
}
