package com.motioncontroller.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.motioncontroller.MainActivity
import com.motioncontroller.R
import com.motioncontroller.dglab.DglabLinkApi
import com.motioncontroller.dglab.DglabState
import com.motioncontroller.dglab.V4Link
import com.motioncontroller.mapping.MappingConfig
import com.motioncontroller.mapping.MappingJson
import com.motioncontroller.mapping.MappingSnapshot
import com.motioncontroller.mapping.MotionIntensityMapper
import com.motioncontroller.mapping.WaveConfig
import com.motioncontroller.mapping.WaveformEngine
import com.motioncontroller.ml.MotionClass
import com.motioncontroller.ml.MotionPipeline
import com.motioncontroller.ml.MotionPrediction
import com.motioncontroller.ui.i18n.LanguagePreferences
import com.motioncontroller.ui.i18n.UiStrings
import com.motioncontroller.ui.i18n.uiStringsFor
import com.motioncontroller.ui.model.QuickControlModel
import com.motioncontroller.ui.model.QuickControlSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong

/**
 * 前台服务：编排 V4 中继/控制器 + 运动识别管线 + 强度映射。
 *
 * 生命周期（异步化，UI 线程永不阻塞）：
 *  - onStartCommand → startForeground(specialUse) → [startEngine]（立即返回，真正启停在 IO/引擎线程）；
 *  - 控制循环 100ms：映射 ramp → 下发强度（仅在 armed 且链路可用时）；
 *  - Activity 绑定后读取 [uiState] 并调用控制方法。
 *
 * 并发模型：
 *  - 每次 startEngine/stopEngine 都会生成新的 generation；[desiredEngine] 只保留最新请求，
 *    实际启停由 [reconcileEngines] 在 [engineMutex] 下串行收敛（stop→start 快速切换也安全）；
 *  - 每个引擎实例拥有自己的 [Engine.job]（SupervisorJob）与独立的协程作用域：
 *    link/pipeline 的 collectors、控制循环都跑在该作用域里，stop 时 cancelAndJoin，
 *    不会泄漏协程，旧 link 的收尾事件也不会覆盖新引擎状态（[isActiveEngine] 令牌校验）。
 *
 * 安全：未 armed 绝不下发；急停锁存；APP/设备失联与服务销毁时尝试停止；
 *       armed 但 >3s 无新推理 → 锁存急停；独立 V4 控制租约用于检测服务控制循环停摆。
 */
class ControllerService : Service() {

    companion object {
        private const val TAG = "Svc"
        private const val MAP_TAG = "Map"
        /** Phase 5 锁屏快捷操作：STOP（[disarm] 归零 + 清任务，非锁存）。通知按钮 / Quick Settings Tile 共用。 */
        const val ACTION_QUICK_STOP = "com.motioncontroller.action.QUICK_STOP"
        /** Phase 5 锁屏快捷操作：E-STOP（[emergencyStop] 锁存；已锁存时幂等重发停止命令）。 */
        const val ACTION_QUICK_ESTOP = "com.motioncontroller.action.QUICK_ESTOP"
        const val EXTRA_BIND_HOST = "bind_host"
        const val EXTRA_PORT = "port"
        /**
         * 通知 channel。Phase 5 起为 `_v2`：锁屏要展示状态，但 Android 17 锁屏隐藏
         * IMPORTANCE_LOW 的通知（实测）；新 ID 绕开「已删除 channel 重建会还原旧 importance」的行为，
         * 以 DEFAULT 重要性换取锁屏可见性，声音/振动在 channel 层关闭（保持静默）。
         */
    /** 前台通知渠道（v2：DEFAULT + 静默；旧 v1 在创建时清理）。 */
    const val CHANNEL_ID = "controller_channel_v2"
        const val NOTIFICATION_ID = 7

        /** 通知 PendingIntent 请求码（内容 / 快捷 STOP / 快捷 E-STOP 必须互不相同）。 */
        private const val REQUEST_OPEN_OPERATION = 0
        private const val REQUEST_QUICK_STOP = 1
        private const val REQUEST_QUICK_ESTOP = 2

        private const val PREFS = "motion_controller"
        /**
         * 安全状态独立 SharedPreferences（Phase 5.1 Iteration 2 / G12）。
         * 只存急停锁存；通过 `res/xml/backup_rules.xml` 与 `data_extraction_rules.xml` 排除云备份/设备迁移，
         * 同时普通配置（mapping_json 等）仍可正常备份（不整体关闭 allowBackup）。
         */
        private const val SAFETY_PREFS = "motion_controller_safety"
        private const val PREF_BIND_HOST = "bind_host"
        private const val PREF_PORT = "port"
        /** 持久化的 MappingConfig + manualOffset（见 [MappingJson]），替代旧的只写不读的 safety_max。 */
        private const val PREF_MAPPING_JSON = "mapping_json"
        private const val PREF_TARGET_ID = "target_id"
        /**
         * E-STOP 锁存跨进程持久化：前台服务进程被系统杀掉后重新启动时，必须恢复锁存，
         * 不能因为进程重建就丢失急停安全状态（只能由显式复位流程清除）。
         * 现写入 [SAFETY_PREFS]；旧版本在 [PREFS] 中的同名 key 会在启动时迁移并删除。
         */
        private const val PREF_ESTOP_LATCHED = "estop_latched"

        /** 控制循环节拍（ms）。 */
        private const val TICK_MS = 100L
        /** 看门狗：armed 状态下超过该时长没有新推理结果 → 强制归零并暂停映射。 */
        private const val PREDICTION_STALE_MS = 3000L
        /** Clear abandoned first-press state after remote-volume callbacks go quiet. */
        private const val VOLUME_KEY_RESET_DELAY_MS = 1000L
        /** 进程停顿检测节拍（ms）；配合 uptime 差值识别 OEM 后台冻结（深度休眠不计入 uptime）。 */
        private const val PROCESS_LIVENESS_TICK_MS = 2_000L
        /** 看门狗日志节流（ms）。 */
        private const val STALE_LOG_INTERVAL_MS = 3000L
        /** 通知最小刷新间隔（ms）；文案变化/过渡（arm/estop）不受限。 */
        private const val NOTIFICATION_MIN_INTERVAL_MS = 1000L
        /** 映射/波形持久化尾沿去抖窗口（ms，Phase 6 Stage 6.2）。 */
        private const val MAPPING_PERSIST_DEBOUNCE_MS = MappingPersistDebouncer.DEFAULT_DEBOUNCE_MS
        /** 正常映射时 predictionAgeMs 的 UI 刷新间隔（ms）。 */
        private const val AGE_PUBLISH_INTERVAL_MS = 1000L
        /** onDestroy 同步收尾的最长等待（ms）。 */
        private const val DESTROY_TIMEOUT_MS = 2500L
        /** START/STOP 命令收敛窗口：命令已受理，UI 显示 STARTING/STOPPING，超时后回落到真实状态。 */
        private const val TRANSITION_SETTLE_MS = 450L
        /** 同一控制命令的最小间隔（ms）：防止连续点击重复下发命令。 */
        private const val COMMAND_DEBOUNCE_MS = 500L
        /** 引擎启动失败后的自动重试延迟（ms）；带 generation 守卫，重试仍失败才上报 engineError（问题4）。 */
        private const val ENGINE_START_RETRY_DELAY_MS = 500L
        /** 归还自动控制时，模型结果允许的最大年龄（ms）；超过视为陈旧，拒绝归还。 */
        private const val RETURN_TO_AUTO_MAX_AGE_MS = PREDICTION_STALE_MS
        /** E-STOP 复位：等待 APP 回执停止命令的最长时间（ms）。超时视为复位失败，保持锁存。 */
        private const val ESTOP_ACK_TIMEOUT_MS = 3000L
        /** E-STOP 复位：等待 APP 回执的轮询间隔（ms）。 */
        private const val ESTOP_ACK_POLL_MS = 50L
        /** E-STOP 复位：阶段间的最小视觉停留（ms），让用户看清 RESETTING / SELF-CHECK。 */
        private const val ESTOP_RESET_STAGE_DELAY_MS = 550L
    }

    /** 一次引擎启动请求；generation 单调递增，用于丢弃过期回调/竞态。 */
    private data class EngineSpec(val generation: Long, val bindHost: String, val port: Int)

