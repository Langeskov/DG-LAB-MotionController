package com.motioncontroller

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.motioncontroller.mapping.MappingConfig
import com.motioncontroller.mapping.WaveConfig
import com.motioncontroller.service.ControllerService
import com.motioncontroller.service.SafetyManualAcknowledgement
import com.motioncontroller.service.EstopResetPhase
import com.motioncontroller.service.QuickControlTileService
import com.motioncontroller.service.UiState
import com.motioncontroller.ui.components.rememberReduceMotion
import com.motioncontroller.ui.emergency.EmergencyScreen
import com.motioncontroller.ui.emergency.EstopRecoveryPhase
import com.motioncontroller.ui.emergency.RecoveryScreen
import com.motioncontroller.ui.engineering.EngineeringScreen
import com.motioncontroller.ui.i18n.LanguageMode
import com.motioncontroller.ui.i18n.LanguagePreferences
import com.motioncontroller.ui.i18n.LocalUiStrings
import com.motioncontroller.ui.i18n.UiStrings
import com.motioncontroller.ui.i18n.uiStringsFor
import com.motioncontroller.ui.model.ConnectionMode
import com.motioncontroller.ui.model.DiagnosticsText
import com.motioncontroller.ui.model.LockScreenChannelState
import com.motioncontroller.ui.model.LockScreenReadiness
import com.motioncontroller.ui.model.LockScreenReadinessInput
import com.motioncontroller.ui.model.LockScreenReadinessModel
import com.motioncontroller.ui.model.RecoveryModel
import com.motioncontroller.ui.model.RecoveryRevealModel
import com.motioncontroller.ui.operation.OperationScreen
import com.motioncontroller.ui.preflight.PreflightScreen
import com.motioncontroller.ui.theme.McColors
import com.motioncontroller.ui.theme.MotionControllerTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SYSTEM_BAR_TRANSITION_MS = 420
private const val ESTOP_RELEASED_HOLD_MS = 620L
private const val RECOVERY_CHECK_MIN_DISPLAY_MS = 1_000L
private const val RECOVERY_CHECK_TIMEOUT_MS = 3_200
private const val RECOVERY_RESTORED_HOLD_MS = 1_200L
/** 恢复检查项依次变绿的节奏；最后再停留一小段，让全部绿色可被看清。 */
private const val RECOVERY_ITEM_REVEAL_MS = 130L
private const val RECOVERY_REVEAL_SETTLE_MS = 220L

/**
 * 应用外壳：只负责
 *  - 前台服务绑定与 UiState 收集；
 *  - 三个状态之间的导航（PRE-FLIGHT → OPERATION ↔ ENGINEERING）；
 *  - 系统交互（剪贴板、分享导出、运行时权限、edge-to-edge 深色系统栏）。
 *
 * 所有业务状态都在 [ControllerService]；本类不模拟、不缓存任何控制状态。
 */
class MainActivity : ComponentActivity() {

    private enum class Screen { PREFLIGHT, OPERATION, ENGINEERING, EMERGENCY }

    /** AnimatedContent 的页面目标快照：携带恢复阶段，退出中的旧内容不会因当前标志变化而换成另一页。 */
    private data class ScreenTarget(val screen: Screen, val recovery: EstopRecoveryPhase)

    /**
     * OPERATION 面板的稳定回调集合（Stage 6.3）：在组合中 `remember` 一次，
     * 调用时再读取当前 service/languageMode，避免每次 UiState 更新都生成新 lambda 破坏子面板跳过。
     */
    private class OperationActions(
        val onArm: () -> Unit,
        val onDisarm: () -> Unit,
        val onEmergencyStop: () -> Unit,
        val onTakeManualControl: (Int) -> Unit,
        val onSelectManualClass: (Int) -> Unit,
        val onReturnToAuto: () -> Unit,
        val onManualOffset: (Float) -> Unit,
        val onWaveConfig: (WaveConfig) -> Unit,
        val onMappingEditFinished: () -> Unit,
    )

    companion object {
        /** 快捷入口（通知内容点击 / Quick Settings Tile）请求进入完整 OPERATION 的 Intent extra（Phase 5）。 */
        const val EXTRA_OPEN_OPERATION = "com.motioncontroller.extra.OPEN_OPERATION"
        /** 待消费的快捷入口请求（仅用于配置变化时保留一次待办；消费后为 false）。 */
        private const val KEY_PENDING_OPEN_OPERATION = "pending_open_operation"
        /** 是否已发起过通知运行时权限请求（用于区分首次请求与“不再询问”后转系统设置）。 */
        private const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
    }

