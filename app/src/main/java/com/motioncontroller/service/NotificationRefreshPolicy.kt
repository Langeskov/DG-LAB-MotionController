package com.motioncontroller.service

/**
 * 前台通知节流的时间决策（纯 JVM 可测，不依赖 Android）。
 *
 * Phase 5.1 Iteration 2：节流窗口内被跳过的更新应只等待「剩余窗口」，
 * 而不是固定再等满一个 [QuickControlTileService] 无关的整窗口（否则最坏延迟接近 2× 间隔）。
 */
object NotificationRefreshPolicy {

    /**
     * 距离下一次允许非强制发布通知还需要等待的毫秒数；0 表示可以立即发布。
     *
     * @param nowMs 当前 elapsedRealtime
     * @param lastPostedAtMs 上一次真正 post 通知的 elapsedRealtime；<=0 表示尚未发布过
     * @param minIntervalMs 最小发布间隔
     */
    fun remainingThrottleMs(nowMs: Long, lastPostedAtMs: Long, minIntervalMs: Long): Long {
        if (lastPostedAtMs <= 0L || minIntervalMs <= 0L) return 0L
        val elapsed = (nowMs - lastPostedAtMs).coerceAtLeast(0L)
        return (minIntervalMs - elapsed).coerceAtLeast(0L)
    }
}
