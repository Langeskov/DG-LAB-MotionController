package com.motioncontroller.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryRevealModelTest {

    private fun check(id: String, status: CheckStatus) =
        PreflightCheck(id = id, label = id, status = status, detail = "detail-$id", critical = true)

    private val checks = listOf(
        check("service", CheckStatus.PASS),
        check("relay", CheckStatus.PASS),
        check("app", CheckStatus.DISCONNECTED),
        check("model", CheckStatus.PASS),
    )

    @Test
    fun `pass items wait their turn while non-pass items are shown immediately`() {
        assertTrue(RecoveryRevealModel.isPending(CheckStatus.PASS, index = 1, revealedCount = 1))
        assertFalse(RecoveryRevealModel.isPending(CheckStatus.PASS, index = 0, revealedCount = 1))
        assertFalse(RecoveryRevealModel.isPending(CheckStatus.DISCONNECTED, index = 2, revealedCount = 1))
        assertFalse(RecoveryRevealModel.isPending(CheckStatus.FAIL, index = 3, revealedCount = 0))
        assertFalse(RecoveryRevealModel.isPending(CheckStatus.WAITING, index = 3, revealedCount = 0))
    }

    @Test
    fun `pass count only includes revealed green items`() {
        assertEquals(0, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 0))
        assertEquals(1, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 1))
        assertEquals(2, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 2))
        // 第 3 项实际未连接：即使轮到它也不会被计为通过
        assertEquals(2, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 3))
        assertEquals(3, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 4))
        assertEquals(3, RecoveryRevealModel.displayedPassCount(checks, revealedCount = 99))
    }

    @Test
    fun `reveal schedule turns one item at a time`() {
        assertEquals(0, RecoveryRevealModel.revealCountAt(0, 130, 8))
        assertEquals(0, RecoveryRevealModel.revealCountAt(100, 130, 8))
        assertEquals(1, RecoveryRevealModel.revealCountAt(130, 130, 8))
        assertEquals(4, RecoveryRevealModel.revealCountAt(600, 130, 8))
        assertEquals(8, RecoveryRevealModel.revealCountAt(1100, 130, 8))
        assertEquals(8, RecoveryRevealModel.revealCountAt(9999, 130, 8))
    }

    @Test
    fun `reduce motion reveals everything at once`() {
        assertEquals(8, RecoveryRevealModel.revealCountAt(0, 0, 8))
        assertEquals(0, RecoveryRevealModel.revealCountAt(500, 130, 0))
    }
}
