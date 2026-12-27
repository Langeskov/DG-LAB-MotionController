package com.motioncontroller.ui.emergency

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.components.McPanel
import com.motioncontroller.ui.components.McTag
import com.motioncontroller.ui.components.SectionLabel
import com.motioncontroller.ui.components.StatusLamp
import com.motioncontroller.ui.components.WarningBanner
import com.motioncontroller.ui.components.checkStatusColor
import com.motioncontroller.ui.components.rememberReduceMotion
import com.motioncontroller.ui.i18n.fmt
import com.motioncontroller.ui.i18n.rememberUiStrings
import com.motioncontroller.ui.i18n.uiCase
import com.motioncontroller.ui.model.CheckStatus
import com.motioncontroller.ui.model.PreflightCheck
import com.motioncontroller.ui.model.RecoveryModel
import com.motioncontroller.ui.model.RecoveryRevealModel
import com.motioncontroller.ui.theme.McColors
import com.motioncontroller.ui.theme.McType
import com.motioncontroller.ui.theme.cjkTuned

/**
 * E-STOP 复位后的 RECOVERY CHECK 页面（纯 UI，不启动/重启服务或连接）。
 *
 * 视觉上完全脱离 EmergencyBorder：边框已在 RELEASED 阶段退出，本页使用稳定的
 * 全屏根布局 + POLAR BLUE 背景；检查项来自 [RecoveryModel]（复用 PreflightModel 的既有规则）。
 * 页面不自行决定导航——是否进入 OPERATION 由 MainActivity 依据 RecoveryModel.canRestore 决定。
 */
@Composable
fun RecoveryScreen(
    state: UiState,
    serviceBound: Boolean,
    backgroundColor: Color,
    /** 已经轮到显示为绿色的检查项数；非 PASS 项不受此限制，始终显示真实状态。 */
    revealedCount: Int = Int.MAX_VALUE,
) {
    val strings = rememberUiStrings()
    val reduceMotion = rememberReduceMotion()
    val snapshot = RecoveryModel.derive(state, serviceBound, strings)
    val warning = snapshot.checks.firstOrNull { it.id == "estop_recovery" }
    val checks = snapshot.checks.filter { it.id != "estop_recovery" }
    val passed = RecoveryRevealModel.displayedPassCount(checks, revealedCount)
    val allPassesShown = passed == checks.count { it.status == CheckStatus.PASS }

    Box(Modifier.fillMaxSize().background(backgroundColor)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // ── 标题区域：检查阶段/通过计数（真实计数，不是假进度） ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                McTag(strings.emergencyExitReinitTag, McColors.IceBlue)
                Spacer(Modifier.weight(1f))
                McTag(
                    fmt(strings.recoveryPassCount, passed, checks.size),
                    if (snapshot.canRestore && allPassesShown) McColors.Success else McColors.SteelBlue,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = strings.emergencyExitReinitTitle,
                style = McType.title.copy(fontSize = 24.sp)
                    .cjkTuned(strings.emergencyExitReinitTitle),
                color = McColors.IceBlue,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.recoverySessionNote,
                style = McType.body.cjkTuned(strings.recoverySessionNote),
                color = McColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            // ── 真实检查项列表（服务/中继/APP/设备/模型/Scaler/GNSS/控制会话） ──
            McPanel(
                modifier = Modifier.fillMaxWidth().weight(1f),
                backgroundColor = McColors.Surface,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel(strings.recoveryCheckingTag, color = McColors.TextDim)
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    checks.forEachIndexed { index, check ->
                        RecoveryCheckRow(
                            index = index,
                            check = check,
                            revealedCount = revealedCount,
                            reduceMotion = reduceMotion,
                        )
                    }
                }
            }

            if (warning != null) {
                Spacer(Modifier.height(8.dp))
                WarningBanner(
                    title = warning.label,
                    body = warning.detail,
                    color = McColors.Warning,
                )
            }
            if (!snapshot.canRestore) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = snapshot.blocker?.let { "${it.label}: ${it.detail}" } ?: strings.notReady,
                    style = McType.caption.cjkTuned(strings.notReady),
                    color = McColors.Warning,
                )
            }
        }
    }
}

/**
 * 恢复检查的一行：真实 PASS 项按顺序由「检查中」变为绿色（颜色 + 状态文字 + 明细依次过渡）；
 * 非 PASS 项立即显示真实状态/颜色，不等待动画、不被隐藏。
 */
@Composable
private fun RecoveryCheckRow(
    index: Int,
    check: PreflightCheck,
    revealedCount: Int,
    reduceMotion: Boolean,
) {
    val strings = rememberUiStrings()
    val pending = RecoveryRevealModel.isPending(check.status, index, revealedCount)
    val targetColor = if (pending) McColors.SteelBlue else checkStatusColor(check.status)
    val color = animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 260),
        label = "recovery-check-color-$index",
    ).value
    val statusText = if (pending) strings.recoveryItemChecking else strings.checkStatus(check.status)
    val detail = if (pending) null else check.detail
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            StatusLamp(color = color, size = 8.dp)
            Text(
                check.label.uiCase(),
                style = McType.label.cjkTuned(check.label),
                color = McColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Crossfade(
                targetState = statusText,
                animationSpec = tween(durationMillis = if (reduceMotion) 0 else 200),
                label = "recovery-check-status-$index",
            ) { text ->
                Text(text.uiCase(), style = McType.labelLarge.cjkTuned(text), color = color)
            }
        }
        AnimatedVisibility(
            visible = detail != null,
            enter = fadeIn(tween(durationMillis = if (reduceMotion) 0 else 220)),
            exit = fadeOut(tween(durationMillis = if (reduceMotion) 0 else 120)),
        ) {
            Text(
                detail ?: "",
                style = McType.caption,
                color = McColors.TextDim,
                modifier = Modifier.padding(start = 16.dp, top = 2.dp),
            )
        }
    }
}

/** 恢复成功、回到 OPERATION 后的短暂提示（由 MainActivity 覆盖显示约 900ms）。 */
@Composable
fun ControlSessionRestoredBanner(modifier: Modifier = Modifier) {
    val strings = rememberUiStrings()
    McPanel(
        modifier = modifier.fillMaxWidth(),
        accent = McColors.Success.copy(alpha = 0.55f),
        backgroundColor = McColors.SurfaceRaised,
        contentPadding = 10.dp,
    ) {
        McTag(strings.emergencyRestoredTag, McColors.Success, filled = true)
        Spacer(Modifier.height(4.dp))
        Text(
            text = strings.emergencyRestoredTitle,
            style = McType.labelLarge.cjkTuned(strings.emergencyRestoredTitle),
            color = McColors.TextPrimary,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = strings.emergencyRestoredBody,
            style = McType.caption.cjkTuned(strings.emergencyRestoredBody),
            color = McColors.TextSecondary,
        )
    }
}
