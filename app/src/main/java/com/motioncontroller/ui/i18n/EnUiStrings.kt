package com.motioncontroller.ui.i18n

/**
 * 英文文案（第二语言）：保留 UI V1 的设备丝印风格原文（大写短标签 + 完整说明句）。
 *
 * 注意：ControlModel / PreflightModel 相关条目与既有单测断言的英文标识保持逐字一致。
 */
object EnUiStrings : UiStrings {

    // ───────────────────────── 通用 / 导航 ─────────────────────────
    override val appName = "Flux"
    override val brandSubtitle = "DG-LAB MOTION COMPANION"
    override val navBack = "BACK"
    override val cancel = "CANCEL"
    override val reset = "RESET"
    override val unknown = "UNKNOWN"
    override val on = "ON"
    override val off = "OFF"
    override val yes = "YES"
    override val no = "NO"
    override val trueText = "TRUE"
    override val falseText = "FALSE"

    // ───────────────────────── 系统交互（Toast / 分享） ─────────────────────────
    override val toastCopied = "copied"
    override val toastNothingToCopy = "nothing to copy"
    override val toastReturnToAutoRejected = "Can't return to auto yet: recognition data is stale or unavailable."
    override val copyLabelAddress = "DG-LAB V4 address"
    override val shareSubjectLogs = "Flux logs"
    override val shareSubjectDiagnostics = "Flux diagnostic report"
    override val shareChooserDiagnostics = "Export diagnostics"

    // ───────────────────────── 三状态页面 ─────────────────────────
    override val screenPreflight = "PRE-FLIGHT"

    // ───────────────────────── 启动动效 ─────────────────────────
    override val bootInitializing = "INITIALIZING"
    override val bootLinkEstablished = "LINK ESTABLISHED"
    override val bootSystemReady = "SYSTEM READY"
    override val bootStageProgress = "STAGE {0} / 03"
    override val tapToSkip = "TAP TO SKIP"

    // ───────────────────────── 连接模式 ─────────────────────────
    override val modeSingleName = "SINGLE"
    override val modeMultiName = "MULTI"
    override val modeSingleDesc = "SINGLE MODE"
    override val modeMultiDesc = "MULTI MODE"
    override val modeHintLocal = "LOOPBACK 127.0.0.1"
    override val modeHintLan = "LAN + QR"

    // ───────────────────────── PRE-FLIGHT ─────────────────────────
    override val versionLabel = "VERSION {0}"
    override val connectionModeTitle = "CONNECTION MODE"
    override val modeMultiLan = "MULTI · LAN"
    override val modeSingleLocal = "SINGLE · LOCAL"
    override val restartingRelay = "RESTARTING RELAY…"
    override val markerRestarting = "RESTARTING"
    override val markerActive = "ACTIVE"
    override val markerSelect = "SELECT"
    override val linkPanelTitle = "DG-LAB LINK"
    override val tagLan = "LAN"
    override val tagLocal = "LOCAL"
    override val copyAddress = "COPY ADDRESS"
    override val relayNotReady = "relay not ready"
    override val showQr = "SHOW QR"
    override val hideQr = "HIDE QR"
    override val qrContentDescription = "DG-LAB V4 pairing QR code"
    override val scanWithApp = "SCAN WITH DG-LAB APP"
    override val qrUnavailableAddress = "QR unavailable — relay address not ready"
    override val qrUnavailableEncode = "QR unavailable — payload could not be encoded"
    override val addressNotRunning = "-- RELAY NOT RUNNING --"
    override val preflightCheckTitle = "PRE-FLIGHT CHECK"
    override val statusReady = "READY"
    override val statusWaiting = "WAITING"
    override val statusFail = "FAIL"
    override val checksIncomplete = "PRE-FLIGHT CHECKS INCOMPLETE"
    override val blockedWaitingFor = "WAITING FOR {0}: {1}"
    override val criticalCheckFailed = "critical pre-flight check failed"
    override val enterOperation = "ENTER OPERATION"
    override val preflightFailed = "PRE-FLIGHT FAILED"
    override val retry = "RETRY"
    override val restartingEngine = "restarting engine…"

    // ───────────────────────── 自检项（PreflightModel） ─────────────────────────
    override val checkLocalService = "LOCAL SERVICE"
    override val checkV4Relay = "V4 RELAY"
    override val checkMotionModel = "MOTION MODEL"
    override val checkScaler = "SCALER"
    override val checkGnssSpeed = "GNSS SPEED"
    override val checkDgLabApp = "DG-LAB APP"
    override val checkDevice = "DEVICE"