    /**
     * 一次引擎运行实例。link/pipeline/collectors/控制循环全部归它所有，
     * 停止时统一取消，避免旧引擎的协程泄漏或事件覆盖新状态。
     */
    private inner class Engine(val spec: EngineSpec) {
        val job = SupervisorJob()

        /**
         * 引擎作用域。mapper 访问在 [mapperLock] 下串行化、UiState 用原子 update，
         * 因此不需要单线程 dispatcher；cancelAndJoin 即可保证停止后不再产生回调。
         */
        val scope = CoroutineScope(job + Dispatchers.Default)

        @Volatile
        var link: DglabLinkApi? = null

        @Volatile
        var pipeline: MotionPipeline? = null

        /** APP 连接状态沿，用于检测掉线（每个引擎独立）。 */
        var appWasConnected = false

        /** 上一次看到的 APP clientId 列表：用于识别「半开旧连接未断开、APP 以新 clientId 重连」的新会话。 */
        var appClientIds: List<String> = emptyList()
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Remote-volume session is active only while ARMED; it does not publish fake playback metadata/state.
    private val volumeKeyPolicy = VolumeKeyEstopPolicy()
    private var volumeKeyMediaSession: MediaSession? = null
    private var volumeKeySessionActive = false
    private var volumeKeyResetJob: Job? = null

    /**
     * 唯一 UI 状态（唯一写入者 = 本服务）。与 [ControllerStateHub] 共享同一 flow：
     * 同进程的快捷入口（Quick Settings Tile / 通知）只读，不另建状态源（Phase 5）。
     */
    private val _uiState: MutableStateFlow<UiState> = ControllerStateHub.mutableState
    val uiState: StateFlow<UiState> = _uiState

    private val mapper = MotionIntensityMapper()

    /** 本地波形（强度包络合成）引擎；与 [mapper] 共用 [mapperLock]。 */
    private val waveEngine = WaveformEngine()

    /** 保护 mapper（引擎控制循环/推理回调 vs UI 线程的公开方法），保证映射状态不被并发破坏。 */
    private val mapperLock = Any()

    /** 持久化写入串行化（[persistMappingSnapshot]）；与 [mapperLock] 无嵌套（debouncer.lock → mapperLock 短临界区 → persistLock）。 */
    private val persistLock = Any()

    /**
     * 映射/波形持久化尾沿去抖器（250ms，单 pending + generation 守卫）。
     * 滑杆/连续编辑只更新内存与 UiState 并 schedule；真正写盘时在 mapperLock 内取最新完整
     * [MappingSnapshot]；STOP/E-STOP/引擎停止/onDestroy/滑杆结束通过 [flushMappingPersistence] 立即落盘。
     */
    private val mappingPersistDebouncer = MappingPersistDebouncer(
        debounceMs = MAPPING_PERSIST_DEBOUNCE_MS,
        timer = object : MappingPersistDebouncer.Timer {
            override fun schedule(delayMs: Long, onDue: () -> Unit): MappingPersistDebouncer.Cancellable {
                val job = scope.launch {
                    delay(delayMs)
                    onDue()
                }
                return MappingPersistDebouncer.Cancellable { job.cancel() }
            }
        },
        snapshot = {
            synchronized(mapperLock) {
                MappingSnapshot(mapper.config, mapper.manualOffset, waveEngine.config)
            }
        },
        write = { snapshot -> persistMappingSnapshot(snapshot) },
    )

    /** 引擎启停串行化（IO 线程）。 */
    private val engineMutex = Mutex()
    private val generationCounter = AtomicLong(0L)

    @Volatile
    private var desiredEngine: EngineSpec? = null

    @Volatile
    private var activeEngine: Engine? = null

    /**
     * 展示诊断日志的唯一环 + 250ms 批量发布器（Phase 6 Stage 6.1）。
     * Service 与 V4/中继日志都经此入环；**不再进入 UiState**，避免一条日志触发整页状态更新/重组。
     */
    private val logBuffer = ControllerLogBuffer()
    private var logFlushJob: Job? = null
    /** 进程停顿诊断（HyperOS 省电策略冻结会挂起中继/WebSocket；解冻后记录停顿证据）。 */
    private val stallDetector = ProcessStallDetector()
    private var livenessJob: Job? = null

    /** 诊断 UI 订阅的批量发布日志流（旧→新，≤120 行，最多约 4 次/s 更新）。 */
    val logs: StateFlow<List<String>> = logBuffer.published

    @Volatile
    private var foregroundStarted = false

    /** onDestroy 后拒绝新的引擎请求（防止销毁流程与 UI 调用竞态）。 */
    @Volatile
    private var destroyed = false

    /**
     * MotionPipeline.start()/stop() 通过 HandlerThread（带 Looper）执行：
     * SensorManager.registerListener 要求调用线程有 Looper，不能直接在 Dispatchers.IO 上调。
     */
    private lateinit var engineThread: HandlerThread
    private lateinit var engineHandler: Handler
    private lateinit var engineDispatcher: CoroutineDispatcher

    // ───────────── 死手看门狗 / 通知节流 ─────────────
    @Volatile
    private var lastPredictionAtElapsedMs = 0L
    private var lastStaleLogAtMs = 0L
    /** 正常映射时 predictionAgeMs 最多 1s 更新一次，避免 10Hz 的无谓 UI 重组。 */
    private var lastAgePublishAtMs = 0L
    private var lastNotificationText = ""
    private var lastNotificationAtMs = 0L
    /** 通知节流被跳过时挂起的补发（最多一个）；否则状态稳定后不再有触发点，通知会永久停留在旧文案。 */
    private var trailingNotificationRefreshPending = false

    // ───────────── 控制命令防抖 ─────────────
    private val commandLock = Any()
    private var lastCommandName = ""
    private var lastCommandAtMs = 0L

    // ───────────── E-STOP 复位流程 ─────────────
    /** 复位流程串行化：同一时刻只允许一个复位在跑。 */
    private val estopResetLock = Any()
    private var estopResetInFlight = false
    /** 复位令牌：新的急停/复位请求会递增，旧流程在每个阶段检查令牌并自行放弃。 */
    private var estopResetToken = 0L

    inner class LocalBinder : Binder() {
        fun service(): ControllerService = this@ControllerService
    }

    override fun onCreate() {
        super.onCreate()
        createVolumeKeyMediaSession()
        // 日志批量发布节拍（独立于 UiState）：密集日志最多约 4 次/s 推给诊断 UI。
        logFlushJob = scope.launch {
            while (isActive) {
                delay(ControllerLogBuffer.DEFAULT_FLUSH_INTERVAL_MS)
                logBuffer.flushIfDue(SystemClock.elapsedRealtime())
            }
        }
        startLivenessMonitor()
        createNotificationChannel()
        engineThread = HandlerThread("svc-engine-looper").apply { start() }
        engineHandler = Handler(engineThread.looper)
        engineDispatcher = engineHandler.asCoroutineDispatcher()
        // 映射配置/手动偏移在服务（进程）创建时从 JSON 恢复，UI 首帧就能看到上次的值
        restoreMappingState()
        // 急停锁存跨进程恢复：进程被杀后重新拉起时，绝不能把锁存当成“已复位”
        restoreEstopLatch()
    }

    /**
     * Receives remote-volume adjustments without pretending to play audio.
     * OEM routing and ADJUST_SAME-on-release behavior remain device-dependent.
     */
    private fun createVolumeKeyMediaSession() {
        val mediaStrings = quickStrings()
        val provider = object : VolumeProvider(VolumeProvider.VOLUME_CONTROL_RELATIVE, 1, 0) {
            override fun onAdjustVolume(direction: Int) {
                handleVolumeKeyAdjustment(direction)
            }
        }
        volumeKeyMediaSession = runCatching {
            MediaSession(this, "MotionController-VolumeKey-EStop").apply {
                setPlaybackToRemote(provider)
                // MediaSession.postToCallbackDelayed() drops volume adjustments unless a
                // Callback is installed (mCallback != null), even when the remote
                // VolumeProvider is registered. Install an empty callback so
                // MSG_ADJUST_VOLUME reaches provider.onAdjustVolume(); transport actions
                // stay absent and are never used to arm/start control.
                setCallback(object : MediaSession.Callback() {})
                // AOSP selects a default volume session only when PlaybackState.isActive().
                // This is a synthetic control-route state, not actual audio playback.
                setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, mediaStrings.volumeKeyMediaTitle)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, mediaStrings.volumeKeyMediaArtist)
                        .build(),
                )
                setPlaybackState(volumeKeyPlaybackState(active = false))
            }
        }.onFailure {
            log("volume-key MediaSession creation failed: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    private fun volumeKeyPlaybackState(active: Boolean): PlaybackState =
        PlaybackState.Builder()
            .setState(
                if (active) PlaybackState.STATE_PLAYING else PlaybackState.STATE_NONE,
                0L,
                0f,
            )
            .setActions(0L)
            .build()

    private fun setVolumeKeySessionActive(active: Boolean) {
        val session = volumeKeyMediaSession
        if (active) {
            if (session == null) {
                log("volume-key session unavailable; lock-screen key shortcut is not registered")
                _uiState.update { it.copy(volumeKeyStopActive = false, volumeKeyFirstPressPending = false) }
                return
            }
            if (!volumeKeySessionActive) {
                volumeKeyPolicy.reset()
                runCatching {
                    // Android's volume-session picker requires an active PlaybackState.
                    // The state is synthetic and carries no audio or transport actions.
                    session.setPlaybackState(volumeKeyPlaybackState(active = true))
                    session.setActive(true)
                }.onSuccess {
                    volumeKeySessionActive = true
                }.onFailure {
                    runCatching {
                        session.setActive(false)
                        session.setPlaybackState(volumeKeyPlaybackState(active = false))
                    }
                    log("volume-key session activation failed: ${it.message}")
                }
            }
        } else {
            volumeKeyResetJob?.cancel()
            volumeKeyResetJob = null
            volumeKeyPolicy.reset()
            if (volumeKeySessionActive) {
                runCatching {
                    session?.setActive(false)
                    session?.setPlaybackState(volumeKeyPlaybackState(active = false))
                }
            }
            volumeKeySessionActive = false
        }
        _uiState.update {
            it.copy(
                volumeKeyStopActive = volumeKeySessionActive,
                volumeKeyFirstPressPending = false,
            )
        }
    }

    private fun handleVolumeKeyAdjustment(direction: Int) {
        val state = _uiState.value
        if (!volumeKeySessionActive || !state.armed || state.emergencyStopped) return

        val signal = when (direction) {
            AudioManager.ADJUST_RAISE -> VolumeKeySignal.RAISE
            AudioManager.ADJUST_LOWER -> VolumeKeySignal.LOWER
            AudioManager.ADJUST_SAME -> VolumeKeySignal.RELEASE
            else -> return
        }
        val decision = volumeKeyPolicy.onSignal(signal, SystemClock.elapsedRealtime())

        if (signal == VolumeKeySignal.RAISE) {
            volumeKeyResetJob?.cancel()
            volumeKeyResetJob = scope.launch {
                delay(VOLUME_KEY_RESET_DELAY_MS)
                if (volumeKeyPolicy.expire(SystemClock.elapsedRealtime())) {
                    _uiState.update { it.copy(volumeKeyFirstPressPending = false) }
                }
            }
        }

        when (decision) {
            VolumeKeyDecision.FIRST_PRESS -> {
                _uiState.update { it.copy(volumeKeyFirstPressPending = true) }
                vibrateEstopFeedback(doublePulse = false)
                log("volume-key E-STOP: first VOLUME_UP received; waiting for release + second press")
            }
            VolumeKeyDecision.TRIGGER_ESTOP -> {
                volumeKeyResetJob?.cancel()
                log("volume-key E-STOP: double VOLUME_UP received")
                emergencyStop()
                vibrateEstopFeedback(doublePulse = true)
            }
            VolumeKeyDecision.CANCELLED -> {
                _uiState.update { it.copy(volumeKeyFirstPressPending = false) }
            }
            VolumeKeyDecision.RELEASED -> log("volume-key E-STOP: ADJUST_SAME release marker received")
            VolumeKeyDecision.IGNORED -> Unit
        }
    }

    private fun vibrateEstopFeedback(doublePulse: Boolean): Boolean {
        val vibrator = getSystemService(Vibrator::class.java) ?: return false
        if (!vibrator.hasVibrator()) return false
        val timings = if (doublePulse) longArrayOf(0L, 70L, 65L, 70L) else longArrayOf(0L, 28L)
        return runCatching { vibrator.vibrate(VibrationEffect.createWaveform(timings, -1)) }.isSuccess
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            // Phase 5 锁屏快捷操作（通知按钮 / Quick Settings Tile 共用同一处理路径）。
            ACTION_QUICK_STOP, ACTION_QUICK_ESTOP -> {
                val handled = handleQuickAction(intent.action ?: "")
                if (!handled) {
                    // G10：服务/引擎未运行时，该 PendingIntent 可能刚把 Service 创建出来；
                    // 不进入前台、不拉起引擎，并且必须 stopSelf(startId) 收尾本次实例，
                    // 否则会遗留一个没有通知、没有引擎的 Service 实例（及其 HandlerThread）。
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                // 引擎在跑但前台尚未建立（异常恢复/仅绑定场景）：快捷操作后保证回到前台通知语境。
                if (!foregroundStarted) startForegroundSafe()
                return START_STICKY
            }
            else -> {
                val host = intent?.getStringExtra(EXTRA_BIND_HOST)
                    ?: prefs().getString(PREF_BIND_HOST, "127.0.0.1")
                    ?: "127.0.0.1"
                val port = intent?.getIntExtra(EXTRA_PORT, prefs().getInt(PREF_PORT, 9998))
                    ?: prefs().getInt(PREF_PORT, 9998)
                // 先启引擎（置 engineLoading），通知首帧即显示「启动中」而不是「服务未运行」
                startEngine(host, port)
                startForegroundSafe()
                return START_STICKY
            }
        }
    }

    /**
     * Phase 5 锁屏快捷操作（通知按钮 / Tile 共用）：
     *  - [ACTION_QUICK_STOP] → [disarm]（归零 + 清任务，非锁存）；
     *  - [ACTION_QUICK_ESTOP] → [emergencyStop]（锁存；已锁存时幂等重发停止命令，
     *    与 EmergencyScreen 的「重发停止」入口语义一致）。
     * 服务/引擎未运行时忽略（**不**从锁屏/快捷入口静默启动控制）。
     */
    private fun handleQuickAction(action: String): Boolean {
        if (desiredEngine == null && activeEngine == null) {
            log("quick action ignored: engine not running ($action)")
            return false
        }
        when (action) {
            ACTION_QUICK_STOP -> {
                log("quick action: STOP (disarm)")
                disarm()
            }
            ACTION_QUICK_ESTOP -> {
                log("quick action: E-STOP")
                emergencyStop()
            }
        }
        return true
    }

    override fun onDestroy() {
        if (_uiState.value.armed) {
            log("service destroy while ARMED → best-effort E-STOP before relay teardown")
            emergencyStop()
        }
        setVolumeKeySessionActive(false)
        volumeKeyMediaSession?.release()
        volumeKeyMediaSession = null
        destroyed = true
        log("service destroy")
        // 同步收尾（不调用任何 Main dispatcher：引擎线程/IO 都不依赖主线程，避免死锁）：
        // 取消引擎协程 + 归零/停 relay/pipeline，最长 DESTROY_TIMEOUT_MS。
        runCatching {
            runBlocking {
                runCatching { withTimeout(DESTROY_TIMEOUT_MS) { stopEngineAwait() } }
            }
        }
        foregroundStarted = false
        // 停止发布任务（不依赖主线程 ticker：onDestroy 的 runBlocking 期间它可能被阻塞）。
        livenessJob?.cancel()
        livenessJob = null
        logFlushJob?.cancel()
        logFlushJob = null
        // 取消防抖定时器后同步落盘尚未持久化的最终 MappingSnapshot（不能依赖已取消的 scope）。
        scope.cancel()
        flushMappingPersistence()
        // 停止阶段的中继/V4 日志已经由 logSink 写入环；显式发布最后一批给收尾观察者。
        logBuffer.flushNow()
        // 服务销毁 = 进程内没有控制器在跑：快捷入口（Tile/通知）不再展示旧状态（Phase 5）
        ControllerStateHub.reset()
        runCatching { engineHandler.removeCallbacksAndMessages(null) }
        runCatching { engineThread.quitSafely() }
        super.onDestroy()
    }

    // ───────────────────────── 对外控制 API（主线程调用，不做阻塞工作） ─────────────────────────

    /**
     * 请求启动引擎（立即返回，非阻塞）。重复调用幂等。
     * 真正的 relay 启动（≤3s latch）/ 管线启动在 IO/引擎线程执行；期间 UI 状态 engineLoading=true。
     */
    fun startEngine(bindHost: String, port: Int) {
        if (destroyed) {
            log("engine start ignored: service destroyed")
            return
        }
        if (desiredEngine != null) {
            log("engine already started")
            return
        }
        // restoreMappingState 会从 prefs 读回配置；必须先落盘 pending，否则刚拖动但未满 250ms 的新值会被旧值覆盖。
        flushMappingPersistence()
        // 引擎重启时也从持久化恢复（进程未重启、但用户可能刚在 UI 改过配置）
        restoreMappingState()
        val spec = EngineSpec(generationCounter.incrementAndGet(), bindHost, port)
        desiredEngine = spec
        prefs().edit().putString(PREF_BIND_HOST, bindHost).putInt(PREF_PORT, port).apply()
        _uiState.update { it.copy(engineLoading = true, bindHost = bindHost, port = port) }
        scope.launch(Dispatchers.IO) {
            runCatching { reconcileEngines() }.onFailure(::onEngineReconcileFailure)
        }
    }

    /**
     * 请求停止引擎（立即返回，非阻塞）。generation 立即失效，回调/旧事件随即被忽略；
     * 实际的 cancelAndJoin + relay/pipeline 停止在 IO 线程完成。
     */
    fun stopEngine() {
        if (destroyed) return
        if (_uiState.value.armed) {
            log("engine stop requested while ARMED → E-STOP latch first")
            emergencyStop()
        }
        // 即使引擎已停止/启动失败重试路径也要先 flush 配置（早退分支不能丢 pending 值）。
        if (desiredEngine == null && activeEngine == null) {
            flushMappingPersistence()
            log("engine already stopped")
            return
        }
        flushMappingPersistence()
        generationCounter.incrementAndGet()
        desiredEngine = null
        _uiState.update { it.copy(engineLoading = true) }
        scope.launch(Dispatchers.IO) {
            runCatching { reconcileEngines() }.onFailure(::onEngineReconcileFailure)
        }
    }

    /** 开始控制（arming）。会先把映射归零并重置看门狗基线，等待下一个 tick 才可能下发。 */
    fun arm() {
        if (!SafetyManualAcknowledgement.isAccepted(this)) {
            log("arm rejected: first-use safety manual has not been acknowledged")
            return
        }
        if (rejectWhenEstopLatched("arm")) return
        if (_uiState.value.estopResetInProgress) {
            log("arm rejected: E-STOP reset in progress")
            return
        }
        if (rejectDuplicateCommand("arm")) return
        val link = activeEngine?.link
        if (link == null || !link.controlAvailable()) {
            log("arm rejected: link not ready")
            return
        }
        link.setControlLeaseActive(true)
        synchronized(mapperLock) {
            mapper.forceZero()
            // 波形会话随 START 重新计时/相位（持续时间到期锁定也随之解除）
            waveEngine.beginSession(SystemClock.elapsedRealtime())
        }
        lastPredictionAtElapsedMs = SystemClock.elapsedRealtime()
        lastStaleLogAtMs = 0L
        _uiState.update {
            it.copy(
                armed = true,
                targetIntensity = 0,
                currentIntensity = 0,
                recognitionPaused = false,
                restOverrideActive = false,
                predictionAgeMs = 0L,
                engineError = null,
                controlTransition = ControlTransition.STARTING,
                // 操作员在 PRE-FLIGHT 明确点击 START = 接受“设备停止状态无法由本 App 验证”的风险
                estopDeviceStopUnverified = false,
            )
        }
        setVolumeKeySessionActive(true)
        scheduleTransitionEnd(ControlTransition.STARTING)
        log("ARMED · V4 control lease active · volume-key session requested")
        refreshNotification(force = true)
    }

    fun disarm() {
        if (rejectDuplicateCommand("disarm")) {
            // 重复命令不重新下发停止，但也不能让 pending 配置丢失。
            flushMappingPersistence()
            return
        }
        setVolumeKeySessionActive(false)
        val link = activeEngine?.link
        runCatching { link?.setControlLeaseActive(false) }
        synchronized(mapperLock) { mapper.reset(); waveEngine.endSession() }
        runCatching {
            link?.setTargetIntensity(0, 0)
            link?.setTargetIntensity(1, 0)
            // A/B 归零必须**一次**优先入队；两次独立 resetIntensity 会自清队列（Phase 3 审计 B1）
            link?.resetAllIntensities()
            // Phase 4A：若实验性设备波形任务存在，STOP 时一并清除（默认无任务时不产生帧）
            link?.clearPulseTasks()
        }
        _uiState.update {
            it.copy(
                armed = false,
                targetIntensity = 0,
                currentIntensity = 0,
                recognitionPaused = false,
                restOverrideActive = false,
                manualClass = null,
                effectiveClass = -1,
                controlTransition = ControlTransition.STOPPING,
                waveActive = false,
                waveGain = 1f,
                waveRemainingSec = 0,
            )
        }
        scheduleTransitionEnd(ControlTransition.STOPPING)
        log("DISARMED")
        refreshNotification(force = true)
        // 安全停止路径优先执行（上面已归零/清任务/锁存/通知）；随后再 flush 未持久化配置。
        flushMappingPersistence()
    }

    /**
     * 屏幕急停按钮：先给两下连续短振动（70ms / 65ms 间隔 / 70ms），再走同一 [emergencyStop] 锁存链路。
     * 音量键双击急停保留自己的按键反馈（第一次短振、第二次双振），不会在这里重复。
     */
    fun emergencyStopFromButton() {
        val hapticSent = vibrateEstopFeedback(doublePulse = true)
        log("estop button double-pulse haptic=${if (hapticSent) "sent" else "unavailable"}")
        emergencyStop()
    }

    /**
     * 急停页右上角齿轮 → 用户确认后的手动覆盖：强制清除本机急停锁存。
     *
     * 仅用于确认设备已停止、而常规复位无法继续（如 APP/中继离线）的场景：
     *  - 跳过 APP 回执、链路检查与启动自检，直接清锁存；
     *  - 仍先停控制租约、复位映射/包络，并 best-effort 重发 A/B 归零 + clear；
     *  - 清除后保持 DISARMED、目标 0、绝不自动启动；设备停止状态仍为 UNVERIFIED；
     *  - 复位流程进行中（REQUESTED/RESETTING/SELF_CHECK）拒绝覆盖，避免与异步复位竞态。
     */
    fun manualOverrideEmergencyStop(): Boolean {
        if (destroyed) return false
        synchronized(estopResetLock) {
            if (!_uiState.value.emergencyStopped) {
                log("manual estop override ignored: not latched")
                return false
            }
            if (estopResetInFlight) {
                log("manual estop override ignored: reset in progress")
                return false
            }
            estopResetInFlight = true
            estopResetToken++
        }
        try {
            setVolumeKeySessionActive(false)
            runCatching { activeEngine?.link?.setControlLeaseActive(false) }
            synchronized(mapperLock) {
                mapper.reset()
                waveEngine.endSession()
            }
            val link = activeEngine?.link
            // 手动覆盖：不等待回执/自检；链路可用时仍尽量把归零与 clear 再发一次。
            runCatching { link?.emergencyStop() }
            runCatching { link?.clearEmergencyStop() }
            persistEstopLatch(false)
            _uiState.update {
                it.copy(
                    armed = false,
                    emergencyStopped = false,
                    targetIntensity = 0,
                    currentIntensity = 0,
                    recognitionPaused = false,
                    restOverrideActive = false,
                    manualClass = null,
                    effectiveClass = -1,
                    controlTransition = ControlTransition.NONE,
                    waveActive = false,
                    waveGain = 1f,
                    waveRemainingSec = 0,
                    estopResetPhase = EstopResetPhase.NONE,
                    estopResetChecks = emptyList(),
                    estopResetFailure = null,
                    estopResetCompletedAtMs = SystemClock.elapsedRealtime(),
                    // 强制解除锁存不等于确认设备已停止：保持 UNVERIFIED。
                    estopDeviceStopUnverified = true,
                )
            }
            log(
                "! E-STOP MANUAL OVERRIDE：用户强制解除锁存（跳过 APP 回执与自检；已重发归零/clear；" +
                    "保持 DISARMED，不自动启动；DEVICE STOP 仍为 UNVERIFIED）",
            )
            refreshNotification(force = true)
            flushMappingPersistence()
            return true
        } catch (t: Throwable) {
            log("! E-STOP manual override failed: ${t.javaClass.simpleName}: ${t.message}")
            return false
        } finally {
            synchronized(estopResetLock) { estopResetInFlight = false }
        }
    }

    /** 急停：立即归零 + 清任务 + 锁存；需显式 [requestEmergencyReset] 才能恢复。 */
    fun emergencyStop() {
        setVolumeKeySessionActive(false)
        runCatching { activeEngine?.link?.setControlLeaseActive(false) }
        if (rejectDuplicateCommand("estop")) {
            // 重复急停不重发命令，但把此前 pending 配置落盘；安全性不受影响。
            flushMappingPersistence()
            return
        }
        // 新的急停请求会让任何进行中的复位流程作废（令牌递增）
        synchronized(estopResetLock) { estopResetToken++ }
        synchronized(mapperLock) { mapper.reset(); waveEngine.endSession() }
        runCatching { activeEngine?.link?.emergencyStop() }
        persistEstopLatch(true)
        _uiState.update {
            it.copy(
                armed = false,
                emergencyStopped = true,
                targetIntensity = 0,
                currentIntensity = 0,
                recognitionPaused = false,
                restOverrideActive = false,
                manualClass = null,
                effectiveClass = -1,
                controlTransition = ControlTransition.NONE,
                waveActive = false,
                waveGain = 1f,
                waveRemainingSec = 0,
                // 复位流程状态清零：新的锁存必须重新走复位
                estopResetPhase = EstopResetPhase.NONE,
                estopResetChecks = emptyList(),
                estopResetFailure = null,
                estopResetCompletedAtMs = 0L,
                // 本工程没有 BLE 停止回执：设备是否真的停止无法由 App 验证
                estopDeviceStopUnverified = true,
            )
        }
        log("EMERGENCY STOP（latch persisted; output zero + clear; device confirmation unavailable）")
        refreshNotification(force = true)
        // 急停安全动作（归零/clear/锁存/通知）全部完成后再同步 flush；不得把持久化放到安全命令之前。
        flushMappingPersistence()
    }

    /**
     * 请求复位 E-STOP（异步状态机；不阻塞调用线程）。
     *
     * 安全约束：
     *  - 只有锁存状态可复位；复位期间重复请求会被忽略；
     *  - 必须先通过链路检查（服务/中继/APP/设备在线），否则失败并保持锁存；
     *  - 未收到 APP 回执时重新下发 A/B 归零 + clear（幂等），超时 → 失败保持锁存；
     *  - 启动自检（模型/scaler）失败 → 失败保持锁存；
     *  - 成功后只清锁存，**不启动控制、不发送新的输出指令**；设备停止状态仍标记为未验证。
     */
    fun requestEmergencyReset() {
        if (destroyed) return
        val token = synchronized(estopResetLock) {
            if (!_uiState.value.emergencyStopped) {
                log("estop reset ignored: not latched")
                return
            }
            if (estopResetInFlight) {
                log("estop reset ignored: already in progress")
                return
            }
            estopResetInFlight = true
            ++estopResetToken
        }
        _uiState.update {
            it.copy(
                estopResetPhase = EstopResetPhase.REQUESTED,
                estopResetChecks = emptyList(),
                estopResetFailure = null,
                estopResetCompletedAtMs = 0L,
            )
        }
        log("E-STOP RESET REQUESTED")
        refreshNotification(force = true)
        scope.launch { performEstopReset(token) }
    }

    /**
     * 复位主流程。每个阶段前检查令牌：期间用户再次触发急停/新的复位请求会让本流程静默放弃。
     */
    private suspend fun performEstopReset(token: Long) {
        try {
            fun current(): Boolean = synchronized(estopResetLock) {
                estopResetToken == token && _uiState.value.emergencyStopped
            }

            var link = activeEngine?.link
            var engine = activeEngine
            if (engine == null || link == null) {
                failEstopReset(token, EstopResetFailureCode.SERVICE_OFFLINE)
                return
            }

            // ── 阶段 1：RESETTING（链路检查 + 重发停止命令 + 等待 APP 回执）──
            publishEstopResetPhase(EstopResetPhase.RESETTING, link, engine)
            delay(ESTOP_RESET_STAGE_DELAY_MS)
            if (!current()) return

            val linkFailure = EstopResetPolicy.evaluateLinks(resetSnapshot(engine, link))
            if (linkFailure != null) {
                failEstopReset(token, linkFailure.code, linkFailure.detail)
                return
            }

            if (EstopResetPolicy.needsStopReissue(resetSnapshot(engine, link))) {
                log("estop reset: re-issuing A/B zero + clear (stop command not acknowledged yet)")
                runCatching { link.emergencyStop() }
                val acked = awaitEstopAck(token, link)
                if (!acked) {
                    failEstopReset(
                        token,
                        EstopResetFailureCode.STOP_COMMAND_NOT_ACKED,
                        // 只带真实链路错误；不要把上一次会话的 reason 当成本次失败原因
                        link.state.value.lastError,
                    )
                    return
                }
            }
            if (!current()) return
            if (activeEngine?.link !== link) {
                failEstopReset(token, EstopResetFailureCode.LINK_REPLACED)
                return
            }
            // 重发之后仍不满足“停止帧已入队 + APP 已回执” → 不能继续复位
            resetSnapshot(engine, link).let { afterReissue ->
                val stopFailure = EstopResetPolicy.evaluateLink(afterReissue)
                if (stopFailure != null) {
                    failEstopReset(token, stopFailure.code, stopFailure.detail)
                    return
                }
            }

            // ── 阶段 2：SELF_CHECK（模型 / scaler）──
            publishEstopResetPhase(EstopResetPhase.SELF_CHECK, link, engine)
            delay(ESTOP_RESET_STAGE_DELAY_MS)
            if (!current()) return
            engine = activeEngine
            link = engine?.link
            if (engine == null || link == null) {
                failEstopReset(token, EstopResetFailureCode.SERVICE_OFFLINE)
                return
            }
            val snapshot = resetSnapshot(engine, link)
            val selfCheckFailure = EstopResetPolicy.evaluateSelfCheck(snapshot)
            if (selfCheckFailure != null) {
                failEstopReset(token, selfCheckFailure.code, selfCheckFailure.detail)
                return
            }
            // 自检期间链路可能再次断开（需求：复位过程中设备再次断开）→ 用具体原因中止，
            // 而不是笼统报“未回执”。
            val finalLinkFailure = EstopResetPolicy.evaluateLink(snapshot)
            if (finalLinkFailure != null) {
                failEstopReset(token, finalLinkFailure.code, finalLinkFailure.detail)
                return
            }
            if (!snapshot.appAcked) {
                failEstopReset(token, EstopResetFailureCode.STOP_COMMAND_NOT_ACKED)
                return
            }
            if (!EstopResetPolicy.canClearLatch(snapshot)) {
                failEstopReset(token, EstopResetFailureCode.UNKNOWN)
                return
            }

            // ── 成功：先固化最终检查清单，确认令牌未被新的急停请求覆盖，再清锁存 ──
            val finalChecks = EstopResetPolicy.checks(snapshot)
            synchronized(estopResetLock) {
                if (estopResetToken != token) return // 期间又被急停/新复位：保持锁存
            }
            runCatching { link.clearEmergencyStop() }
            persistEstopLatch(false)
            synchronized(estopResetLock) {
                if (estopResetToken != token) return // 清除期间被新急停覆盖：不再写“已解除”状态
            }
            _uiState.update {
                it.copy(
                    emergencyStopped = false,
                    armed = false,
                    targetIntensity = 0,
                    currentIntensity = 0,
                    recognitionPaused = false,
                    restOverrideActive = false,
                    manualClass = null,
                    effectiveClass = -1,
                    controlTransition = ControlTransition.NONE,
                    waveActive = false,
                    waveGain = 1f,
                    waveRemainingSec = 0,
                    estopResetPhase = EstopResetPhase.NONE,
                    estopResetChecks = finalChecks,
                    estopResetFailure = null,
                    estopResetCompletedAtMs = SystemClock.elapsedRealtime(),
                    // 复位成功 ≠ 设备已确认停止：BLE 无回执，保持 UNVERIFIED
                    estopDeviceStopUnverified = true,
                )
            }
            log(
                "E-STOP RESET COMPLETE：锁存已清除，未启动控制；" +
                    "DEVICE STOP 仍为 UNVERIFIED（BLE 无回执），恢复 OPERATION 后保持 DISARMED，需操作员确认后再 START",
            )
            refreshNotification(force = true)
        } catch (t: Throwable) {
            log("E-STOP reset crashed: ${t.javaClass.simpleName}: ${t.message}")
            failEstopReset(token, EstopResetFailureCode.UNKNOWN, t.message)
        } finally {
            synchronized(estopResetLock) { estopResetInFlight = false }
        }
    }

    /** 轮询等待 APP 回执；期间持续刷新检查清单，超时返回 false（不修改锁存）。 */
    private suspend fun awaitEstopAck(token: Long, link: DglabLinkApi): Boolean {
        val deadline = SystemClock.elapsedRealtime() + ESTOP_ACK_TIMEOUT_MS
        var lastChecks = emptyList<EstopResetCheck>()
        while (SystemClock.elapsedRealtime() < deadline) {
            val current = synchronized(estopResetLock) {
                estopResetToken == token && _uiState.value.emergencyStopped
            }
            if (!current) return false
            val engine = activeEngine
            if (engine == null) return false
            val checks = EstopResetPolicy.checks(resetSnapshot(engine, link))
            if (checks != lastChecks) {
                lastChecks = checks
                _uiState.update { it.copy(estopResetChecks = checks) }
            }
            if (link.state.value.estopAppAcked) return true
            delay(ESTOP_ACK_POLL_MS)
        }
        return false
    }

    private fun publishEstopResetPhase(phase: EstopResetPhase, link: DglabLinkApi?, engine: Engine?) {
        val checks = if (engine != null && link != null) {
            EstopResetPolicy.checks(resetSnapshot(engine, link))
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                estopResetPhase = phase,
                estopResetChecks = checks,
                estopResetFailure = null,
            )
        }
    }

    private fun failEstopReset(token: Long, code: EstopResetFailureCode, detail: String? = null) {
        val stale = synchronized(estopResetLock) { estopResetToken != token }
        if (stale) {
            log("estop reset abandoned (superseded) before failure: $code")
            return
        }
        val engine = activeEngine
        val link = engine?.link
        val checks = if (engine != null && link != null) {
            EstopResetPolicy.checks(resetSnapshot(engine, link))
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                // 保持 emergencyStopped = true：失败绝不允许绕过锁存
                emergencyStopped = true,
                estopResetPhase = EstopResetPhase.FAILED,
                estopResetChecks = checks,
                estopResetFailure = EstopResetFailure(code, detail),
            )
        }
        log("E-STOP RESET FAILED: $code${detail?.let { " ($it)" } ?: ""} — latch remains engaged")
        refreshNotification(force = true)
    }

    /** 复位决策快照：只读当前引擎/链路/管线状态，不做任何副作用。 */
    private fun resetSnapshot(engine: Engine?, link: DglabLinkApi?): EstopResetLinkSnapshot {
        val linkState = link?.state?.value
        val pipelineStatus = engine?.pipeline?.status?.value
        return EstopResetLinkSnapshot(
            serviceRunning = _uiState.value.serviceRunning && engine != null,
            engineAvailable = engine != null && activeEngine === engine,
            relayRunning = linkState?.relayRunning == true,
            appConnected = linkState?.appConnected == true,
            deviceReady = linkState?.deviceReady == true,
            stopIssued = linkState?.estopIssued == true,
            framesQueued = linkState?.estopFramesQueued == true,
            appAcked = linkState?.estopAppAcked == true,
            ackReason = linkState?.estopAckReason,
            modelLoaded = pipelineStatus?.modelLoaded == true,
            scalerValid = pipelineStatus?.scalerValid == true,
        )
    }

    /**
     * 人工接管：用户显式指定控制类别（只改变选择哪个 classBase，不改映射公式/安全限制）。
     * 接管持续到用户归还（[returnToAuto]）或安全机制终止会话（disarm/急停/断连/引擎重启）。
     */
    fun overrideMotionClass(index: Int) {
        if (rejectWhenEstopLatched("manual override")) return
        val cls = MotionClass.of(index)
        if (cls == null) {
            log("manual override rejected: invalid class $index")
            return
        }
        synchronized(mapperLock) {
            if (!mapper.setManualClass(index)) {
                log("manual override rejected by mapper: $index")
                return
            }
        }
        val st = _uiState.value
        _uiState.update {
            it.copy(
                manualClass = index,
                effectiveClass = index,
                // 人工接管不改模型结果，仅同步一次展示口径
                stableClass = it.stableClass,
                targetIntensity = it.targetIntensity,
                currentIntensity = st.currentIntensity,
            )
        }
        log(
            "MANUAL OVERRIDE → ${cls.name}（base=${mapper.effectiveBase.toInt()} " +
                "offset=${mapper.manualOffset.toInt()} targetRaw=${mapper.targetRaw.toInt()}）",
        )
        refreshNotification(force = true)
    }

    /**
     * 归还自动控制（RETURN TO AUTO）。
     *
     * 安全约束：模型结果必须**新鲜且可用**（管线运行、有稳定类别、未处于看门狗暂停、年龄 ≤3s），
     * 否则拒绝归还并保持人工接管——绝不沿用陈旧模型结果恢复自动控制。
     * 切换前后 targetRaw 的变化仍由 mapper 的 slew 限制，不会产生输出阶跃。
     *
     * @return true 表示已归还自动；false 表示被拒绝（原因已写日志/可由 UI 预先判断）。
     */
    fun returnToAuto(): Boolean {
        if (rejectWhenEstopLatched("return-to-auto")) return false
        if (_uiState.value.manualClass == null) return true
        val st = _uiState.value
        val age = predictionAge(SystemClock.elapsedRealtime())
        val modelValid = st.pipeline.running &&
            st.prediction != null &&
            st.stableClass >= 0 &&
            !st.recognitionPaused &&
            age <= RETURN_TO_AUTO_MAX_AGE_MS
        if (!modelValid) {
            log(
                "return-to-auto rejected: model data invalid/stale " +
                    "(running=${st.pipeline.running} stable=${st.stableClass} paused=${st.recognitionPaused} " +
                    "age=${if (age == Long.MAX_VALUE) "n/a" else "${age}ms"})",
            )
            refreshNotification(force = true)
            return false
        }
        val (oldTarget, newTarget, newClass) = synchronized(mapperLock) {
            val before = mapper.targetRaw
            mapper.setManualClass(null)
            Triple(before, mapper.targetRaw, mapper.effectiveClassIndex)
        }
        _uiState.update {
            it.copy(manualClass = null, effectiveClass = newClass)
        }
        log(
            "RETURN TO AUTO（model stable=${MotionClass.of(st.stableClass)?.name} " +
                "targetRaw ${oldTarget.toInt()}→${newTarget.toInt()}，slew 限速）",
        )
        refreshNotification(force = true)
        return true
    }

    fun setManualOffset(value: Float) {
        if (rejectWhenEstopLatched("manual offset")) return
        // 内存立即生效；UiState 立即更新；JSON/磁盘推迟到 250ms 尾沿（或手势结束/STOP/E-STOP 强制 flush）。
        val applied = synchronized(mapperLock) {
            mapper.setManualOffset(value)
            mapper.manualOffset
        }
        _uiState.update { it.copy(manualOffset = applied) }
        scheduleMappingPersist()
    }

    fun updateMappingConfig(config: MappingConfig) {
        if (rejectWhenEstopLatched("mapping update")) return
        val (cfg, offset) = synchronized(mapperLock) {
            mapper.updateConfig(config)
            mapper.config to mapper.manualOffset
        }
        _uiState.update { it.copy(mapping = cfg, manualOffset = offset) }
        log("mapping updated: max=${cfg.safetyMax} base=${cfg.classBase}")
        scheduleMappingPersist()
    }

    /**
     * 更新本地波形（强度包络合成）配置并持久化。
     *
     * 只改变映射输出的调制方式：不放大输出、不绕过 safetyMax/slew/急停/断连归零；
     * 协议限制（V4 无法切换 DG-LAB APP 波形）与安全约定见 `mapping/Waveform.kt`。
     * 关闭开关立即结束会话；启用后由控制循环在下一次 tick 开始计时/相位。
     */
    fun setWaveConfig(config: WaveConfig) {
        if (rejectWhenEstopLatched("wave config")) return
        val safe = config.sanitized()
        // 配置设置与 UiState.wave 发布放在同一 mapperLock 临界区，和 controlLoop 到期自动关闭线性化，
        // 避免到期线程/用户设置在锁外互相以旧值覆盖 UI（Stage 6.2 并发修复）。
        val effective = synchronized(mapperLock) {
            waveEngine.setConfig(safe)
            val applied = waveEngine.config
            _uiState.update { it.copy(wave = applied) }
            applied
        }
        log(
            "wave updated: enabled=${effective.enabled} shape=${effective.shape.id} " +
                "f=${effective.frequencyHz}Hz depth=${effective.depthPercent}% duration=${effective.durationSec}s",
        )
        scheduleMappingPersist()
    }

    /**
     * E-STOP 锁存期间拒绝普通控制操作（Service 层防御：即使 UI 被绕过/旧入口仍存在，
     * 也不能在锁存状态下启动控制、改映射或改波形）。
     */
    private fun rejectWhenEstopLatched(action: String): Boolean {
        if (!_uiState.value.emergencyStopped) return false
        log("$action rejected: E-STOP latched (reset required)")
        return true
    }

    /**
     * 控制命令防抖：同一命令在 [COMMAND_DEBOUNCE_MS] 内重复调用会被忽略，防止连续点击
     * 造成重复下发（尤其是急停的 A/B 归零 + clear 帧）。
     */
    private fun rejectDuplicateCommand(name: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        synchronized(commandLock) {
            if (name == lastCommandName && now - lastCommandAtMs < COMMAND_DEBOUNCE_MS) {
                log("command ignored (debounce): $name")
                return true
            }
            lastCommandName = name
            lastCommandAtMs = now
            return false
        }
    }

    /** STARTING/STOPPING 窗口结束：只清掉本次过渡标记，真实状态以 armed/链路为准。 */
    private fun scheduleTransitionEnd(transition: ControlTransition) {
        scope.launch {
            delay(TRANSITION_SETTLE_MS)
            _uiState.update {
                if (it.controlTransition == transition) it.copy(controlTransition = ControlTransition.NONE) else it
            }
            // 过渡标记也是通知标题的一部分（STARTING/STOPPING → RUNNING/STANDBY），结束时补一次刷新
            refreshNotification(force = true)
        }
    }

    // ───────────────────────── 引擎启停收敛 ─────────────────────────

    /**
     * 把引擎状态收敛到 [desiredEngine]。任何线程可调用（阻塞调用都在独立线程/IO 上），
     * 由 [engineMutex] 串行化。循环处理“收敛过程中又有新请求”的情况。
     */
    private suspend fun reconcileEngines() {
        engineMutex.withLock {
            while (true) {
                val spec = desiredEngine
                val active = activeEngine
                if (spec == null) {
                    if (active == null) {
                        publishEngineLoading(false)
                        return
                    }
                    stopEngineResources(active)
                    activeEngine = null
                    publishStoppedState(active.spec)
                    continue
                }
                if (active != null && active.spec == spec) {
                    publishEngineLoading(false)
                    return
                }
                if (active != null) {
                    stopEngineResources(active)
                    activeEngine = null
                    publishStoppedState(active.spec)
                }
                if (desiredEngine != spec) continue

                // 引擎启动失败自动重试一次（问题4：快速重启时 relay 端口释放竞态偶发 BindException）。
                // generation 守卫：重试等待期间收到 stop/新请求（desiredEngine 换代/服务销毁）即放弃。
                var engine: Engine? = null
                var lastFailure: Throwable? = null
                for (attempt in 0..1) {
                    if (attempt > 0) {
                        log("engine start retry after ${ENGINE_START_RETRY_DELAY_MS}ms (gen=${spec.generation})")
                        delay(ENGINE_START_RETRY_DELAY_MS)
                        if (destroyed || desiredEngine != spec) break
                    }
                    try {
                        engine = createEngine(spec)
                        lastFailure = null
                        break
                    } catch (t: Throwable) {
                        lastFailure = t
                        log("engine start failed: ${t.javaClass.simpleName}: ${t.message}")
                    }
                }

                val started = engine
                if (started == null) {
                    if (desiredEngine == spec) {
                        desiredEngine = null
                        publishStoppedState(spec)
                    }
                    _uiState.update {
                        it.copy(
                            engineError = "引擎启动失败: " +
                                "${lastFailure?.message ?: lastFailure?.javaClass?.simpleName}",
                        )
                    }
                    publishEngineLoading(false)
                    // publishStoppedState 先于 engineError 写入，需在错误落定后再刷新一次，
                    // 否则锁屏通知会停留在旧的“服务未运行”而不是真实的 FAULT。
                    refreshNotification(force = true)
                    continue
                }

                if (desiredEngine != spec) {
                    // 启动期间收到 stop/新请求：立即回收刚启动的引擎，再由下一轮处理最新请求
                    stopEngineResources(started)
                    publishStoppedState(spec)
                    continue
                }

                activeEngine = started
                launchEngineJobs(started)
                publishRunningState(started)
                publishEngineLoading(false)
                return
            }
        }
    }

    /** 创建并启动 link+pipeline（阻塞工作全在 IO / 引擎 Looper 线程），失败时自行清理。 */
    private suspend fun createEngine(spec: EngineSpec): Engine {
        val engine = Engine(spec)
        try {
            withContext(Dispatchers.IO) {
                // Phase 6：协议/中继日志逐行直写 Service 唯一展示环（不再复制 200 行快照/收集 flow）。
                val newLink = V4Link(logSink = logBuffer::append)
                engine.link = newLink
                // 复用上次的 targetId，保证 DG-LAB APP 里手输的地址跨重启/切绑定地址都不变
                newLink.start(spec.bindHost, spec.port, prefs().getString(PREF_TARGET_ID, null))
            }
            withContext(engineDispatcher) {
                val newPipeline = MotionPipeline(this@ControllerService)
                engine.pipeline = newPipeline
                newPipeline.start { prediction -> onEnginePrediction(engine, prediction) }
            }
            return engine
        } catch (t: Throwable) {
            // 部分启动成功也要收干净，避免半启动的 relay 线程泄漏
            runCatching { withContext(Dispatchers.IO) { engine.pipeline?.stop() } }
            runCatching {
                withContext(Dispatchers.IO) {
                    engine.link?.let { link ->
                        runCatching { link.emergencyStop() }
                        runCatching { link.stop() }
                    }
                }
            }
            runCatching { engine.job.cancel() }
            throw t
        }
    }

    /** 在引擎自己的作用域里启动 2 个 collector + 控制循环；全部随 [Engine.job] 一起取消。 */
    private fun launchEngineJobs(engine: Engine) {
        val link = engine.link ?: return
        val pipeline = engine.pipeline ?: return
        engine.scope.launch {
            link.state.collect { st -> if (isActiveEngine(engine)) onLinkState(engine, st) }
        }
        // 日志不再经 flow 收集：V4Link(logSink = logBuffer::append) 已在产生时逐行写入唯一日志环，
        // 因而 engine.job 取消后停止阶段的协议/中继日志也不会丢失。
        engine.scope.launch {
            pipeline.status.collect { st ->
                if (isActiveEngine(engine)) _uiState.update { it.copy(pipeline = st) }
            }
        }
        engine.scope.launch { controlLoop(engine) }
    }

    /** 取消该引擎的全部协程并停 relay/pipeline；返回后该实例不再产生任何状态更新。 */
    private suspend fun stopEngineResources(engine: Engine) {
        // 先取消 collectors/控制循环并等待结束：之后 link/pipeline 的收尾事件不会再写 UiState
        runCatching { engine.job.cancelAndJoin() }
        withContext(Dispatchers.IO) {
            runCatching { engine.link?.emergencyStop() }
            runCatching { engine.pipeline?.stop() } // 内部最多等 300ms
            runCatching { engine.link?.stop() }     // 内部最多等 500ms
        }
        synchronized(mapperLock) { mapper.reset(); waveEngine.endSession() }
        lastPredictionAtElapsedMs = 0L
        lastStaleLogAtMs = 0L
    }

    /** 仅当前 desired 请求对应的引擎才允许写状态（丢弃旧 link/旧 pipeline 的回调）。 */
    private fun isActiveEngine(engine: Engine): Boolean =
        activeEngine === engine && desiredEngine?.generation == engine.spec.generation

    private fun onEngineReconcileFailure(t: Throwable) {
        log("engine reconcile failed: ${t.javaClass.simpleName}: ${t.message}")
        publishEngineLoading(false)
    }

    // ───────────────────────── 状态发布 ─────────────────────────

    private fun publishEngineLoading(loading: Boolean) {
        if (_uiState.value.engineLoading == loading) return
        _uiState.update { it.copy(engineLoading = loading) }
    }

    private fun publishRunningState(engine: Engine) {
        val link = engine.link
        val address = runCatching { link?.clientUrl() ?: "" }.getOrDefault("")
        _uiState.update {
            it.copy(
                serviceRunning = true,
                engineLoading = false,
                engineError = null,
                bindHost = engine.spec.bindHost,
                port = engine.spec.port,
                armed = false,
                targetIntensity = 0,
                currentIntensity = 0,
                mapping = mapper.config,
                manualOffset = mapper.manualOffset,
                address = address,
                qrPayload = buildQrPayload(address),
                recognitionPaused = false,
                restOverrideActive = false,
                predictionAgeMs = 0L,
                manualClass = null,
                effectiveClass = -1,
                controlTransition = ControlTransition.NONE,
                link = link?.state?.value ?: it.link,
                // 急停锁存跨引擎重启保留：必须显式解除，避免“重启中继”绕过安全锁
            )
        }
        lastPredictionAtElapsedMs = 0L
        lastStaleLogAtMs = 0L
        lastAgePublishAtMs = 0L
        // 若急停仍锁存，把新引擎的 link 也同步到锁存态（不会下发任何强度）
        if (_uiState.value.emergencyStopped) {
            runCatching { link?.emergencyStop() }
        }
        refreshNotification(force = true)
    }

    private fun publishStoppedState(spec: EngineSpec?) {
        val previous = _uiState.value
        _uiState.value = UiState(
            serviceRunning = false,
            engineLoading = false,
            bindHost = spec?.bindHost ?: previous.bindHost,
            port = spec?.port ?: previous.port,
            mapping = mapper.config,
            manualOffset = mapper.manualOffset,
            // 波形是用户配置（非引擎会话状态）：STOP 后 UI 保持配置，只复位运行时显示字段（审计 S3）
            wave = synchronized(mapperLock) { waveEngine.config },
            // 急停锁存必须跨引擎停止/重启保留，只能由复位流程显式解除
            emergencyStopped = previous.emergencyStopped,
            estopResetPhase = previous.estopResetPhase,
            estopResetChecks = previous.estopResetChecks,
            estopResetFailure = previous.estopResetFailure,
            estopResetCompletedAtMs = previous.estopResetCompletedAtMs,
            estopDeviceStopUnverified = previous.estopDeviceStopUnverified,
            engineError = previous.engineError,
        )
        lastPredictionAtElapsedMs = 0L
        lastStaleLogAtMs = 0L
        lastAgePublishAtMs = 0L
        refreshNotification(force = true)
    }

    // ───────────────────────── 推理 / 链路回调 ─────────────────────────

    /** 推理回调（ML 推理线程）：记录到达时刻，再切到引擎线程处理映射。 */
    private fun onEnginePrediction(engine: Engine, prediction: MotionPrediction) {
        if (!isActiveEngine(engine)) return
        lastPredictionAtElapsedMs = SystemClock.elapsedRealtime()
        engine.scope.launch {
            if (isActiveEngine(engine)) handlePrediction(engine, prediction)
        }
    }

    private fun handlePrediction(engine: Engine, prediction: MotionPrediction) {
        val stable: Int
        val effective: Int
        val manual: Int?
        val rest: Boolean
        val probs: List<Float>
        val target: Float
        synchronized(mapperLock) {
            stable = mapper.onPrediction(prediction)
            effective = mapper.effectiveClassIndex
            manual = mapper.manualClassIndex
            rest = mapper.restOverrideActive
            probs = mapper.smoothedProbs().toList()
            target = mapper.targetRaw
        }
        Log.i(
            MAP_TAG,
            "pred=${prediction.motionClass?.name} stable=$stable effective=$effective manual=$manual " +
                "target=${target.toInt()} rest=$rest gyro=${prediction.gyroMean} accStd=${prediction.accStd}",
        )
        val wasPaused = _uiState.value.recognitionPaused
        _uiState.update {
            it.copy(
                prediction = prediction,
                smoothedProbs = probs,
                stableClass = stable,
                effectiveClass = effective,
                manualClass = manual,
                scalerValid = engine.pipeline?.status?.value?.scalerValid ?: false,
                recognitionPaused = false,
                restOverrideActive = rest,
                predictionAgeMs = 0L,
            )
        }
        if (wasPaused) {
            lastAgePublishAtMs = 0L
            log("watchdog: prediction resumed（已清 paused，正常 2 窗口映射，不自动 re-arm）")
        }
        // STANDBY 下类别/暂停标记变化不会触发控制循环写状态；
        // 每秒一次的非强制刷新按签名去重，保证通知第三行不长期停留在旧类别（仍是节流，不是强制发）。
        refreshNotification(force = wasPaused)
    }

    private fun onLinkState(engine: Engine, linkState: DglabState) {
        if (!isActiveEngine(engine)) return
        val current = _uiState.value
        val activeDeviceConnected = linkState.devices.any {
            it.slotId == linkState.activeSlotId && it.connected
        }
        if (current.armed && (
                !linkState.appConnected ||
                    !activeDeviceConnected ||
                    linkState.emergencyStopped
                )
        ) {
            log("control link lost / device unavailable while ARMED → E-STOP latch")
            emergencyStop()
        }
        // APP 掉线 → 立即停止下发并归零
        val connected = linkState.appConnected
        val clientIds = linkState.appClientIds
        // 半开旧连接尚未触发 onClose 时，APP 可能以新 clientId 重连：只要 attached 集合变化，
        // 旧会话的 ARMED 状态就不能延续（Phase 3 审计 C1：否则用户没再点 START 也会继续下发）。
        val newSessionWhileConnected =
            connected && engine.appWasConnected && clientIds != engine.appClientIds
        if (engine.appWasConnected && !connected) {
            synchronized(mapperLock) { mapper.reset(); waveEngine.endSession() }
            if (_uiState.value.armed) log("APP disconnected → disarmed")
            _uiState.update {
                it.copy(
                    armed = false,
                    targetIntensity = 0,
                    currentIntensity = 0,
                    recognitionPaused = false,
                    restOverrideActive = false,
                    manualClass = null,
                    effectiveClass = -1,
                    controlTransition = ControlTransition.NONE,
                    waveActive = false,
                    waveGain = 1f,
                    waveRemainingSec = 0,
                )
            }
        } else if (newSessionWhileConnected) {
            synchronized(mapperLock) { mapper.reset(); waveEngine.endSession() }
            if (_uiState.value.armed) {
                log("APP session changed (${engine.appClientIds} → $clientIds) → disarmed（新会话不延续 ARMED）")
            }
            _uiState.update {
                it.copy(
                    armed = false,
                    targetIntensity = 0,
                    currentIntensity = 0,
                    recognitionPaused = false,
                    restOverrideActive = false,
                    manualClass = null,
                    effectiveClass = -1,
                    controlTransition = ControlTransition.NONE,
                    waveActive = false,
                    waveGain = 1f,
                    waveRemainingSec = 0,
                )
            }
        }
        engine.appWasConnected = connected
        engine.appClientIds = clientIds

        // 持久化 targetId：地址在 APP 侧保持不变，避免重启后 APP 拿旧 tid 被 4001 拒绝
        if (linkState.targetId.isNotBlank() &&
            prefs().getString(PREF_TARGET_ID, null) != linkState.targetId
        ) {
            prefs().edit().putString(PREF_TARGET_ID, linkState.targetId).apply()
        }

        val address = if (linkState.targetId.isBlank()) "" else runCatching {
            engine.link?.clientUrl() ?: ""
        }.getOrDefault("")
        _uiState.update {
            it.copy(
                link = linkState,
                emergencyStopped = linkState.emergencyStopped || it.emergencyStopped,
                address = address,
                qrPayload = buildQrPayload(address),
            )
        }
        refreshNotification()
    }

    // ───────────────────────── 控制循环 ─────────────────────────

    private suspend fun controlLoop(engine: Engine) {
        var lastTickAt = SystemClock.elapsedRealtime()
        while (currentCoroutineContext().isActive) {
            delay(TICK_MS)
            if (!isActiveEngine(engine)) break
            val now = SystemClock.elapsedRealtime()
            // 用单调时钟计算 dt，并钳制到 [0, 200]ms：主线程卡顿/后台调度不会造成强度跳变
            val dt = (now - lastTickAt).coerceIn(0L, MappingConfig.MAX_DT_MS)
            lastTickAt = now

            val st = _uiState.value
            if (!st.armed || st.emergencyStopped) continue
            val link = engine.link ?: continue

            if (!link.controlAvailable()) {
                log("watchdog: control link unavailable while ARMED → E-STOP latch")
                emergencyStop()
                continue
            }
            // The V4 relay ticker enforces this deadline independently of the service control coroutine.
            link.renewControlLease()

            val age = predictionAge(now)
            if (age > PREDICTION_STALE_MS) {
                // Stale motion input is a latched stop, not a temporary pause that can resume on a late frame.
                log("watchdog: prediction stale ${age}ms while ARMED → E-STOP latch")
                emergencyStop()
                continue
            }

            // 映射输出 → 本地波形（强度包络）调制 → 链路目标。
            // 包络只向下调制、不放大；上限不可破（base 已过 safetyMax/slew，链路层 MAX_STEP 再限速），
            // 见 mapping/Waveform.kt。
            var waveExpired = false
            var waveRemaining = 0
            val (base, waveTick) = synchronized(mapperLock) {
                val mapped = mapper.step(dt)
                val tick = waveEngine.tick(mapped, now)
                if (tick.expired) {
                    // 持续时间到期：自动关闭开关。与 tick 同一把锁处理，
                    // 用户并发 setWaveConfig 不会被这次自动关闭覆盖（审计 S2）。
                    waveEngine.setConfig(waveEngine.config.copy(enabled = false))
                    waveExpired = true
                    // UiState.wave 的发布也放进同一临界区，避免锁外回写旧 UiState 覆盖并发的新用户配置。
                    _uiState.update {
                        it.copy(wave = waveEngine.config, waveActive = false, waveGain = 1f, waveRemainingSec = 0)
                    }
                }
                waveRemaining = waveEngine.remainingSec(now)
                mapped to tick
            }
            if (waveExpired) {
                log("wave: duration reached → auto disabled")
                // 不再绕过去抖直接写盘；写时刻 snapshot 会读到最新完整配置（含到期 disabled 与并发新配置）。
                scheduleMappingPersist()
            }
            val intensity = waveTick.output
            runCatching {
                link.setTargetIntensity(0, intensity)
                link.setTargetIntensity(1, intensity)
            }
            // predictionAgeMs 最多 1s 刷新一次，避免每 tick 都产生新 UiState（10Hz 重组）
            val publishAge = if (now - lastAgePublishAtMs >= AGE_PUBLISH_INTERVAL_MS) {
                lastAgePublishAtMs = now
                age
            } else {
                _uiState.value.predictionAgeMs
            }
            if (_uiState.value.targetIntensity != intensity ||
                _uiState.value.currentIntensity != intensity ||
                _uiState.value.predictionAgeMs != publishAge ||
                _uiState.value.waveActive != waveTick.active ||
                _uiState.value.waveGain != waveTick.gain ||
                _uiState.value.waveBaseIntensity != base ||
                _uiState.value.waveRemainingSec != waveRemaining
            ) {
                _uiState.update {
                    it.copy(
                        targetIntensity = intensity,
                        currentIntensity = intensity,
                        predictionAgeMs = publishAge,
                        restOverrideActive = mapper.restOverrideActive,
                        waveActive = waveTick.active,
                        waveGain = waveTick.gain,
                        waveBaseIntensity = base,
                        waveRemainingSec = waveRemaining,
                    )
                }
                // 强度/波形进入通知标题与签名；无变化时 refreshNotification 自行按签名去重
                refreshNotification()
            }
        }
    }

    /** 距最近一次推理到达的时长（ms）；从未收到过返回 Long.MAX_VALUE。 */
    private fun predictionAge(now: Long): Long {
        val last = lastPredictionAtElapsedMs
        return if (last <= 0L) Long.MAX_VALUE else (now - last).coerceAtLeast(0L)
    }

    // ───────────────────────── 日志 / 持久化 / 工具 ─────────────────────────

    /**
     * 当前最新日志快照（含尚未到 250ms 批量窗口的最近行）；供复制日志/导出诊断按需同步读取。
     * 不触发 UiState，也不改变批量发布节拍。
     */
    fun currentLogs(): List<String> = logBuffer.snapshot()

    /**
     * 服务/控制日志：只进 logcat + 唯一展示环（O(1) 追加，不复制列表、不更新 UiState）。
     * 协议/中继日志通过 V4Link(logSink = logBuffer::append) 直接写入同一个环，按真实发生顺序交错。
     */
    /**
     * 每 2s 记录一次 uptime；若两次之间出现 ≥6s 的 uptime 跳跃，说明 CPU 仍在运行但本进程
     * 有一段时间没有被调度——在 HyperOS 上对应 GreezeManager 的后台冻结。冻结期间中继
     * 无法读取/回应 APP 的 WebSocket，解冻后常见 `Connection reset by peer`，即「偶发无法连接」。
     * 这里只记录证据；真正的规避是让用户在系统里把省电策略设为「无限制」。
     */
    private fun startLivenessMonitor() {
        livenessJob?.cancel()
        livenessJob = scope.launch {
            while (isActive) {
                delay(PROCESS_LIVENESS_TICK_MS)
                val gap = stallDetector.onTick(SystemClock.uptimeMillis()) ?: continue
                log(
                    "! 进程停顿 ${gap}ms（uptime）：系统冻结/休眠可能挂起了中继与 APP 长连接；" +
                        "若 APP 显示无法连接或连接断开，请重新连接 APP，并将省电策略设为「无限制」",
                )
            }
        }
    }

    private fun log(message: String) {
        val line = "${System.currentTimeMillis() % 100000} $message"
        Log.i(TAG, message)
        logBuffer.append(line)
    }

    private fun restoreMappingState() {
        val snapshot = MappingJson.decode(prefs().getString(PREF_MAPPING_JSON, null))
        synchronized(mapperLock) {
            mapper.updateConfig(snapshot.config)
            mapper.setManualOffset(snapshot.manualOffset)
            waveEngine.setConfig(snapshot.wave)
        }
        _uiState.update {
            it.copy(
                mapping = mapper.config,
                manualOffset = mapper.manualOffset,
                wave = snapshot.wave.sanitized(),
            )
        }
        log(
            "mapping restored: safetyMax=${mapper.config.safetyMax} " +
                "manualOffset=${mapper.manualOffset} classBase=${mapper.config.classBase} " +
                "wave=${snapshot.wave.shape.id}/${snapshot.wave.frequencyHz}Hz/${snapshot.wave.depthPercent}%",
        )
    }

    /**
     * 急停锁存持久化（独立安全 prefs，不参与云备份/设备迁移）：
     * 进程被杀/重启后必须恢复锁存，不能因重建而“自动复位”。
     * 写入失败只记录日志（不能因为持久化失败就放行控制）。
     */
    private fun persistEstopLatch(latched: Boolean) {
        runCatching {
            safetyPrefs().edit().putBoolean(PREF_ESTOP_LATCHED, latched).apply()
            // 清理旧版本留在普通配置 prefs 的锁存 key：普通偏好会进入系统备份。
            prefs().edit().remove(PREF_ESTOP_LATCHED).apply()
        }.onFailure { e ->
            log("! estop latch persist failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 服务进程创建时恢复急停锁存；后续引擎启动会再次把控制器置回锁存态。 */
    private fun restoreEstopLatch() {
        val latched = runCatching {
            val safety = safetyPrefs()
            if (safety.contains(PREF_ESTOP_LATCHED)) {
                safety.getBoolean(PREF_ESTOP_LATCHED, false)
            } else {
                // 升级迁移：旧版本把锁存放在普通 prefs；迁移到独立安全 prefs 并删除旧 key。
                val legacyPrefs = prefs()
                val legacy = legacyPrefs.getBoolean(PREF_ESTOP_LATCHED, false)
                if (legacyPrefs.contains(PREF_ESTOP_LATCHED)) {
                    persistEstopLatch(legacy)
                }
                legacy
            }
        }.getOrDefault(false)
        if (!latched) return
        _uiState.update {
            it.copy(
                emergencyStopped = true,
                estopDeviceStopUnverified = true,
                estopResetPhase = EstopResetPhase.NONE,
                estopResetChecks = emptyList(),
                estopResetFailure = null,
            )
        }
        log("E-STOP latch restored from safety prefs：需显式复位流程才能恢复控制（不自动启动）")
    }

    /**
     * 映射/波形持久化：标记内存状态已变更，重置 250ms 尾沿窗口（Stage 6.2）。
     * 实际写盘时由 [MappingPersistDebouncer] 在锁内取最新完整 [MappingSnapshot]；
     * 不缓存 onChanged 时的旧快照，因此不会覆盖并发变化的其他字段。
     */
    private fun scheduleMappingPersist() {
        mappingPersistDebouncer.onChanged()
    }

    /**
     * 强制立即落盘待保存的最新映射/波形配置（滑杆结束、STOP、E-STOP、引擎停止/重启、onDestroy）。
     * 同步、best-effort（不向调用方抛异常）；无 pending 时为 no-op，不重复编码/写盘。
     * **不得在急停安全命令之前调用**，也不得在持有 mapperLock 时调用。
     */
    fun flushMappingPersistence(): Boolean {
        return runCatching {
            mappingPersistDebouncer.flush()
        }.getOrDefault(false)
    }

    /**
     * 实际写入一个完整 [MappingSnapshot]（由去抖器锁内调用；编码 + SharedPreferences.apply 单锁串行）。
     * 失败只记录日志、不抛出；JSON schema / 校验回退仍由 [MappingJson] 保持不变。
     */
    private fun persistMappingSnapshot(snapshot: MappingSnapshot) {
        synchronized(persistLock) {
            runCatching {
                prefs().edit()
                    .putString(PREF_MAPPING_JSON, MappingJson.encode(snapshot))
                    .apply()
            }.onFailure { e ->
                log("! mapping_json persist failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun buildQrPayload(wsUrl: String): String {
        if (wsUrl.isBlank()) return ""
        val encoded = URLEncoder.encode(wsUrl, "UTF-8")
        return "https://dungeon-lab.cn/s/?v=1&action=socket&url=$encoded"
    }

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 独立安全状态 prefs（备份规则中排除；仅急停锁存使用）。 */
    private fun safetyPrefs() = getSharedPreferences(SAFETY_PREFS, Context.MODE_PRIVATE)

    // ───────────────────────── 通知（节流） ─────────────────────────

    /**
     * 界面语言切换后由 MainActivity 调用：立即按新语言重发当前前台通知（force），
     * 不改变任何控制/安全状态。Tile 监听刷新由 [refreshNotification] 内的 requestListening 顺带触发。
     */
    fun refreshQuickControlForLanguage() {
        refreshNotification(force = true)
    }

    private fun startForegroundSafe() {
        val strings = quickStrings()
        val snap = QuickControlModel.derive(_uiState.value, strings)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(snap, strings), type)
        foregroundStarted = true
        lastNotificationText = notificationSignature(snap)
        lastNotificationAtMs = SystemClock.elapsedRealtime()
    }

    /**
     * 刷新前台通知。onLinkState 可能高达 ~10Hz（V4 tick 发布状态），这里按内容签名节流：
     *  - force=true（arm/disarm/estop/启停/快捷操作）：立即发；
     *  - 签名没变：不重复 notify；
     *  - 签名变了但距上次 < [NOTIFICATION_MIN_INTERVAL_MS]：跳过（下一次状态变化/ tick 再发）。
     *
     * Phase 5：通知在锁屏展示「连接 / 运行 / 急停」状态并提供 STOP / E-STOP 快捷操作，
     * 内容与动作语义由 [QuickControlModel] 从唯一 [UiState] 派生（不伪造业务状态）。
     */
    private fun refreshNotification(force: Boolean = false) {
        if (!foregroundStarted) return
        val strings = quickStrings()
        val snap = QuickControlModel.derive(_uiState.value, strings)
        val signature = notificationSignature(snap)
        val now = SystemClock.elapsedRealtime()
        if (!force) {
            if (signature == lastNotificationText) return
            val remaining = NotificationRefreshPolicy.remainingThrottleMs(
                now,
                lastNotificationAtMs,
                NOTIFICATION_MIN_INTERVAL_MS,
            )
            if (remaining > 0L) {
                // 节流窗口内被跳过 → 挂一个补发，否则状态在此稳定后通知会永久停留旧文案
                // （真实案例：握手 → APP 接入 → 设备快照在 ~100ms 内连续变更，只有第一条能发出）。
                scheduleTrailingNotificationRefresh()
                return
            }
        }
        lastNotificationText = signature
        lastNotificationAtMs = now
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(snap, strings))
        }.onFailure { e ->
            log("! notification refresh failed: ${e.message ?: e.javaClass.simpleName}")
        }
        // 高频非诊断回声：仅 logcat，不进入 120 行诊断环，也不触发日志 flow/任何状态发布。
        Log.i(TAG, "notification posted: $signature")
        // 让 Quick Settings Tile 在状态变化后及时刷新（磁贴未被用户添加时无实际效果）
        QuickControlTileService.requestListening(this)
    }

    /** 节流窗口结束后补发一次通知（幂等：同一时刻最多挂一个；服务销毁由 scope 取消兜底）。 */
    private fun scheduleTrailingNotificationRefresh() {
        if (trailingNotificationRefreshPending) return
        trailingNotificationRefreshPending = true
        // 只等剩余窗口，而不是固定再等满 1s（否则窗口末尾的变化最坏要 ~2s 才可见）。
        val delayMs = NotificationRefreshPolicy.remainingThrottleMs(
            SystemClock.elapsedRealtime(),
            lastNotificationAtMs,
            NOTIFICATION_MIN_INTERVAL_MS,
        ).coerceAtLeast(1L)
        scope.launch {
            delay(delayMs)
            trailingNotificationRefreshPending = false
            refreshNotification()
        }
    }

    /** 通知内容签名（节流去重；覆盖全部对外可见字段 + 快捷操作可用性）。 */
    private fun notificationSignature(snap: QuickControlSnapshot): String =
        "${snap.headline}|${snap.connectionLine}|${snap.detailLine}|${snap.tileState}"

    /** 通知/磁贴文案跟随界面语言设置（与 App 内语言一致，见 §3.7）。 */
    private fun quickStrings(): UiStrings = uiStringsFor(LanguagePreferences.read(this))

    /**
     * 前台通知（Phase 5 锁屏快捷控制）：
     *  - [NotificationCompat.VISIBILITY_PUBLIC]：锁屏不解锁即可看到 连接 / 运行 / 急停 状态；
     *  - 内容点击 → 解锁后进入完整 OPERATION（[MainActivity] 的 enterOperation 门禁仍生效）；
     *  - 动作按钮：STOP（[disarm]）/ E-STOP（[emergencyStop]，已锁存时 = 重发停止命令，幂等安全）。
     */
    private fun buildNotification(snap: QuickControlSnapshot, strings: UiStrings): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_OPERATION, true)
        }
        val pending = PendingIntent.getActivity(
            this, REQUEST_OPEN_OPERATION, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopPending = PendingIntent.getService(
            this, REQUEST_QUICK_STOP,
            Intent(this, ControllerService::class.java).setAction(ACTION_QUICK_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val estopPending = PendingIntent.getService(
            this, REQUEST_QUICK_ESTOP,
            Intent(this, ControllerService::class.java).setAction(ACTION_QUICK_ESTOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val bigText = QuickControlModel.notificationBigText(snap)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(snap.headline)
            .setContentText(snap.connectionLine)
            .setSubText(snap.detailLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setSmallIcon(R.drawable.ic_status_pulse)
            .setOngoing(true)
            // 不用 setSilent(true)：FLAG_SILENT 会让 Android 17 锁屏隐藏该通知（实测）；
            // 静默由 channel 层保证（无声音/振动 + onlyAlertOnce），锁屏可见性优先。
            // 注意：HyperOS 4 实机上，新渠道的系统「锁屏通知」默认可能为「完全不显示通知」，
            // 需要用户在系统通知设置中手动允许（OEM 行为，无法由 Builder/渠道参数可靠绕过）。
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(pending)
            .addAction(R.drawable.ic_action_stop, strings.quickActionStop, stopPending)
            .addAction(R.drawable.ic_action_estop, strings.quickActionEstop, estopPending)
            .build()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        // 清理 Phase 5 之前的低重要性 channel（同 ID 重建会还原旧 importance，故改用新 ID）
        runCatching { nm.deleteNotificationChannel("controller_channel") }
        val channel = NotificationChannel(
            CHANNEL_ID,
            "运动控制服务",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "本地 V4 中继 + 运动识别"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
        }
        nm.createNotificationChannel(channel)
    }

    // ───────────────────────── 生命周期收尾 ─────────────────────────

    private suspend fun stopEngineAwait() {
        generationCounter.incrementAndGet()
        desiredEngine = null
        reconcileEngines()
    }
}
