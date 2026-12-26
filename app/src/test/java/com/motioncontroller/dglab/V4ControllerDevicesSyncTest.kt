package com.motioncontroller.dglab

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.util.concurrent.TimeUnit

class V4ControllerDevicesSyncTest {

    private var controller: V4Controller? = null

    @After
    fun tearDown() {
        runCatching { controller?.stop() }
        controller = null
    }

    @Test
    fun missingSnapshotTriggersDevicesGetRetryAndStopsAfterSnapshot() {
        val logs = java.util.Collections.synchronizedList(ArrayList<String>())
        val ctl = V4Controller(
            tickMs = 20,
            opIntervalMs = 1_000,
            devicesGetRetryMs = 120,
            devicesGetMaxRetries = 3,
            logSink = logs::add,
        ).also { controller = it }
        ctl.start("127.0.0.1", 0)
        val started = awaitState(ctl) { it.relayRunning && it.targetId.isNotBlank() }
        val app = FakeDglabApp(URI("ws://127.0.0.1:${started.port}/?tid=${started.targetId}"))
        try {
            assertTrue(app.connectBlocking(FakeDglabApp.TIMEOUT_MS, TimeUnit.MILLISECONDS))
            app.awaitFrame { it.str("type") == "controller_attached" }

            // 不发送 devices.snapshot：初次 devices.get 之后应按 120ms 重试。
            val first = awaitDevicesGet(app)
            assertNotNull("初次 attach 后应发送 devices.get", first)
            val retry1 = awaitDevicesGet(app)
            assertNotNull("未收到设备快照时应重试 devices.get", retry1)
            assertTrue(
                "重试日志应包含未收到设备快照提示，实际=${logs.toList()}",
                logs.any { it.contains("devices.get 未收到设备快照，重试 #1/3") },
            )

            // 首帧迟到/恢复：收到 snapshot 后应结束重试并恢复设备状态。
            app.sendEvent("devices.snapshot", snapshotEvent())
            awaitState(ctl) { it.activeSlotId == "sync-slot" && it.devices.any { d -> d.connected } }
            val afterSnapshot = pollDevicesGet(app, 450)
            assertNull("收到设备快照后不应继续重发 devices.get", afterSnapshot)
        } finally {
            app.closeQuietly()
        }
    }

    private fun awaitDevicesGet(app: FakeDglabApp): JsonObject? {
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            val frame = app.pollFrame(120) ?: continue
            val data = frame.messageData() ?: continue
            if (data.str("t") == "req" && data.str("m") == "devices.get") return data
        }
        return null
    }

    private fun pollDevicesGet(app: FakeDglabApp, timeoutMs: Long): JsonObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val frame = app.pollFrame(60) ?: continue
            val data = frame.messageData() ?: continue
            if (data.str("t") == "req" && data.str("m") == "devices.get") return data
        }
        return null
    }

    private fun snapshotEvent(): JsonObject = buildJsonObject {
        put("devices", buildJsonArray {
            add(buildJsonObject {
                put("slotId", "sync-slot")
                put("name", "COYOTE")
                put("type", "COYOTE_030")
                put("props", buildJsonObject {
                    put("connectState", "connected")
                    put("intensityA", 0)
                    put("intensityB", 0)
                })
                put("slotState", buildJsonObject { put("hasDevice", true) })
            })
        })
    }

    private fun awaitState(
        ctl: V4Controller,
        timeoutMs: Long = 5_000,
        predicate: (DglabState) -> Boolean,
    ): DglabState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val snapshot = ctl.state.value
            if (predicate(snapshot)) return snapshot
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("等待状态超时（${timeoutMs}ms），最后状态=$snapshot")
            }
            Thread.sleep(20)
        }
    }
}