    // 自检详情
    override val detailBindingService = "binding service…"
    override val detailEngineFailedFallback = "engine failed"
    override val detailStartingEngine = "starting engine…"
    override val detailForegroundEngine = "running"
    override val detailEngineNotRunning = "engine not running"
    override val detailWaitingEngine = "waiting for engine…"
    override val detailRelayListening = "listening · tid {0}"
    override val detailRelayNotListening = "relay not listening"
    override val detailModelLoaded = "model loaded"
    override val detailLoadingModel = "loading model…"
    override val detailScalerCalibrated = "parameters valid"
    override val detailScalerInvalid = "scaler.json invalid — predictions unavailable"
    override val detailLoadingScaler = "loading scaler…"
    override val detailFixStale = "stale fix · {0}"
    override val detailNoFix = "no GNSS fix"
    override val detailClientAttached = "connected · {0} client(s)"
    override val detailAppConnectHint = "connect to the address in DG-LAB APP"
    override val coyoteDevice = "coyote device"
    override val detailDeviceConnectHint = "connect the device in DG-LAB APP"

    // ───────────────────────── 自检状态（CheckStatus） ─────────────────────────
    override val statusPass = "PASS"
    override val statusDisconnected = "DISCONNECTED"

    // ───────────────────────── 控制状态机（ControlPhase） ─────────────────────────
    override val phaseStandby = "STANDBY"
    override val phaseStarting = "STARTING"
    override val phaseStopping = "STOPPING"
    override val phaseFault = "FAULT"

    // ───────────────────────── 映射来源（MappingSource） ─────────────────────────
    override val mappingSourceAuto = "AUTO"
    override val manualOverride = "MANUAL OVERRIDE"

    // ───────────────────────── 启动阻塞原因（ControlModel） ─────────────────────────
    override val blockerEstopLatched = "E-STOP LATCHED — RESET REQUIRED"
    override val blockerServiceStarting = "LOCAL SERVICE STARTING"
    override val blockerServiceOffline = "LOCAL SERVICE OFFLINE"
    override val blockerRelayOffline = "V4 RELAY OFFLINE"
    override val blockerAppNotConnected = "DG-LAB APP NOT CONNECTED"
    override val blockerDeviceNotConnected = "DEVICE NOT CONNECTED"

    // ───────────────────────── 归还自动的阻塞原因 ─────────────────────────
    override val autoBlockerModelOffline = "MODEL OFFLINE — STAY IN MANUAL"
    override val autoBlockerNoResult = "NO MODEL RESULT — STAY IN MANUAL"
    override val autoBlockerPaused = "RECOGNITION PAUSED — STAY IN MANUAL"
    override val autoBlockerNotSettled = "MODEL NOT SETTLED — STAY IN MANUAL"
    override val autoBlockerStale = "MODEL DATA STALE — STAY IN MANUAL"

    // ───────────────────────── 速度（SpeedStatus） ─────────────────────────
    override val speedLive = "LIVE"
    override val speedStale = "STALE"
    override val speedUnavailable = "UNAVAILABLE"
    override val speedDetailLive = "GNSS LIVE"
    override val speedDetailStale = "STALE FIX"
    override val speedDetailUnavailable = "GNSS UNAVAILABLE"

    // ───────────────────────── 运动类别（MotionClass） ─────────────────────────
    override val motionStationary = "STATIONARY"
    override val motionWalking = "WALKING"
    override val motionCycling = "CYCLING"
    override val motionPending = "PENDING"
    override val waitingForRecognition = "WAITING FOR RECOGNITION"

    // ───────────────────────── OPERATION ─────────────────────────
    override val warnRecognitionPausedTitle = "recognition paused, output at 0"
    override val warnRecognitionPausedBody =
        "No new recognition result for over 3 seconds (screen off or sensor paused). " +
            "Output is at 0 and picks up again when a new result arrives."
    override val engineFaultTitle = "engine fault"
    override val tagAuto = "AUTO"
    override val tagManual = "MANUAL"
    override val groundSpeed = "ground speed"
    override val fixActive = "FIX ACTIVE"
    override val noFix = "NO FIX"
    override val speedStaleNote = "Showing last known speed."
    override val speedUnavailableNote =
        "No valid GNSS fix."
    override val motionMode = "human state"
    override val controlAuthority = "control authority"
    override val authorityAutoDesc = "Output follows the recognized human-motion state."
    override val authorityManualDesc = "Output follows your manual choice; the model keeps running in the background."
    override val takeManualControl = "take manual control"
    override val takeManualDisabledEstop = "unavailable during E-STOP"
    override val takeManualArmedNote = "applies immediately; output still changes smoothly"
    override val returnToAuto = "return to auto"
    override val returnToAutoSubtitle = "model takes back control"
    override val controlSuspendedEstop = "Control is paused during E-STOP."
    override val outputProfile = "output profile"
    override val outBase = "base"
    override val outOffset = "offset"
    override val outTarget = "target"
    override val outApplied = "applied"
    override val sentEstApp = "SENT A {0} · EST A {1} · APP {2}"
    override val outComputed = "computed"
    override val computedValue = "{0}  = base {1} {2}"
    override val outClamped = "clamped"
    override val clampedValue = "{0}  (safety max {1})"
    override val outMapping = "mapping"
    override val sentTarget = "sent target"
    override val appReported = "app reported"
    override val manualOffsetLimit = "manual offset ±{0}"
    override val outputLayersNote =
        "Computed, sent target and app-reported values come from different stages and may differ."
    override val systemReadiness = "system readiness"
    override val controlLink = "control link"
    override val motionEngine = "motion engine"
    override val safetyLimit = "safety max"
    override val readinessScaler = "SCALER"
    override val readinessGnss = "GNSS"
    override val suspended = "SUSPENDED"
    override val notReady = "NOT READY"
    override val readinessRelay = "RELAY"
    override val readinessApp = "APP"
    override val readinessDevice = "DEVICE"
    override val readinessModel = "MODEL"
    override val controlEngine = "control engine"
    override val startControl = "start control"
    override val stopControl = "stop control"
    override val startSubtitle = "output follows {0}"
    override val stopSubtitle = "normal stop · output returns to 0"
    override val emergencyStop = "EMERGENCY STOP"
    override val estopSubtitleOnline = "IMMEDIATE ZERO + CLEAR"
    override val estopSubtitleOffline = "LINK OFFLINE · LATCH ONLY"
    override val estopLatched = "E-STOP LATCHED"
    override val resetRequired = "RESET REQUIRED"
    override val estopValueIssued = "issued"
    override val resetEstop = "reset e-stop"
    override val resetEstopSubtitle = "clears the latch; start control again manually"

