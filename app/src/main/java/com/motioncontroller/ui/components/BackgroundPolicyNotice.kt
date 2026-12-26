package com.motioncontroller.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.motioncontroller.ui.i18n.rememberUiStrings
import com.motioncontroller.ui.model.BackgroundPolicyModel
import com.motioncontroller.ui.model.BackgroundPolicyStatus
import com.motioncontroller.ui.theme.McColors
import com.motioncontroller.ui.theme.McType
import com.motioncontroller.ui.theme.cjkTuned
import kotlinx.coroutines.delay

/**
 * Shows a HyperOS-only warning when the app is not in the MIUI "无限制" battery list.
 *
 * Root cause observed on Redmi K90 PM / HyperOS 4.0: GreezeManager froze this process
 * (`freezeUid ... reason=screen_off`) in the background even with the specialUse
 * foreground service running, so the local V4 WebSocket stopped being serviced and
 * was later logged as `APP 断开 ... code=1006 reason=Connection reset by peer`.
 * Setting 省电策略 → 无限制 adds the package to `MILLET_NO_RESTRICT_APP`; the system
 * then logs `reason=NO_RESTRICT_APP` and does not freeze it.
 *
 * The standard ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS intent opens MIUI's
 * battery-detail page (PowerDetailActivity) on this device, where the user selects
 * 无限制. We re-read the list every second while visible so the notice disappears
 * after returning from settings. We never write system settings from the app.
 */
@Composable
fun BackgroundPolicyNotice(
    modifier: Modifier = Modifier,
    showWhenUnrestricted: Boolean = false,
) {
    val context = LocalContext.current
    val strings = rememberUiStrings()
    val xiaomi = remember { BackgroundPolicyModel.isXiaomiManufacturer(Build.MANUFACTURER) }
    var status by remember { mutableStateOf(readBackgroundPolicyStatus(context)) }

    LaunchedEffect(context) {
        if (!xiaomi) return@LaunchedEffect
        while (true) {
            status = readBackgroundPolicyStatus(context)
            delay(1_000L)
        }
    }

    if (!xiaomi) return
    when (status) {
        BackgroundPolicyStatus.NOT_APPLICABLE -> Unit
        BackgroundPolicyStatus.UNRESTRICTED -> {
            if (!showWhenUnrestricted) return
            McPanel(modifier = modifier.fillMaxWidth(), accent = McColors.Success, contentPadding = 8.dp) {
                SectionLabel(strings.batteryKeepAliveTitle, color = McColors.Success)
                Spacer(Modifier.height(3.dp))
                Text(
                    strings.batteryKeepAliveOk,
                    style = McType.label.cjkTuned(strings.batteryKeepAliveOk),
                    color = McColors.TextPrimary,
                )
            }
        }
        BackgroundPolicyStatus.RESTRICTED,
        BackgroundPolicyStatus.UNKNOWN -> {
            McPanel(modifier = modifier.fillMaxWidth(), accent = McColors.Warning, contentPadding = 9.dp) {
                SectionLabel(strings.batteryKeepAliveTitle, color = McColors.Warning)
                Spacer(Modifier.height(3.dp))
                Text(
                    if (status == BackgroundPolicyStatus.RESTRICTED) {
                        strings.batteryKeepAliveRestrictedBody
                    } else {
                        strings.batteryKeepAliveUnknownBody
                    },
                    style = McType.label.cjkTuned(strings.batteryKeepAliveRestrictedBody),
                    color = McColors.TextPrimary,
                )
                Spacer(Modifier.height(7.dp))
                TacticalButton(
                    text = strings.batteryKeepAliveAction,
                    onClick = { openBatteryPolicySettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = McButtonVariant.OUTLINE,
                    height = 44.dp,
                    accent = McColors.Warning,
                )
            }
        }
    }
}

private fun readBackgroundPolicyStatus(context: Context): BackgroundPolicyStatus {
    val raw = runCatching {
        Settings.System.getString(
            context.contentResolver,
            BackgroundPolicyModel.MIUI_NO_RESTRICT_APP_KEY,
        )
    }.getOrNull()
    return BackgroundPolicyModel.evaluate(Build.MANUFACTURER, raw, context.packageName)
}

private fun openBatteryPolicySettings(context: Context) {
    val pkg = context.packageName
    val request = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:$pkg"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val launched = runCatching {
        context.startActivity(request)
        true
    }.getOrDefault(false)
    if (!launched) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
