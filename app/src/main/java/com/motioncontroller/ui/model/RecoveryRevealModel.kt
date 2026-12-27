package com.motioncontroller.ui.model

/**
 * E-STOP 复位后「系统重新检查」的逐项揭示（纯逻辑，JVM 可测）。
 *
 * 真实检查结果始终来自 [RecoveryModel.derive]；这里只决定视觉上哪些 PASS 项已经轮到了：
 *  - 只有真实状态为 PASS 的项才可能先显示为「检查中」再转绿；
 *  - 任何非 PASS 项（失败 / 等待 / 未连接）立即显示真实状态，绝不用动画掩盖问题；
 *  - 通过计数只统计已经揭示为绿的 PASS 项，避免数字先于绿色跳完。
 */
object RecoveryRevealModel {

    fun isPending(actualStatus: CheckStatus, index: Int, revealedCount: Int): Boolean =
        actualStatus == CheckStatus.PASS && index >= revealedCount

    fun displayedPassCount(checks: List<PreflightCheck>, revealedCount: Int): Int =
        checks.withIndex().count { (index, check) ->
            check.status == CheckStatus.PASS && index < revealedCount
        }

    /** 每 [intervalMs] 揭示一项；[intervalMs] <= 0（Reduce Motion）时一次全部显示。 */
    fun revealCountAt(elapsedMs: Long, intervalMs: Long, total: Int): Int {
        if (total <= 0) return 0
        if (intervalMs <= 0L) return total
        return (elapsedMs.coerceAtLeast(0L) / intervalMs).toInt().coerceIn(0, total)
    }
}