    // ───────────────────────── E-STOP 全屏紧急模式 ─────────────────────────
    override val emergencyTitle = "EMERGENCY STOP"
    override val emergencyActivated = "EMERGENCY STOP ACTIVATED"
    override val emergencyBorderTop = "/// EMERGENCY STOP /// EMERGENCY STOP ///"
    override val emergencyBorderBottom = "/// E-STOP LATCHED /// RESET REQUIRED ///"
    override val emergencySessionSuspended = "CONTROL PAUSED"
    override val emergencySessionSuspendedBody =
        "E-STOP is latched. Control stays off until you reset."
    override val emergencyControlLocked = "ADJUSTMENTS LOCKED"
    override val emergencyControlLockedBody =
        "You can't take over control, change intensity or edit the waveform during E-STOP."
    override val emergencyCommandChain = "STOP COMMAND CHAIN"
    override val emergencyNodeCommand = "COMMAND"
    override val emergencyNodeFrames = "FRAMES"
    override val emergencyNodeAppAck = "APP ACK"
    override val emergencyNodeDevice = "DEVICE"
    override val emergencyStatusIssued = "ISSUED"
    override val emergencyStatusQueued = "QUEUED"
    override val emergencyStatusPending = "PENDING"
    override val emergencyStatusAcked = "ACKED"
    override val emergencyStatusFailed = "FAILED"
    override val emergencyStatusNotSent = "NOT SENT"
    override val emergencyStatusUnverified = "UNVERIFIED"
    override val emergencyDeviceUnverified = "DEVICE STOP UNCONFIRMED"
    override val emergencyDeviceUnverifiedBody =
        "The app can't read a BLE acknowledgement from the device. An APP ACK only means " +
            "the command was received — check that the device has stopped."
    override val emergencyLinkStatus = "LINK STATUS"
    override val emergencyLinkRelay = "RELAY"
    override val emergencyLinkApp = "DG-LAB APP"
    override val emergencyLinkDevice = "DEVICE"
    override val emergencyLinkIntensity = "INTENSITY A · TARGET / EST / APP"
    override val emergencyResetSection = "RESET"
    override val emergencyResetHint =
        "Reset only clears the latch. Output stays off until you start again."
    override val emergencyResetBlocked = "RESET UNAVAILABLE"
    override val emergencyResetDialogTitle = "RESET EMERGENCY LATCH?"
    override val emergencyResetDialogBody =
        "Reset sends the stop command again, waits for the APP acknowledgement and runs a " +
            "self-check. Output is not started. The app can't read the device's BLE state, " +
            "so check the device as well."
    override val emergencyResetRequested = "RESET REQUESTED"
    override val emergencyResetting = "RESETTING · RE-ISSUING STOP COMMAND"
    override val emergencySelfChecking = "STARTUP SELF-CHECK"
    override val emergencyResetFailed = "RESET FAILED"
    override val emergencyResetRetry = "retry reset"
    override val emergencyResetProgressNote = "The latch is released only after every check passes."
    override val emergencyCannotLeave = "This screen stays up until the reset is complete."
    override val emergencyOverrideContentDescription = "Manual E-STOP override"
    override val emergencyOverrideTitle = "CLEAR E-STOP MANUALLY?"
    override val emergencyOverrideBody =
        "Use only if you have confirmed the device has stopped. This skips the APP acknowledgement " +
            "and self-check and clears the local E-STOP latch. Control will not start automatically."
    override val emergencyOverrideConfirm = "CLEAR LATCH"
    override val emergencyReissueStop = "re-issue stop command"
    override val emergencyRetryRelay = "retry relay"
    override val emergencyNoDeviceAck = "no BLE acknowledgement"
    override val emergencyExitClearedTag = "E-STOP RELEASED"
    override val emergencyExitClearedTitle = "E-STOP LATCH CLEARED"
    override val emergencyExitClearedBody =
        "Control stays stopped and will not start by itself."
    override val emergencyExitReinitTag = "SYSTEM REINITIALIZING"
    override val emergencyExitReinitTitle = "SYSTEM REINITIALIZING"
    override val emergencyRestoredTag = "CONTROL SESSION RESTORED"
    override val emergencyRestoredTitle = "CONTROL SESSION RESTORED"
    override val emergencyRestoredBody = "Control is still stopped. Press START when you're ready."
    override val recoveryCheckControlSession = "CONTROL SESSION"
    override val recoveryControlDisarmedDetail = "Control is stopped"
    override val recoveryControlActiveDetail = "Control is still active"
    override val recoveryPassCount = "{0} / {1} PASSED"
    override val recoverySessionNote = "Checking the current connection; the service and pairing stay as they are."
    override val recoveryCheckingTag = "CHECKING"
    override val recoveryItemChecking = "CHECKING"
    override val resetCheckService = "LOCAL SERVICE"
    override val resetCheckRelay = "V4 RELAY"
    override val resetCheckAppLink = "APP LINK"
    override val resetCheckDeviceLink = "DEVICE LINK"
    override val resetCheckStopCommand = "STOP COMMAND"
    override val resetCheckAppAck = "APP ACK"
    override val resetCheckModel = "MOTION MODEL"
    override val resetCheckScaler = "SCALER"
    override val resetCheckDeviceConfirm = "DEVICE STOP"
    override val resetFailServiceOffline =
        "Local service is offline; reset is unavailable."
    override val resetFailRelayOffline = "V4 relay is offline."
    override val resetFailAppNotConnected =
        "DG-LAB APP is not connected, so the stop command can't be sent or acknowledged. " +
            "The device may still be active — reconnect the APP first."
    override val resetFailDeviceNotConnected =
        "The Coyote device is not connected, so the stop command can't be confirmed. " +
            "Reconnect the device first."
    override val resetFailStopNotSent = "The stop command was not delivered to the link."
    override val resetFailStopNotAcked =
        "The DG-LAB APP didn't acknowledge the stop command. Reset stopped; E-STOP stays latched."
    override val resetFailModelNotReady =
        "Motion model isn't ready, so the self-check couldn't finish."
    override val resetFailScalerInvalid =
        "Scaler parameters are invalid, so the self-check couldn't finish."
    override val resetFailLinkReplaced =
        "The connection changed during reset. Reset stopped; E-STOP stays latched."
    override val resetFailUnknown =
        "Something went wrong during reset; E-STOP stays latched."
    override val checkEstopRecovery = "E-STOP RECOVERY"
    override val detailEstopRecoveryUnverified =
        "E-STOP is cleared, but the app can't confirm the device has stopped. " +
            "Check the device before starting again."