    private var service: ControllerService? = null
    private var collectJob: Job? = null
    private var uiState by mutableStateOf(UiState())
    /** 展示诊断日志（独立于 UiState，仅 ENGINEERING → DIAGNOSTICS 消费；250ms 批量发布）。 */
    private var uiLogs by mutableStateOf<List<String>>(emptyList())
    private var serviceBound by mutableStateOf(false)
    private var safetyManualAccepted by mutableStateOf(false)
private var appVersion: String = "1.10.2"

    /** 快捷入口（通知/Tile）请求进入 OPERATION；组合侧 LaunchedEffect 消费后清零（Phase 5）。 */
    private var pendingOpenOperation by mutableStateOf(false)

    /** 界面语言模式（SYSTEM/ZH/EN），持久化在 SharedPreferences（键 `ui_language`）。 */
    private var languageMode by mutableStateOf(LanguageMode.SYSTEM)

    /** 锁屏快捷控制可达性（通知权限/通知渠道/添加磁贴），在 resume、权限回调与绑定服务后刷新。 */
    private var lockScreenReadiness by mutableStateOf(
        LockScreenReadinessModel.derive(
            LockScreenReadinessInput(
                notificationPermissionGranted = false,
                notificationsEnabled = false,
                channelState = LockScreenChannelState.NOT_CREATED,
                tileAddSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            ),
        ),
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // 权限结果回来后更新“锁屏快捷控制”就绪面板（不改变任何控制状态）。
            refreshLockScreenReadiness()
        }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as? ControllerService.LocalBinder)?.service() ?: return
            service = svc
            serviceBound = true
            // 前台服务启动时才会创建通知渠道；绑定后刷新一次渠道健康状态。
            refreshLockScreenReadiness()
            collectJob?.cancel()
            collectJob = lifecycleScope.launch {
                // 日志与高频业务状态分离收集（Stage 6.1）：日志更新不触发 UiState 更新。
                launch { svc.uiState.collect { uiState = it } }
                launch { svc.logs.collect { uiLogs = it } }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            serviceBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        safetyManualAccepted = SafetyManualAcknowledgement.isAccepted(this)
        // G8：快捷 Intent 只能在首次创建时消费；配置变化/进程重建恢复时不重放旧 extra，
        // 只恢复尚未消费的待办标志（消费后为 false，因此不会在之后重建时误跳 OPERATION）。
        if (savedInstanceState == null) {
            handleQuickIntent(intent)
        } else {
            pendingOpenOperation = savedInstanceState.getBoolean(KEY_PENDING_OPEN_OPERATION, false)
            intent?.removeExtra(EXTRA_OPEN_OPERATION)
        }
        // Edge-to-edge：应用背景延伸到状态栏/导航栏后方；系统栏保持透明，颜色由页面根背景决定。
        // 系统图标始终用浅色（SystemBarStyle.dark = 深色底 + 浅色图标）。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        // Android 10+ 的三键导航默认会给透明导航栏加对比度遮罩，导致普通页/急停页
        // 出现一条与页面背景不一致的灰色/半透明区域。这里关闭系统自动遮罩，改由
        // 应用根背景精确绘制（POLAR Blue 或 EmergencyBlack）；浅色图标在两种背景下对比度足够。
        // 手势导航不受该遮罩影响；三键导航的图标可读性在验收中单独检查。
        window.isNavigationBarContrastEnforced = false
        appVersion = readAppVersion()
        languageMode = LanguagePreferences.read(this)
        refreshLockScreenReadiness()
        requestRuntimePermissions()

        setContent {
            MotionControllerTheme {
                val strings = uiStringsFor(languageMode)
                val operationActions = remember {
                    OperationActions(
                        onArm = { service?.arm() },
                        onDisarm = { service?.disarm() },
                        onEmergencyStop = { service?.emergencyStopFromButton() },
                        onTakeManualControl = { index -> service?.overrideMotionClass(index) },
                        onSelectManualClass = { index -> service?.overrideMotionClass(index) },
                        onReturnToAuto = {
                            val ok = service?.returnToAuto() ?: false
                            if (!ok) toast(currentStrings().toastReturnToAutoRejected)
                        },
                        onManualOffset = { service?.setManualOffset(it) },
                        onWaveConfig = { cfg -> service?.setWaveConfig(cfg) },
                        onMappingEditFinished = { service?.flushMappingPersistence() },
                    )
                }
                CompositionLocalProvider(LocalUiStrings provides strings) {
                var screenOrdinal by rememberSaveable { mutableIntStateOf(Screen.PREFLIGHT.ordinal) }
                val screen = Screen.entries[screenOrdinal.coerceIn(0, Screen.entries.lastIndex)]
                val reduceMotion = rememberReduceMotion()

                // E-STOP 复位后的恢复阶段（纯 UI；业务状态仍由 Service 唯一决定）。
                // 不用 rememberSaveable：进程重建不重放动画、不根据本地缓存推断页面。
                var recoveryOrdinal by remember { mutableIntStateOf(EstopRecoveryPhase.NONE.ordinal) }
                val recoveryPhase = EstopRecoveryPhase.entries[
                    recoveryOrdinal.coerceIn(0, EstopRecoveryPhase.entries.lastIndex)
                ]
                // 恢复检查逐项揭示进度（纯视觉）；真实 PASS 项按节奏变绿，非 PASS 立即显示。
                var recoveryRevealedCount by remember { mutableIntStateOf(0) }
                // 仅在本进程内记录“曾经锁存”，区分「刚复位成功」与「进程重建时本来就未锁存」。
                var estopWasLatched by remember { mutableStateOf(false) }
                val currentUiState by rememberUpdatedState(uiState)

                val recoveryVisual = recoveryPhase != EstopRecoveryPhase.NONE
                val showEmergency = uiState.emergencyStopped ||
                    recoveryPhase == EstopRecoveryPhase.RELEASED
                val showRecoveryCheck = recoveryPhase == EstopRecoveryPhase.CHECKING

                // 进程重建时 saved screen 可能仍是 EMERGENCY，但锁存已经清除：
                // 不允许渲染“假急停页”，由下面的恢复检查决定 OPERATION / PRE-FLIGHT。
                val effectiveScreen = if (
                    screen == Screen.EMERGENCY &&
                    !uiState.emergencyStopped &&
                    !recoveryVisual
                ) {
                    Screen.PREFLIGHT
                } else {
                    screen
                }
                val renderScreen = when {
                    showEmergency || showRecoveryCheck -> Screen.EMERGENCY
                    else -> effectiveScreen
                }
                val renderTarget = ScreenTarget(renderScreen, recoveryPhase)

                // 系统栏背景与页面根背景使用同一个动画色值：
                //  NORMAL → #203348；EMERGENCY / RESETTING / E-STOP RELEASED → EmergencyBlack；
                //  RECOVERY CHECK / RESTORED → #203348（边框已退出后才开始过渡，避免红蓝重叠）。
                val systemBarSurface by animateColorAsState(
                    targetValue = when {
                        uiState.emergencyStopped -> McColors.EmergencyBlack
                        recoveryPhase == EstopRecoveryPhase.RELEASED -> McColors.EmergencyBlack
                        else -> McColors.Background
                    },
                    animationSpec = tween(
                        durationMillis = if (reduceMotion || uiState.emergencyStopped) 0 else SYSTEM_BAR_TRANSITION_MS,
                    ),
                    label = "system-bar-surface",
                )

                // 复位成功（Service 已清除锁存并完成自检）→ E-STOP RELEASED
                // → RECOVERY CHECK（真实检查现有会话）→ OPERATION；失败才回 PRE-FLIGHT。
                // 请求复位/复位中的状态（REQUESTED/RESETTING/SELF_CHECK/FAILED）绝不触发退出。
                LaunchedEffect(
                    serviceBound,
                    uiState.emergencyStopped,
                    uiState.estopResetPhase,
                    uiState.estopResetCompletedAtMs,
                ) {
                    if (!serviceBound) return@LaunchedEffect
                    if (uiState.emergencyStopped) {
                        estopWasLatched = true
                        recoveryOrdinal = EstopRecoveryPhase.NONE.ordinal
                        recoveryRevealedCount = 0
                        if (screenOrdinal != Screen.EMERGENCY.ordinal) {
                            screenOrdinal = Screen.EMERGENCY.ordinal
                        }
                        return@LaunchedEffect
                    }
                    // 本进程从未见过锁存：进程重建/冷启动。具体落页交给
                    // 单独的“服务就绪后恢复” effect，避免服务尚未启动时误判为失败。
                    if (!estopWasLatched) return@LaunchedEffect
                    // 见过锁存但现在未锁存：必须等 Service 明确完成复位。
                    if (uiState.estopResetPhase != EstopResetPhase.NONE) return@LaunchedEffect
                    if (uiState.estopResetCompletedAtMs <= 0L) return@LaunchedEffect
                    if (recoveryPhase != EstopRecoveryPhase.NONE) return@LaunchedEffect

                    estopWasLatched = false
                    recoveryRevealedCount = 0

                    // Stage 1: E-STOP RELEASED —— 520ms 边框收缩 + 620ms 可读停留；
                    // reduceMotion 只令边框静态收起，不会跳过这条确认信息。
                    recoveryOrdinal = EstopRecoveryPhase.RELEASED.ordinal
                    delay(ESTOP_RELEASED_HOLD_MS)
                    if (currentUiState.emergencyStopped) {
                        recoveryOrdinal = EstopRecoveryPhase.NONE.ordinal
                        return@LaunchedEffect
                    }

                    // Stage 2: RECOVERY CHECK —— 边框已完全退出后才切换 POLAR BLUE；
                    // 只读取现有 UiState（不重启服务/Relay、不重新握手），最多等待 3.2s 让状态稳定。
                    recoveryOrdinal = EstopRecoveryPhase.CHECKING.ordinal
                    val revealIntervalMs = if (reduceMotion) 0L else RECOVERY_ITEM_REVEAL_MS
                    val initialVisibleCount = RecoveryModel.derive(currentUiState, serviceBound, strings)
                        .checks.count { it.id != "estop_recovery" }
                    val revealTotalMs = initialVisibleCount * revealIntervalMs
                    val minDisplayMs = if (reduceMotion) {
                        RECOVERY_CHECK_MIN_DISPLAY_MS
                    } else {
                        maxOf(RECOVERY_CHECK_MIN_DISPLAY_MS, revealTotalMs + RECOVERY_REVEAL_SETTLE_MS)
                    }
                    recoveryRevealedCount = RecoveryRevealModel.revealCountAt(0L, revealIntervalMs, initialVisibleCount)
                    var waitedMs = 0
                    var canRestore = false
                    while (waitedMs < RECOVERY_CHECK_TIMEOUT_MS) {
                        delay(100)
                        waitedMs += 100
                        val snapshot = RecoveryModel.derive(currentUiState, serviceBound, strings)
                        val visibleCount = snapshot.checks.count { it.id != "estop_recovery" }
                        recoveryRevealedCount = RecoveryRevealModel.revealCountAt(
                            waitedMs.toLong(),
                            revealIntervalMs,
                            visibleCount,
                        )
                        if (snapshot.canRestore && waitedMs >= minDisplayMs) {
                            canRestore = true
                            recoveryRevealedCount = visibleCount
                            break
                        }
                    }
                    if (currentUiState.emergencyStopped) {
                        recoveryOrdinal = EstopRecoveryPhase.NONE.ordinal
                        recoveryRevealedCount = 0
                        return@LaunchedEffect
                    }
                    if (canRestore) {
                        // Stage 3: OPERATION RESTORED —— 控制仍为 DISARMED，只有视觉提示。
                        recoveryOrdinal = EstopRecoveryPhase.RESTORED.ordinal
                        screenOrdinal = Screen.OPERATION.ordinal
                        delay(RECOVERY_RESTORED_HOLD_MS)
                        recoveryOrdinal = EstopRecoveryPhase.NONE.ordinal
                        recoveryRevealedCount = 0
                    } else {
                        // 真实检查失败：回启动自检/连接恢复页，不伪造成 CONNECTED。
                        recoveryOrdinal = EstopRecoveryPhase.NONE.ordinal
                        recoveryRevealedCount = 0
                        screenOrdinal = Screen.PREFLIGHT.ordinal
                    }
                }

                // 进程重建：saved screen 可能是 EMERGENCY，但锁存已清除。
                // 等服务稳定后按真实现有会话决定 OPERATION / PRE-FLIGHT，不播放转场、不猜测。
                LaunchedEffect(serviceBound, uiState.serviceRunning, uiState.engineLoading) {
                    if (!serviceBound || uiState.engineLoading) return@LaunchedEffect
                    if (uiState.emergencyStopped || recoveryVisual || estopWasLatched) return@LaunchedEffect
                    if (!uiState.serviceRunning && uiState.engineError == null) return@LaunchedEffect
                    if (screenOrdinal != Screen.EMERGENCY.ordinal) return@LaunchedEffect
                    val snapshot = RecoveryModel.derive(uiState, serviceBound, strings)
                    screenOrdinal = if (snapshot.canRestore) {
                        Screen.OPERATION.ordinal
                    } else {
                        Screen.PREFLIGHT.ordinal
                    }
                }

                // 进入 OPERATION 的唯一入口：必须在“DG-LAB APP 已连接”时成立。
                // 修复真机反馈问题1（偶发未连接就进控制页）：历史上有两条绕过门禁的路径——
                // ① PRE-FLIGHT 齿轮进设置后按返回键固定跳 OPERATION；② 进程重建恢复出旧的 OPERATION。
                // 现在所有进入 OPERATION 的跳转都过这里，未连接一律落回 PRE-FLIGHT。
                val enterOperation: () -> Unit = {
                    screenOrdinal = if (safetyManualAccepted && uiState.link.appConnected) {
                        Screen.OPERATION.ordinal
                    } else {
                        Screen.PREFLIGHT.ordinal
                    }
                }

                // Phase 5 快捷入口（通知内容点击 / Quick Settings Tile）：解锁后进入完整 OPERATION。
                // 仍走 [enterOperation] 门禁（APP 未连接一律落回 PRE-FLIGHT）；
                // 急停锁存时交给紧急页 / 恢复流程，不在这里导航。
                LaunchedEffect(pendingOpenOperation, serviceBound, uiState.engineLoading) {
                    if (!pendingOpenOperation) return@LaunchedEffect
                    if (!serviceBound || uiState.engineLoading) return@LaunchedEffect
                    pendingOpenOperation = false
                    if (uiState.emergencyStopped) return@LaunchedEffect
                    enterOperation()
                }

                // 工程页返回语义：回到进入前的页面（PRE-FLIGHT 或 OPERATION），
                // 目标是 OPERATION 时同样过 [enterOperation] 门禁。
                var engineeringReturn by rememberSaveable {
                    mutableIntStateOf(Screen.PREFLIGHT.ordinal)
                }
                val openEngineering: () -> Unit = {
                    engineeringReturn = if (screen == Screen.OPERATION) {
                        Screen.OPERATION.ordinal
                    } else {
                        Screen.PREFLIGHT.ordinal
                    }
                    screenOrdinal = Screen.ENGINEERING.ordinal
                }
                val closeEngineering: () -> Unit = {
                    if (engineeringReturn == Screen.OPERATION.ordinal) {
                        enterOperation()
                    } else {
                        screenOrdinal = Screen.PREFLIGHT.ordinal
                    }
                }
                BackHandler(enabled = renderScreen == Screen.ENGINEERING) {
                    closeEngineering()
                }
                // 紧急模式不可用返回键退出：必须显式复位（避免用户误以为“退出了就安全了”）。
                BackHandler(enabled = renderScreen == Screen.EMERGENCY) {
                    // 消费返回事件，不做任何导航。
                }

                // 重建守卫：Android 会通过 savedInstanceState 恢复页面（进程被杀后从任务栈返回等），
                // 但恢复出来的 OPERATION 可能对应“APP 未连接”的真实链路状态。
                // 活动重建后首个稳定状态评估一次：OPERATION 且 APP 未连接 → 退回 PRE-FLIGHT；
                // 会话中途 APP 短暂掉线不会触发（评估只做一次）。
                var restoreGuardPending by remember { mutableStateOf(true) }
                LaunchedEffect(serviceBound, uiState.engineLoading, uiState.serviceRunning) {
                    if (!restoreGuardPending || !serviceBound || uiState.engineLoading) return@LaunchedEffect
                    if (!uiState.serviceRunning && uiState.engineError == null) return@LaunchedEffect
                    restoreGuardPending = false
                    if (renderScreen == Screen.OPERATION && !uiState.link.appConnected) {
                        screenOrdinal = Screen.PREFLIGHT.ordinal
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        // 根背景覆盖整个窗口（包括状态栏/导航栏后方），系统栏透明 → 颜色连续。
                        .background(systemBarSurface)
                        .safeDrawingPadding(),
                ) {
                    AnimatedContent(
                        targetState = renderTarget,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            if (
                                reduceMotion ||
                                initialState.screen == targetState.screen ||
                                targetState.screen == Screen.EMERGENCY
                            ) {
                                fadeIn(animationSpec = tween(durationMillis = 0)) togetherWith
                                    fadeOut(animationSpec = tween(durationMillis = 0))
                            } else if (initialState.screen == Screen.EMERGENCY) {
                                // 从急停恢复检查回到正常控制：柔和上浮 + 淡入 + 轻微放大，
                                // 区别于普通导航的水平滑动；进入急停仍是零时长（上方分支）。
                                (fadeIn(animationSpec = tween(durationMillis = 420)) +
                                    slideInVertically(
                                        animationSpec = tween(durationMillis = 480),
                                        initialOffsetY = { height -> height / 20 },
                                    ) +
                                    scaleIn(
                                        animationSpec = tween(durationMillis = 480),
                                        initialScale = 0.97f,
                                    )) togetherWith
                                    (fadeOut(animationSpec = tween(durationMillis = 240)) +
                                        slideOutVertically(
                                            animationSpec = tween(durationMillis = 300),
                                            targetOffsetY = { height -> -height / 40 },
                                        ))
                            } else {
                                val direction = if (targetState.screen.ordinal > initialState.screen.ordinal) 1 else -1
                                (fadeIn(animationSpec = tween(durationMillis = 180)) +
                                    slideInHorizontally(
                                        animationSpec = tween(durationMillis = 210),
                                        initialOffsetX = { width -> direction * (width / 32) },
                                    )) togetherWith
                                    (fadeOut(animationSpec = tween(durationMillis = 130)) +
                                        slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 160),
                                            targetOffsetX = { width -> -direction * (width / 48) },
                                        ))
                            }
                        },
                        label = "main-screen-transition",
                    ) { targetScreen ->
                        when (targetScreen.screen) {
                            Screen.EMERGENCY -> {
                                when (targetScreen.recovery) {
                                    EstopRecoveryPhase.RELEASED -> EmergencyScreen(
                                        state = uiState,
                                        onRequestReset = { service?.requestEmergencyReset() },
                                        onReissueStop = { service?.emergencyStop() },
                                        onRetryRelay = { restartEngine(uiState.bindHost, uiState.port) },
                                        onManualOverride = { service?.manualOverrideEmergencyStop() },
                                        released = true,
                                        backgroundColor = systemBarSurface,
                                    )
                                    EstopRecoveryPhase.CHECKING -> RecoveryScreen(
                                        state = uiState,
                                        serviceBound = serviceBound,
                                        backgroundColor = systemBarSurface,
                                        // 正在检查的页面按节奏逐项变绿；退出中的旧检查页显示全部真实状态。
                                        revealedCount = if (targetScreen == renderTarget) {
                                            recoveryRevealedCount
                                        } else {
                                            Int.MAX_VALUE
                                        },
                                    )
                                    else -> EmergencyScreen(
                                        state = uiState,
                                        onRequestReset = { service?.requestEmergencyReset() },
                                        onReissueStop = { service?.emergencyStop() },
                                        onRetryRelay = { restartEngine(uiState.bindHost, uiState.port) },
                                        onManualOverride = { service?.manualOverrideEmergencyStop() },
                                        backgroundColor = systemBarSurface,
                                    )
                                }
                            }
                            Screen.PREFLIGHT -> PreflightScreen(
                                state = uiState,
                                serviceBound = serviceBound,
                                appVersion = appVersion,
                                onSelectMode = { mode -> selectMode(mode) },
                                onCopyAddress = { copyText(strings.copyLabelAddress, uiState.address) },
                                onRetryService = { restartEngine(uiState.bindHost, uiState.port) },
                                onOpenEngineering = openEngineering,
                                safetyManualAccepted = safetyManualAccepted,
                                onSafetyManualAccepted = {
                                    SafetyManualAcknowledgement.markAccepted(this@MainActivity)
                                    safetyManualAccepted = true
                                },
                                onEnterOperation = enterOperation,
                            )
                            Screen.OPERATION -> OperationScreen(
                                state = uiState,
                                recoveryBanner = targetScreen.recovery == EstopRecoveryPhase.RESTORED,
                                onArm = operationActions.onArm,
                                onDisarm = operationActions.onDisarm,
                                onEmergencyStop = operationActions.onEmergencyStop,
                                onTakeManualControl = operationActions.onTakeManualControl,
                                onSelectManualClass = operationActions.onSelectManualClass,
                                onReturnToAuto = operationActions.onReturnToAuto,
                                onManualOffset = operationActions.onManualOffset,
                                onWaveConfig = operationActions.onWaveConfig,
                                onMappingEditFinished = operationActions.onMappingEditFinished,
                                onOpenEngineering = openEngineering,
                            )
                            Screen.ENGINEERING -> EngineeringScreen(
                                state = uiState,
                                logs = uiLogs,
                                appVersion = appVersion,
                                languageMode = languageMode,
                                lockScreenReadiness = lockScreenReadiness,
                                onLanguageModeChange = { mode -> applyLanguageMode(mode) },
                                onRequestNotificationPermission = { requestNotificationPermissionForLockScreen() },
                                onOpenAppNotificationSettings = { openAppNotificationSettings() },
                                onOpenChannelSettings = { openNotificationChannelSettings() },
                                onAddQuickTile = { requestAddQuickTile() },
                                onBack = closeEngineering,
                                onCopyAddress = { copyText(strings.copyLabelAddress, uiState.address) },
                                onRestartRelay = { host, port -> restartEngine(host, port) },
                                onApplyMapping = { cfg: MappingConfig -> service?.updateMappingConfig(cfg) },
                                onManualOffset = { service?.setManualOffset(it) },
                                onMappingEditFinished = { service?.flushMappingPersistence() },
                                onCopyLogs = {
                                    val latestLogs = service?.currentLogs() ?: uiLogs
                                    copyText(strings.shareSubjectLogs, latestLogs.takeLast(120).joinToString("\n"))
                                },
                                onExportDiagnostics = {
                                    val latestLogs = service?.currentLogs() ?: uiLogs
                                    shareText(strings.shareSubjectDiagnostics, DiagnosticsText.build(uiState, appVersion, latestLogs))
                                },
                            )
                        }
                    }
                }
                }
            }
        }

    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, ControllerService::class.java)
        // 每次进入前台都确保前台服务处于「已启动」状态，而不只是绑定：
        // - 仅 bindService(BIND_AUTO_CREATE) 会创建服务但不会走 onStartCommand/startEngine；
        //   若 HyperOS 在后台冻结/回收期间销毁了 Service，返回 Activity 时只绑定会得到
        //   「本地服务失败 / V4 中继失败」，APP 无法连接（实机冻结复现：service destroy 后
        //   onStart 只 bind，relay 不监听）。这里重新 startForegroundService，startEngine 对
        //   已在运行的引擎是幂等的；Activity 重建（onCreate→onStart）也只有这一次调用。
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    override fun onResume() {
        super.onResume()
        // 从系统通知/渠道设置返回后刷新就绪面板（权限/渠道/通知开关可能已变化）。
        refreshLockScreenReadiness()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 新 Intent 必须替换 Activity 当前 Intent，否则后续 getIntent()/重建看到旧 extra。
        setIntent(intent)
        handleQuickIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PENDING_OPEN_OPERATION, pendingOpenOperation)
    }

    /**
     * 通知内容点击 / Quick Settings Tile → 请求进入完整 OPERATION（真正的导航在组合内完成）。
     * 一次性消费：读取后立刻从 Intent 移除 extra；组合侧消费 pending 标志后清零。
     */
    private fun handleQuickIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_OPERATION, false)) {
            pendingOpenOperation = true
        }
        intent.removeExtra(EXTRA_OPEN_OPERATION)
    }

    override fun onStop() {
        super.onStop()
        // 页面退出/后台时立刻落盘尚未到 250ms 的配置（手势结束回调被系统手势/TalkBack 等跳过时兜底）。
        service?.flushMappingPersistence()
        collectJob?.cancel()
        collectJob = null
        serviceBound = false
        runCatching { unbindService(connection) }
    }

    // ───────────────────────── 导航 / 服务操作 ─────────────────────────

    private fun selectMode(mode: ConnectionMode) {
        val currentMode = ConnectionMode.ofBindHost(uiState.bindHost)
        if (currentMode == mode && uiState.serviceRunning && !uiState.engineLoading) return
        restartEngine(mode.bindHost, uiState.port)
    }

    /**
     * 重启中继/引擎（模式切换、端口变更、启动失败重试共用）。
     * service.startEngine 在已有 desiredEngine 时会直接返回，因此必须先 stopEngine。
     */
    private fun restartEngine(host: String, port: Int) {
        val svc = service ?: return
        svc.stopEngine()
        svc.startEngine(host, port)
    }

    // ───────────────────────── 系统交互 ─────────────────────────

    /** 当前语言模式对应的文案（组合之外的回调/Toast 用）。 */
    private fun currentStrings(): UiStrings = uiStringsFor(languageMode)

    /** 切换界面语言：立即生效（状态驱动重组）并持久化。（不叫 setLanguageMode：会与属性 setter JVM 签名冲突） */
    private fun applyLanguageMode(mode: LanguageMode) {
        languageMode = mode
        LanguagePreferences.write(this, mode)
        // 立即同步前台通知/磁贴文案（只刷新展示；服务未绑定/未启动时由后续刷新兜底）。
        service?.refreshQuickControlForLanguage()
    }

    private fun copyText(label: String, text: String) {
        if (text.isBlank()) {
            toast(currentStrings().toastNothingToCopy)
            return
        }
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(currentStrings().toastCopied)
    }

    private fun shareText(subject: String, body: String) {
        if (body.isBlank()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        runCatching {
            startActivity(Intent.createChooser(intent, currentStrings().shareChooserDiagnostics))
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ───────────────────────── 锁屏快捷控制可达性（Phase 5.1 Iteration 3） ─────────────────────────

    /** 读取真实系统状态并更新“锁屏快捷控制”就绪面板（仅在主线程调用）。 */
    private fun refreshLockScreenReadiness() {
        val nm = getSystemService(NotificationManager::class.java)
        val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val notificationsEnabled = runCatching { nm.areNotificationsEnabled() }.getOrDefault(false)
        val channel = runCatching { nm.getNotificationChannel(ControllerService.CHANNEL_ID) }.getOrNull()
        val channelState = when {
            channel == null -> LockScreenChannelState.NOT_CREATED
            channel.importance == NotificationManager.IMPORTANCE_NONE -> LockScreenChannelState.BLOCKED
            channel.importance < NotificationManager.IMPORTANCE_DEFAULT -> LockScreenChannelState.IMPORTANCE_LOW
            channel.lockscreenVisibility == Notification.VISIBILITY_SECRET ->
                LockScreenChannelState.LOCKSCREEN_HIDDEN
            else -> LockScreenChannelState.OK
        }
        lockScreenReadiness = LockScreenReadinessModel.derive(
            LockScreenReadinessInput(
                notificationPermissionGranted = permissionGranted,
                notificationsEnabled = notificationsEnabled,
                channelState = channelState,
                tileAddSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            ),
        )
    }

    /** 请求通知运行时权限；若系统已“不再询问”，改为打开应用通知设置。 */
    private fun requestNotificationPermissionForLockScreen() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            openAppNotificationSettings()
            return
        }
        val prefs = getSharedPreferences(LanguagePreferences.PREFS_FILE, Context.MODE_PRIVATE)
        val askedBefore = prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)
        val canShowRationale = shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        if (askedBefore && !canShowRationale) {
            openAppNotificationSettings()
            return
        }
        prefs.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true).apply()
        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    /** 系统「应用通知」设置页（用户关闭通知总开关或权限被永久拒绝时的兜底入口）。 */
    private fun openAppNotificationSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
        }
    }

    /** 前台通知渠道 `controller_channel_v2` 的系统设置页（重要性/锁屏显示/关闭状态）。 */
    private fun openNotificationChannelSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, ControllerService.CHANNEL_ID),
            )
        }
    }

    /**
     * 引导添加 Quick Settings Tile：Android 13+ 调系统确认框；Android 12 无该 API，
     * 提示用户在快捷设置编辑中手动添加（Tile 本身在 API 32+ 均可用）。
     */
    private fun requestAddQuickTile() {
        val strings = currentStrings()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            toast(strings.lockScreenTileAddUnsupported)
            return
        }
        runCatching {
            val statusBarManager = getSystemService(StatusBarManager::class.java)
            statusBarManager.requestAddTileService(
                ComponentName(this, QuickControlTileService::class.java),
                strings.appName,
                Icon.createWithResource(this, R.drawable.ic_status_pulse),
                mainExecutor,
                java.util.function.Consumer<Int> { result ->
                    val message = when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> strings.lockScreenTileAdded
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                            strings.lockScreenTileAlreadyAdded
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                            strings.lockScreenTileNotAdded
                        else -> strings.lockScreenTileAddError
                    }
                    toast(message)
                },
            )
        }.onFailure {
            toast(strings.lockScreenTileAddError)
        }
    }

    private fun readAppVersion(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
}.getOrNull() ?: "1.10.2"

    private fun requestRuntimePermissions() {
        val required = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (required.isNotEmpty()) {
            if (required.contains(Manifest.permission.POST_NOTIFICATIONS)) {
                getSharedPreferences(LanguagePreferences.PREFS_FILE, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
                    .apply()
            }
            permissionLauncher.launch(required.toTypedArray())
        }
    }
}
