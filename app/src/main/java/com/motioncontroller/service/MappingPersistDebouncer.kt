package com.motioncontroller.service

import com.motioncontroller.mapping.MappingSnapshot

/**
 * 映射/波形持久化的单 pending 尾沿去抖器（Phase 6 Stage 6.2，纯 JVM 可测）。
 *
 * 不变量：
 *  - 同一时刻最多一个待执行保存；新变更取消旧定时器并重置 250ms 窗口；
 *  - 写入时在 [snapshot] 中读取**写时刻最新完整快照**（mapper config + offset + wave config），
 *    不缓存任何 onChanged 时的旧值，因此不会用旧快照覆盖其他并发变化的字段；
 *  - [flush] 取消定时器并同步写最新值（STOP/E-STOP/引擎停止/onDestroy/滑杆结束）；
 *  - 回调（snapshot/write）在去抖器锁内执行，保证两次写盘不会乱序；调用方不得在持有
 *    mapperLock 时调用本类方法（固定锁顺序：debouncer.lock → mapperLock（短）→ persistLock）。
 */
internal class MappingPersistDebouncer(
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val timer: Timer,
    private val snapshot: () -> MappingSnapshot,
    private val write: (MappingSnapshot) -> Unit,
) {
    fun interface Cancellable {
        fun cancel()
    }

    fun interface Timer {
        /** 在 delayMs 后调用 onDue；实现必须可取消（取消后回调不执行，或由 generation 守卫丢弃）。 */
        fun schedule(delayMs: Long, onDue: () -> Unit): Cancellable
    }

    private val lock = Any()
    private var generation = 0L
    private var pending = false
    private var scheduled: Cancellable? = null

    val hasPending: Boolean get() = synchronized(lock) { pending }

    /** 内存状态已变更：标记 dirty、重置尾沿窗口、取消之前的定时器。 */
    fun onChanged() {
        synchronized(lock) {
            generation++
            pending = true
            scheduled?.cancel()
            val g = generation
            scheduled = timer.schedule(debounceMs) { onDue(g) }
        }
    }

    private fun onDue(g: Long) {
        synchronized(lock) {
            if (g != generation || !pending) return
            pending = false
            scheduled = null
            // 写时刻读取最新完整快照；写入与清 pending 同临界区，避免与 flush 重复写。
            write(snapshot())
        }
    }

    /**
     * 强制立即落盘最新快照并取消待执行定时器。
     * @return true 表示存在未落盘变更并已写出；false 表示无 dirty（不重复写）。
     */
    fun flush(): Boolean {
        synchronized(lock) {
            generation++
            scheduled?.cancel()
            scheduled = null
            if (!pending) return false
            pending = false
            write(snapshot())
            return true
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 250L
    }
}