    // ───────────────────────── 本地波形（WavePanel） ─────────────────────────
    override val wavePanelTitle = "INTENSITY ENVELOPE"
    override val wavePanelShortNote = "LOCAL ENVELOPE · SYNTHESIZED ON DEVICE"
    override val wavePanelDesc =
        "Lowers output intensity in a set rhythm on top of the DG-LAB APP waveform. " +
            "A continuous waveform in the APP works best."
    override val waveStatusModulating = "MODULATING"
    override val waveStatusEnabled = "ENABLED"
    override val waveStatusOff = "OFF"
    override val waveShapeFlat = "FLAT"
    override val waveShapeSine = "SINE"
    override val waveShapeTriangle = "TRIANGLE"
    override val waveShapeSquare = "SQUARE"
    override val waveShapeSawtooth = "SAWTOOTH"
    override val waveShapeBurst = "BURST"
    override val waveDurationContinuous = "CONTINUOUS"
    override val waveDuration30 = "30 S"
    override val waveDuration60 = "60 S"
    override val waveDuration300 = "5 MIN"
    override val waveDurationCustom = "CUSTOM {0}"
    override val waveShapeTitle = "waveform"
    override val frequency = "frequency"
    override val depth = "depth"
    override val duration = "duration"
    override val envelope = "envelope"
    override val waveBaseOutput = "base output"
    override val waveModOutput = "mod output"
    override val waveRemaining = "remaining"
    override val waveArmedNote = "Takes effect once control starts; nothing is sent while stopped."

    // ───────────────────────── ENGINEERING 通用 ─────────────────────────
    override val engineeringTitle = "ENGINEERING"
    override val diagnosticConsole = "DIAGNOSTIC CONSOLE"
    override val tabConnection = "CONNECTION"
    override val tabMotion = "MOTION"
    override val tabOutput = "OUTPUT"
    override val tabDiagnostics = "DIAGNOSTICS"

