package com.motioncontroller.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 展示诊断日志的唯一环形缓冲 + 批量发布器（Phase 6 Stage 6.1）。
 *
 * - **唯一副本**：Service 日志与 V4/中继协议日志都按实际发生顺序 `append` 到同一个 120 行环；
 *   不再让 V4Controller 的 200 行累计快照与 Service 副本反复拼接（旧实现会重复历史行、冲掉服务日志）。
 * - **不进入 UiState**：`append` 只做 O(1) 追加 + dirty 标记，不复制列表、不发射；
 *   `published` 由 Service 的 250ms 节拍调用 [flushIfDue] 批量发布（密集日志最多约 4 次/s）。
 * - **同步快照**：复制日志/导出诊断使用 [snapshot]，始终包含尚未到批量窗口的最新行。
 * - 纯 JVM（无 Android 依赖），时钟由调用者注入，便于确定性单测。
 */
class ControllerLogBuffer(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val flushIntervalMs: Long = DEFAULT_FLUSH_INTERVAL_MS,
) {
    init {
        require(capacity > 0) { "capacity must be > 0" }
        require(flushIntervalMs >= 0L) { "flushIntervalMs must be >= 0" }
    }

    private val lock = Any()
    private val ring = ArrayDeque<String>(capacity)
    private var dirty = false
    private var lastFlushAtMs: Long? = null
    private val _published = MutableStateFlow<List<String>>(emptyList())

    /** 批量发布的不可变快照（旧→新，≤ capacity）。只在 flushIfDue/flushNow/clear 时变化。 */
    val published: StateFlow<List<String>> = _published

    /** 追加一行完整日志（已含展示时间戳前缀）。只入环 + 标脏，不复制、不发射。 */
    fun append(line: String) {
        if (line.isBlank()) return
        synchronized(lock) {
            ring.addLast(line)
            while (ring.size > capacity) ring.removeFirst()
            dirty = true
        }
    }

    /** 供复制/导出按需同步读取最新完整日志（含尚未批量发布的最近行）。 */
    fun snapshot(): List<String> = synchronized(lock) { ring.toList() }

    /**
     * 到 250ms 窗口才发布；无新行或未到间隔返回 false，不产生新 List、不发射 StateFlow。
     * @param nowMs 单调时钟（Service 传 `SystemClock.elapsedRealtime()`；测试传假时钟）
     */
    fun flushIfDue(nowMs: Long): Boolean = publish(nowMs, force = false)

    /** 强制发布当前待发布行（Service onDestroy 收尾/测试用）；不改变常规节拍的上次发布时间。 */
    fun flushNow(): Boolean = publish(nowMs = 0L, force = true)

    private fun publish(nowMs: Long, force: Boolean): Boolean {
        val snapshot: List<String>
        synchronized(lock) {
            if (!dirty) return false
            val last = lastFlushAtMs
            if (!force && flushIntervalMs > 0L && last != null && nowMs - last < flushIntervalMs) {
                return false
            }
            snapshot = ring.toList()
            dirty = false
            if (!force) lastFlushAtMs = nowMs
        }
        // 锁外发布，避免观察者回调在持有缓冲锁时执行。
        _published.value = snapshot
        return true
    }

    /** 清空环与已发布状态（显式重置；Service 正常 onDestroy 不使用，保留最后快照给收尾观察者）。 */
    fun clear() {
        synchronized(lock) {
            ring.clear()
            dirty = false
            lastFlushAtMs = null
        }
        _published.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 120
        const val DEFAULT_FLUSH_INTERVAL_MS = 250L
    }
}
