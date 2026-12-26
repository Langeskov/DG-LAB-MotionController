package com.motioncontroller.ui.model

/** 通知权限 / 应用通知开关的综合状态（Phase 5.1 Iteration 3）。 */
enum class LockScreenPermissionState {
    /** 运行时权限已授予且应用通知开关打开。 */
    GRANTED,

    /** Android 13+ 的通知运行时权限未授予。 */
    NOT_GRANTED,

    /** 权限已有但用户/系统关闭了应用通知总开关。 */
    APP_NOTIFICATIONS_DISABLED,
}

/** 前台通知渠道 `controller_channel_v2` 的实际健康状态。 */
enum class LockScreenChannelState {
    /** 前台服务尚未创建该渠道（首次启动、服务未运行时可能出现）。 */
    NOT_CREATED,

    /** 应用可读取的渠道配置未阻止通知；厂商锁屏策略仍可能隐藏通知或动作。 */
    OK,

    /** 渠道被用户关闭（IMPORTANCE_NONE）。 */
    BLOCKED,

    /** 渠道重要性低于 DEFAULT（Android 17 实测可能隐藏锁屏通知）。 */
    IMPORTANCE_LOW,

    /** 渠道被设置为锁屏隐藏（VISIBILITY_SECRET）。 */
    LOCKSCREEN_HIDDEN,
}

/** Android 侧读取到的原始就绪输入（不依赖 Android 类型，便于 JVM 单测）。 */
data class LockScreenReadinessInput(
    val notificationPermissionGranted: Boolean,
    val notificationsEnabled: Boolean,
    val channelState: LockScreenChannelState,
    val tileAddSupported: Boolean,
)

/**
 * 锁屏快捷控制可达性快照（纯数据，UI 只做映射，不自行推断系统状态）。
 *
 * 不改变锁屏控制范围：只提示通知权限/渠道/磁贴入口是否可用，不新增锁屏启动/复位能力。
 */
data class LockScreenReadiness(
    val permission: LockScreenPermissionState,
    val channel: LockScreenChannelState,
    val tileAddSupported: Boolean,
) {
    /** 应用侧权限与渠道配置正常；不能据此推断 OEM 锁屏是否显示通知或动作。 */
    val notificationReady: Boolean
        get() = permission == LockScreenPermissionState.GRANTED && channel == LockScreenChannelState.OK

    /** 需要用户处理的阻塞/降级项（渠道未创建、磁贴待添加只是提示，不算问题）。 */
    val needsAttention: Boolean
        get() = permission != LockScreenPermissionState.GRANTED ||
            channel == LockScreenChannelState.BLOCKED ||
            channel == LockScreenChannelState.IMPORTANCE_LOW ||
            channel == LockScreenChannelState.LOCKSCREEN_HIDDEN
}

object LockScreenReadinessModel {

    fun derive(input: LockScreenReadinessInput): LockScreenReadiness {
        val permission = when {
            !input.notificationPermissionGranted -> LockScreenPermissionState.NOT_GRANTED
            !input.notificationsEnabled -> LockScreenPermissionState.APP_NOTIFICATIONS_DISABLED
            else -> LockScreenPermissionState.GRANTED
        }
        return LockScreenReadiness(
            permission = permission,
            channel = input.channelState,
            tileAddSupported = input.tileAddSupported,
        )
    }
}