    // ───────────────────────── ENGINEERING · CONNECTION ─────────────────────────
    override val linkStatus = "LINK STATUS"
    override val statusOnline = "ONLINE"
    override val statusOffline = "OFFLINE"
    override val statusListening = "LISTENING"
    override val statusConnected = "CONNECTED"
    override val statusLatched = "LATCHED"
    override val statusClear = "CLEAR"
    override val engineRestartInProgress = "engine restart in progress"
    override val clientsCount = "{0} client(s)"
    override val activeSlotValue = "active slot {0}"
    override val serverEndpoint = "SERVER ENDPOINT"
    override val bindHost = "bind host"
    override val bindPort = "bind port"
    override val relayState = "relay state"
    override val portFieldLabel = "port (1-65535)"
    override val restartWillUsePort = "RESTART WILL USE PORT {0}"
    override val waitingRelayRestart = "WAITING — RELAY RESTART IN PROGRESS"
    override val sameDevice = "same device"
    override val multiDevice = "multi device"
    override val restartRelayTitle = "restart relay"
    override val restartRelayBody =
        "Restarts the relay on this port. The control session is cleared; the target ID stays the same. " +
            "0.0.0.0 lets other devices on your LAN connect."
    override val appConnectionAddress = "APP CONNECTION ADDRESS"
    override val targetId = "target id"
    override val clientUrl = "client url"
    override val copy = "copy"
    override val addressLabel = "address"
    override val pairingCode = "pairing code"
    override val noPayload = "no payload"
    override val qrPayloadEmpty = "QR PAYLOAD EMPTY — START THE RELAY FIRST"
    override val qrGenerationFailed = "QR GENERATION FAILED"
    override val addressSemanticsTitle = "address semantics"
    override val addressSemanticsBody =
        "This is the address the DG-LAB APP connects to. 0.0.0.0 is only a bind address and is never " +
            "shown as the client address. Blank means the relay is not running."
    override val appClients = "APP CLIENTS"
    override val clients = "clients"
    override val activeSlot = "active slot"
    override val noAppClient = "NO APP CLIENT YET — WAITING FOR DG-LAB APP"
    override val moreClients = "+{0} MORE"
    override val routingTitle = "routing"
    override val routingBody =
        "Only the client that owns the active slot gets control commands. Each APP connection " +
            "starts a fresh session and resets devices, estimates and pending requests."
    override val devicesTitle = "DEVICES"
    override val noDeviceSnapshot = "NO DEVICE SNAPSHOT YET — WAITING FOR THE APP"
    override val deviceDetail = "type={0} · slot={1}"
    override val linkDiagnostics = "LINK DIAGNOSTICS"
    override val lastOpReason = "last op reason"
    override val outboundQueue = "outbound queue"
    override val droppedOps = "dropped ops"
    override val lastError = "last error"
    override val engineErrorLabel = "engine error"
    override val linkErrorTitle = "link error"
    override val backpressureTitle = "backpressure"
    override val backpressureBody =
        "When the outbound queue is full, normal control frames are dropped; E-STOP, reset and " +
            "clear commands go first."

    // ───────────────────────── ENGINEERING · MOTION ─────────────────────────
    override val modelPanelTitle = "MODEL"
    override val modelFile = "model file"
    override val modelSession = "model session"
    override val statusLoaded = "LOADED"
    override val statusNotLoaded = "NOT LOADED"
    override val modelSessionDetail = "local ONNX Runtime (XNNPACK first, CPU fallback)"
    override val scalerLabel = "scaler"
    override val statusValid = "VALID"
    override val statusInvalid = "INVALID"
    override val pipelineLabel = "pipeline"
    override val statusRunning = "RUNNING"
    override val statusStopped = "STOPPED"
    override val scalerInvalidTitle = "scaler invalid"
    override val scalerInvalidBody = "assets/scaler.json does not contain valid training parameters; model output is unavailable."
    override val pipelineErrorTitle = "pipeline error"
    override val stableClassPanel = "STABLE CLASS"
    override val tagStable = "stable"
    override val tagAwaiting = "awaiting"
    override val modelIndex = "model index"
    override val awaitingValue = "-1 (awaiting)"
    override val effectiveClassLabel = "effective class"
    override val mappingSourceLabel = "mapping source"
    override val manualOverrideActiveTitle = "manual override active"
    override val manualOverrideActiveBody =
        "Output follows manual class {0}; the stable class above is for reference only."
    override val currentPrediction = "RAW ONNX OUTPUT"
    override val predictedClass = "raw model class"
    override val confidence = "confidence"
    override val gyroMean = "gyro mean"
    override val accStd = "acc std"
    override val windowEnd = "window end"
    override val windowEndValue = "{0} ms (elapsed)"
    override val windowNoticeTitle = "window"
    override val windowNoticeBody =
        "One inference every 150 frames (stride 50, about 1 s). Confidence is the softmax " +
            "probability of the predicted class."
    override val classProbabilities = "CLASS PROBABILITIES (EMA)"
    override val emaNoticeTitle = "ema"
    override val emaNoticeBody = "Bars show the probability EMA used by the mapper (probEma={0}); raw logits are not shown."
    override val classIndexMap = "CLASS INDEX MAP"
    override val classBaseValue = "{0} · base {1}"
    override val imuGnssPanel = "IMU / GNSS"
    override val gyroLabel = "gyro"
    override val statusAvailable = "AVAILABLE"
    override val statusMissing = "MISSING"
    override val gyroMissingDetail = "gyro data missing; features degraded and rest override is off"
    override val rotationVector = "rotation vector"
    override val rotationMissingDetail = "roll/pitch/yaw features are set to 0"
    override val gnssFix = "gnss fix"
    override val gnssFixDetail = "everFix={0} · age={1}"
    override val gnssSpeedLabel = "gnss speed"
    override val staleSuffix = " (STALE)"
    override val gpsFixAge = "gps fix age"
    override val gpsEverFix = "gps ever fix"
    override val gnssWarningTitle = "gnss warning"
    override val gnssWarningBody =
        "Stale or missing GNSS is treated as zero speed. Without a fix, stationary and " +
            "in-vehicle states may be less accurate."
    override val inferencePipeline = "INFERENCE PIPELINE"
    override val bufferedFrames = "buffered frames"
    override val lastInference = "last inference"
    override val predictionAge = "prediction age"
    override val recognitionLabel = "recognition"
    override val statusPaused = "PAUSED"
    override val statusActive = "ACTIVE"
    override val statusEnabled = "ENABLED"
    override val statusDisabled = "DISABLED"
    override val recognitionPausedDetail = "no new prediction for 3+ seconds; mapping reset, output at 0"
    override val restOverrideLabel = "rest override"
    override val statusInactive = "INACTIVE"
    override val restRuleTitle = "rest rule"
    override val restRuleBody =
        "With gyroMean < {0} rad/s and accStd < {1} m/s² for {2} consecutive windows, " +
            "WALKING or CYCLING is treated as STATIONARY. CAR/TRAIN already count as STATIONARY."
    override val recognitionPausedTitle = "recognition paused"
    override val recognitionPausedBody =
        "No new prediction for over 3 seconds (screen off or sensor paused). Output is at 0; " +
            "new predictions resume mapping, but control does not start again by itself."

