package com.motioncontroller.ui.engineering

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.motioncontroller.ui.components.McButtonVariant
import com.motioncontroller.ui.components.McNotice
import com.motioncontroller.ui.components.McTag
import com.motioncontroller.ui.components.StatusLamp
import com.motioncontroller.ui.components.TacticalButton
import com.motioncontroller.ui.i18n.rememberUiStrings
import com.motioncontroller.ui.i18n.uiCase
import com.motioncontroller.ui.model.LockScreenChannelState
import com.motioncontroller.ui.model.LockScreenPermissionState
import com.motioncontroller.ui.model.LockScreenReadiness
import com.motioncontroller.ui.theme.McColors
import com.motioncontroller.ui.theme.McType
import com.motioncontroller.ui.theme.cjkTuned

/** 一行就绪状态：纯展示映射，不在这里推断系统状态。 */
private data class ReadinessRowSpec(
    val label: String,
    val statusText: String,
    val color: Color,
    val actionText: String? = null,
    val action: (() -> Unit)? = null,
)

/**
 * Phase 5.1 Iteration 3：锁屏快捷控制「用户可达性」面板（嵌入既有 ENGINEERING → DIAGNOSTICS，不新增页面）。
 *
 * 说明通知权限 / 通知渠道 / 快捷设置磁贴的真实状态，并提供可操作的恢复入口：
 *  - 权限/通知开关异常 → 运行时权限请求或系统通知设置；
 *  - 渠道被关闭/重要性过低/锁屏隐藏 → 该渠道的系统设置；
 *  - 磁贴 → Android 13+ 调系统「添加磁贴」确认，Android 12 指导在快捷设置编辑中手动添加。
 */
@Composable
internal fun LockScreenQuickControlPanel(
    readiness: LockScreenReadiness,
    onRequestNotificationPermission: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenChannelSettings: () -> Unit,
    onAddTile: () -> Unit,
) {
    val strings = rememberUiStrings()
    EngineeringPanel(
        title = strings.lockScreenPanelTitle,
        accent = McColors.SteelBlue,
        trailing = {
            // 渠道尚未创建时既不标“已就绪”也不标“需处理”（还没有可操作的问题）；渠道行会说明等待服务创建。
            if (readiness.needsAttention) {
                McTag(
                    text = strings.lockScreenStatusNeedsAttention,
                    color = McColors.Warning,
                )
            } else if (readiness.notificationReady) {
                McTag(
                    text = strings.lockScreenStatusReady,
                    color = McColors.Success,
                )
            }
        },
    ) {
        McNotice(
            title = strings.lockScreenPanelTitle,
            body = strings.lockScreenPanelNote,
            color = McColors.SteelBlue,
        )
        Spacer(Modifier.height(8.dp))

        val permissionRow = when (readiness.permission) {
            LockScreenPermissionState.GRANTED -> ReadinessRowSpec(
                label = strings.lockScreenPermissionLabel,
                statusText = strings.lockScreenStatusReady,
                color = McColors.Success,
            )
            LockScreenPermissionState.NOT_GRANTED -> ReadinessRowSpec(
                label = strings.lockScreenPermissionLabel,
                statusText = strings.lockScreenStatusPermissionMissing,
                color = McColors.Warning,
                actionText = strings.lockScreenActionRequestPermission,
                action = onRequestNotificationPermission,
            )
            LockScreenPermissionState.APP_NOTIFICATIONS_DISABLED -> ReadinessRowSpec(
                label = strings.lockScreenPermissionLabel,
                statusText = strings.lockScreenStatusNotificationsOff,
                color = McColors.Warning,
                actionText = strings.lockScreenActionOpenNotificationSettings,
                action = onOpenAppNotificationSettings,
            )
        }
        LockScreenReadinessRow(permissionRow)

        val channelRow = when (readiness.channel) {
            LockScreenChannelState.NOT_CREATED -> ReadinessRowSpec(
                label = strings.lockScreenChannelLabel,
                statusText = strings.lockScreenStatusChannelMissing,
                color = McColors.SteelBlue,
            )
            LockScreenChannelState.OK -> ReadinessRowSpec(
                label = strings.lockScreenChannelLabel,
                statusText = strings.lockScreenStatusReady,
                color = McColors.Success,
            )
            LockScreenChannelState.BLOCKED -> ReadinessRowSpec(
                label = strings.lockScreenChannelLabel,
                statusText = strings.lockScreenStatusChannelBlocked,
                color = McColors.Warning,
                actionText = strings.lockScreenActionOpenChannelSettings,
                action = onOpenChannelSettings,
            )
            LockScreenChannelState.IMPORTANCE_LOW -> ReadinessRowSpec(
                label = strings.lockScreenChannelLabel,
                statusText = strings.lockScreenStatusChannelLow,
                color = McColors.Warning,
                actionText = strings.lockScreenActionOpenChannelSettings,
                action = onOpenChannelSettings,
            )
            LockScreenChannelState.LOCKSCREEN_HIDDEN -> ReadinessRowSpec(
                label = strings.lockScreenChannelLabel,
                statusText = strings.lockScreenStatusChannelLockScreenHidden,
                color = McColors.Warning,
                actionText = strings.lockScreenActionOpenChannelSettings,
                action = onOpenChannelSettings,
            )
        }
        LockScreenReadinessRow(channelRow)

        LockScreenReadinessRow(
            ReadinessRowSpec(
                label = strings.lockScreenTileLabel,
                statusText = if (readiness.tileAddSupported) {
                    strings.lockScreenStatusTileHint
                } else {
                    strings.lockScreenStatusTileUnsupported
                },
                color = McColors.SteelBlue,
                actionText = if (readiness.tileAddSupported) strings.lockScreenActionAddTile else null,
                action = if (readiness.tileAddSupported) onAddTile else null,
            ),
        )
    }
}

@Composable
private fun LockScreenReadinessRow(spec: ReadinessRowSpec) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            StatusLamp(
                color = spec.color,
                modifier = Modifier.padding(top = 4.dp, end = 8.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.label.uiCase(),
                    style = McType.label.cjkTuned(spec.label),
                    color = McColors.TextSecondary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = spec.statusText,
                    style = McType.caption,
                    color = spec.color,
                )
            }
        }
        val actionText = spec.actionText
        val action = spec.action
        if (actionText != null && action != null) {
            Spacer(Modifier.height(6.dp))
            TacticalButton(
                text = actionText,
                onClick = action,
                modifier = Modifier.fillMaxWidth(),
                variant = McButtonVariant.OUTLINE,
                height = 44.dp,
            )
        }
    }
}