    // ───────────────────────── ENGINEERING · OUTPUT ─────────────────────────
    override val waveNotImplementedTitle = "DEVICE WAVEFORM IS SET IN THE DG-LAB APP"
    override val waveNotImplementedBody =
        "This app only sends intensity commands — no waveform, pulse width, frequency or " +
            "duration. The intensity envelope on the control screen lowers output level and " +
            "does not change the device waveform."
    override val supportedOps = "SUPPORTED DEVICE OPERATIONS"
    override val opAddIntensity = "AddIntensity — relative delta"
    override val opSetIntensity = "SetIntensity — absolute, only v=0 accepted"
    override val opClear = "device.op.clear — clear all tasks"
    override val notSentTitle = "not sent"
    override val notSentBody =
        "The V4 protocol has no waveform or frequency fields, so those controls aren't here. " +
            "Use the intensity envelope on the control screen instead."
    override val channelIntensity = "CHANNEL INTENSITY"
    override val valueLabel = "value"
    override val channelA = "CH A"
    override val channelB = "CH B"
    override val estimated = "estimated"
    override val threeValuesTitle = "three readings"
    override val threeValuesBody =
        "SENT TARGET: the last intensity set by the controller. ESTIMATED: a controller-side " +
            "estimate from accumulated deltas and APP reports. APP REPORTED: the value the APP " +
            "sends back (blank until it reports). These are software-side readings, not a " +
            "confirmation from the device."
    override val mappingTarget = "mapping target"
    override val appliedSlew = "applied (slew)"
    override val classBasePanel = "CLASS BASE INTENSITY (0-100)"
    override val classBaseTitle = "class base"
    override val classBaseBody =
        "Target = class base + manual offset, clamped between 0 and the safety max. " +
            "Applied and saved when you release the slider."
    override val manualOffsetPanel = "MANUAL OFFSET"
    override val offsetLimitLabel = "offset (±{0})"
    override val manualOffsetTitle = "manual offset"
    override val manualOffsetBody =
        "Added to the class base and clamped by the safety max. Changes apply immediately."
    override val safetyMaxPanel = "SAFETY MAX"
    override val safetyLimitLabel = "safety limit"
    override val safetyLimitBody =
        "The overall ceiling for every output target (0-200; 80 or below is usually more " +
            "comfortable). Saved with the mapping settings."
    override val mappingParams = "MAPPING PARAMETERS (READ-ONLY)"
    override val manualLimit = "manual limit"
    override val switchWindows = "switch windows"
    override val probEmaLabel = "prob ema"
    override val slewUp = "slew up"
    override val slewDown = "slew down"
    override val restGyroThr = "rest gyro thr"
    override val restAccThr = "rest acc thr"
    override val restWindows = "rest windows"
    override val restClasses = "rest classes"
    override val readOnlyTitle = "read-only"
    override val readOnlyBody =
        "These coefficients aren't editable here; this page only changes class base, " +
            "manual offset and safety max."
    override val localWavePanel = "LOCAL WAVE (INTENSITY ENVELOPE)"
    override val enabledLabel = "enabled"
    override val shapeLabel = "shape"
    override val sessionLabel = "session"
    override val statusIdle = "IDLE"
    override val gainBaseLabel = "gain / base"
    override val protocolLimitTitle = "protocol limit"
    override val protocolLimitBody =
        "V4 only has intensity operations (t=3 / t=7 v=0 / clear); the pulse waveform is set " +
            "in the DG-LAB APP. The intensity envelope here is local modulation — edit it on " +
            "the control screen."

    // ───────────────────────── ENGINEERING · DIAGNOSTICS ─────────────────────────
    override val reportExport = "REPORT / EXPORT"
    override val appVersionLabel = "app version"
    override val logBuffer = "log buffer"
    override val linesCount = "{0} lines"
    override val reportSize = "report size"
    override val reportReady = "REPORT READY: {0} lines"
    override val copyLogs = "copy logs"
    override val clipboard = "clipboard"
    override val export = "export"
    override val diagnostics = "diagnostics"
    override val reportNoticeTitle = "report"
    override val reportNoticeBody =
        "The report includes the current state snapshot and recent logs. EXPORT opens the " +
            "system share sheet with the same content."
    override val controlState = "CONTROL STATE"
    override val armedLabel = "armed"
    override val phaseLabel = "phase"
    override val transition = "transition"
    override val estopUi = "e-stop (ui)"
    override val estopController = "e-stop (controller)"
    override val targetApplied = "target / applied"
    override val startBlockers = "start blockers"
    override val estopPropagation = "E-STOP PROPAGATION"
    override val uiLatch = "ui latch"
    override val controllerLatch = "controller latch"
    override val framesQueuedLabel = "frames queued"
    override val appAckedLabel = "app acked"
    override val appAckedDetail = "APP processed the command"
    override val ackReason = "ack reason"
    override val issuedAt = "issued at"
    override val deviceUnverifiedTitle = "device confirmation: unverified"
    override val deviceUnverifiedBody =
        "An APP ACK only says it received the command. Whether the Coyote device acted on it " +
            "cannot be read by the app."
    override val performance = "PERFORMANCE"
    override val inference = "inference"
    override val buffer = "buffer"
    override val unitFrames = "frames"
    override val dropped = "dropped"
    override val unitOps = "ops"
    override val connectionDiagnosticsTitle = "CONNECTION DIAGNOSTICS"
    override val handshakeCount = "handshake count"
    override val lastHandshake = "last handshake"
    override val lastRejectReasonLabel = "last reject reason"
    override val lastCloseCodeLabel = "last close code"
    override val lastCloseReasonLabel = "last close reason"
    override val errorsTitle = "ERRORS ({0})"
    override val noErrorLines = "NO ERROR LINES IN BUFFER"
    override val filterTitle = "filter"
    override val filterBody = "Lines containing '!', 'fail' (case-insensitive) or '错误'."
    override val recentEventsTitle = "RECENT EVENTS ({0}/{1})"
    override val noEvents = "NO EVENTS RECORDED YET"
    override val orderTitle = "order"
    override val orderBody = "Newest first; up to 40 lines from the service and relay log buffer."

    // ───────────────────────── 锁屏快捷控制（前台通知 + Quick Settings Tile） ─────────────────────────
    override val quickStatusRunning = "RUNNING · OUTPUT CMD {0}"
    override val quickStatusPaused = "PAUSED · OUTPUT CMD 0"
    override val quickStatusEstopResetting = "E-STOP RESETTING"
    override val quickStatusEstopResetFailed = "E-STOP RESET FAILED"
    override val quickConnAppOn = "APP CONNECTED"
    override val quickConnAppOff = "WAITING FOR APP"
    override val quickConnDeviceOn = "DEVICE READY"
    override val quickConnDeviceOff = "DEVICE NOT READY"
    override val quickActionStop = "STOP"
    override val quickActionEstop = "E-STOP"
    override val quickTileStopped = "SERVICE NOT RUNNING"

    // ───────────────────────── First-use safety manual / volume-key E-STOP experiment ─────────────────────────
    override val safetyManualTitle = "FIRST-USE SAFETY MANUAL"
    override val safetyManualRequired = "REQUIRED"
    override val safetyManualAccepted = "ACKNOWLEDGED"
    override val safetyManualOpen = "VIEW MANUAL"
    override val safetyManualDialogTitle = "READ BEFORE FIRST USE"
    override val safetyManualBody =
        "1. Volume-key E-STOP is experimental. Once control is active, quickly press Volume Up twice to latch E-STOP; Volume Down cancels. It relies on Android forwarding both the key release and the next press, and some phones don't. Try it on this phone before relying on it.\n\n" +
        "2. While control is active, the app holds the volume keys, so normal volume adjustment may not respond. The system may show a media card — that's expected and nothing is played. The keys are released when control stops.\n\n" +
        "3. If the DG-LAB APP, relay, device or motion data drops out, the app tries to zero output and latch E-STOP. Reconnecting won't resume output. If the process is killed, the system crashes, or the device doesn't execute the command, the app can't guarantee physical output has stopped; BLE confirmation isn't available either (DEVICE UNVERIFIED).\n\n" +
        "4. After E-STOP, reset and start control again by hand. Reset doesn't restart output. Animations, vibration, APP ACKs and on-screen intensity don't prove the device has stopped.\n\n" +
        "5. Some Android builds only send the key-release event when volume-key feedback sounds are on. Test with them on and off. If the logs show no release event, double-press E-STOP won't work on this phone — long-press isn't a substitute.\n\n" +
        "6. On first use or after a system update, test on a setup with nothing connected to a person: volume keys, APP/relay disconnect and service exit. Don't treat this as your only way to stop output."
    override val safetyManualReadCheck = "I've read and understood the notes above"
    override val safetyManualAccept = "ACKNOWLEDGE AND CONTINUE"
    override val volumeKeyStopTitle = "VOLUME-KEY E-STOP"
    override val volumeKeyStopOff = "UNAVAILABLE"
    override val volumeKeyStopSessionActive = "ACTIVE"
    override val volumeKeyStopFirstPress = "FIRST PRESS RECEIVED · RELEASE, THEN PRESS AGAIN"
    override val volumeKeyStopInstruction = "Double-tap Volume Up to latch E-STOP; Volume Down cancels."
    override val volumeKeyStopCaveat = "SystemUI may show a media card; some phones don't forward volume keys."
    override val volumeKeyMediaTitle = "Flux"
    override val volumeKeyMediaArtist = "Volume-key E-STOP · silent"

    // ───────────────────────── HyperOS background keep-alive / connection stability ─────────────────────────
    override val batteryKeepAliveTitle = "BACKGROUND FREEZING"
    override val batteryKeepAliveRestrictedBody =
        "HyperOS may freeze the app when the screen is off or it's in the background, dropping the APP connection. Set battery use to No restrictions."
    override val batteryKeepAliveUnknownBody =
        "Couldn't read the battery policy. If the APP keeps disconnecting in the background, set it to No restrictions."
    override val batteryKeepAliveOk = "Battery policy: No restrictions"
    override val batteryKeepAliveAction = "SET TO NO RESTRICTIONS"

    // ───────────────────────── 锁屏快捷控制可达性 / 就绪状态（Phase 5.1 Iteration 3） ─────────────────────────
    override val lockScreenPanelTitle = "LOCK SCREEN QUICK CONTROL"
    override val lockScreenPanelNote =
        "Lock-screen notifications and shortcuts are controlled by the system. On Redmi K90 / HyperOS 4.0, " +
            "lock-screen notifications can only be viewed, not tapped. Volume-key E-STOP also depends on your " +
            "phone forwarding the keys — try it first; until then, unlock and use the on-screen E-STOP."
    override val lockScreenPermissionLabel = "NOTIFICATION PERMISSION"
    override val lockScreenChannelLabel = "NOTIFICATION CHANNEL"
    override val lockScreenTileLabel = "QUICK SETTINGS TILE"
    override val lockScreenStatusReady = "SETTINGS OK"
    override val lockScreenStatusNeedsAttention = "NEEDS ATTENTION"
    override val lockScreenStatusPermissionMissing = "Not granted (lock screen notifications hidden)"
    override val lockScreenStatusNotificationsOff = "Turned off (enable in system settings)"
    override val lockScreenStatusChannelMissing = "Not created yet (created when the service starts)"
    override val lockScreenStatusChannelBlocked = "Blocked (enable in system settings)"
    override val lockScreenStatusChannelLow =
        "Importance too low (Android 17 may hide lock screen notifications)"
    override val lockScreenStatusChannelLockScreenHidden = "Hidden on lock screen (allow lock screen display)"
    override val lockScreenStatusTileHint = "You can add it to Quick Settings; whether it works on the lock screen is up to the system."
    override val lockScreenStatusTileUnsupported =
        "Add it manually in Quick Settings; whether it works on the lock screen is up to the system."
    override val lockScreenActionRequestPermission = "ALLOW NOTIFICATIONS"
    override val lockScreenActionOpenNotificationSettings = "OPEN NOTIFICATION SETTINGS"
    override val lockScreenActionOpenChannelSettings = "OPEN CHANNEL SETTINGS"
    override val lockScreenActionAddTile = "ADD QUICK SETTINGS TILE"
    override val lockScreenTileAdded = "Quick Settings tile added"
    override val lockScreenTileAlreadyAdded = "Quick Settings tile already exists"
    override val lockScreenTileNotAdded = "Quick Settings tile not added"
    override val lockScreenTileAddError =
        "Could not add the tile automatically; add it manually in the Quick Settings editor"
    override val lockScreenTileAddUnsupported = "Add the tile manually in the Quick Settings editor"

    // ───────────────────────── 界面语言 ─────────────────────────
    override val languagePanelTitle = "INTERFACE LANGUAGE"
    override val languageOptionSystem = "SYSTEM"
    override val languageOptionChinese = "中文"
    override val languageOptionEnglish = "ENGLISH"
    override val languageNote =
        "Changes apply immediately and are saved; SYSTEM shows 中文 when the device language " +
            "is Chinese, ENGLISH otherwise."
}
