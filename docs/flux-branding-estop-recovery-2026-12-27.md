# Flux 品牌、急停恢复动画与手动覆盖（2026-12-27）

## 1. 品牌命名

| 位置 | 值 |
|---|---|
| 桌面应用名称（`@string/app_name`，launcher / Settings） | **Flux** |
| 应用内标题（PRE-FLIGHT、OPERATION、BootSequence、通知/Tile、媒体卡片标题） | **Flux** |
| 产品全称（README、诊断报告头、文档） | **Flux — DG-LAB Motion Companion** |
| OPERATION 标题下副标题 | `DG-LAB MOTION COMPANION` |
| GitHub 仓库 / 包名 / applicationId / namespace / 模块 | 保留 `DG-LAB-MotionController`、`com.motioncontroller`、`app`（未重命名代码/仓库/数据路径，保留既有配置、备份与安全 prefs 兼容） |

- `EnUiStrings.appName = "Flux"`（原全大写 `MOTION CONTROLLER`）、`ZhUiStrings.appName = "Flux"`（原“运动控制器”）；`brandSubtitle = "DG-LAB MOTION COMPANION"`（原 POLAR CONTROL SYSTEM）。
- 分享主题：`Flux 日志` / `Flux 诊断报告`；英文 `Flux logs` / `Flux diagnostic report`。
- 诊断报告头：`FLUX — DG-LAB MOTION COMPANION` + `DIAGNOSTIC REPORT`。
- 音量键无音频媒体会话标题 `Flux`（artist 仍为本地化的 `音量键急停 · 无音频` / `Volume-key E-STOP · silent`）。
- 桌面图标仍为 `blue.png` 生成的蓝色纸飞机/轨道图标（见 [app-icon-v1.10.2.md](app-icon-v1.10.2.md)）；任务栏/桌面标签已是 **Flux**（真机截图 `build/perf/flux-estop-real/10-home-flux-icon-label.png`，本地忽略）。
- 版本保持 `1.10.2 / 261227`（本轮未要求升版本号；`aapt2` 确认 `application-label:'Flux'`、`versionName=1.10.2`、`versionCode=261227`）。

## 2. 急停恢复正常控制的动画与逐项变绿

### 2.1 实现

- **离开急停的转场**：`MainActivity` 的 `AnimatedContent` 现在允许 `initialState == EMERGENCY && targetState != EMERGENCY` 时播放专用恢复动画（进入急停仍为 0 时长、系统栏立即警报色）：
  - 进入 OPERATION/PRE-FLIGHT：`fadeIn(420ms) + slideInVertically(480ms, 从 height/20 上浮) + scaleIn(480ms, 0.97→1)`；
  - 旧 RecoveryScreen：`fadeOut(240ms) + slideOutVertically(300ms, 向上 -height/40)`；
  - 遵循 Reduce Motion（`animator_duration_scale = 0` 时全部 0 时长）；普通 PRE-FLIGHT/OPERATION/ENGINEERING 水平滑动过渡不变。
- **退出内容不串页**：`AnimatedContent` 的 target 改为 `ScreenTarget(screen, recoveryPhase)` 快照；正在退出的 EMERGENCY 内容按其旧 recovery 阶段渲染 RecoveryScreen，不会因全局标志已清空而闪回红色急停页/空页。
- **逐项变绿**（新增纯逻辑 [RecoveryRevealModel.kt](../app/src/main/java/com/motioncontroller/ui/model/RecoveryRevealModel.kt)）：
  - 真实检查结果仍完全来自 `RecoveryModel.derive(state, serviceBound, strings)`；动画不伪造 PASS。
  - 只有真实 PASS 项才先显示为 `检查中`（SteelBlue），轮到它时颜色 260ms 过渡为绿色 `通过`、文字 200ms Crossfade、明细 220ms 淡入；
  - 任何 FAIL / WAITING / DISCONNECTED 项**立即显示真实状态与颜色**，不等待动画、不被绿色掩盖；
  - 顶部 `X / 8 项通过` 只统计已揭示为绿的 PASS 项（`displayedPassCount`）；
  - 揭示节奏：每 `130ms` 一项（`revealCountAt`）；N 项全部轮完后额外停留 `220ms`；检查最少显示 `max(1000ms, N×130+220ms)`；仍受原有 `3200ms` 超时/真实 `canRestore` 门禁约束；Reduce Motion 下 `interval=0` 一次显示全部真实状态。
- `RecoveryScreen` 新增 `revealedCount` 参数与 `RecoveryCheckRow`；原 `CheckRow` 及其他页面不受影响。

### 2.2 真机验证（Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64，Fake APP）

- **手动覆盖（Fake 已连接）抓帧** `build/perf/flux-estop-real/override-connected-frames/`（raw ~7fps）：
  - 帧 09：`0 / 8 项通过`，全部显示 `检查中`，背景从黑向蓝过渡；
  - 帧 12：`3 / 8 项通过` — 本地服务 / V4 中继 / DG-LAB APP 已依次变绿，其余仍为 `检查中`（APP 状态文字正处于 Crossfade）；
  - 帧 17–19：运动识别模型、归一化参数、GNSS、控制会话继续依次变绿，最终 `8 / 8 项通过`；
  - 帧 20–23：**恢复转场中间帧**——RecoveryScreen 淡出/上移的残影与 OperationScreen 淡入/上浮同时可见（帧 20 可见“系统重新检查中”残影叠在 Flux 控制页上）；
  - 帧 21–28：Operation 显示 `CONTROL SESSION RESTORED / 控制界面已恢复` 与「急停恢复」警告；`控制引擎 待机`、`开始控制`（未自动启动）；帧 29 后恢复提示收起。
- **标准复位（解除急停 → 复位确认 → 等待 APP 回执/自检）**：日志 `E-STOP RESET REQUESTED` → 约 1.1s 后 `E-STOP RESET COMPLETE` → 同一恢复检查/转场 → OPERATION 待机 + 恢复横幅；抓帧 `build/perf/flux-estop-real/normal-reset-frames/`。未自动 START。
- **离线强制解除（APP 未连接）**：抓帧 `override-offline-frames/`：`1/8` → `2/8` → `5/8`…本地服务/中继/模型/参数依次变绿；APP/设备立即显示 `未连接`；所有检查超时后落回 PRE-FLIGHT（等待 APP），不再停留急停页；下次启动正常进入 PRE-FLIGHT。

## 3. 屏幕急停按钮双震动反馈

- `ControllerService.emergencyStopFromButton()`（`MainActivity` 的 OPERATION 急停按钮回调）先执行 `vibrateEstopFeedback(doublePulse = true)`，再走同一 `emergencyStop()` 锁存链路。
- 波形 `VibrationEffect.createWaveform(longArrayOf(0, 70, 65, 70), -1)`：**两次 70ms 短振，中间 65ms 间隔**（连续两下）。
- 音量键路径保持原有反馈：第一次短按 28ms、双击确认双振 70/65/70；不会因共用 helper 而重复触发。
- 日志新增 `Svc: estop button double-pulse haptic=sent`（无振动器时 `unavailable`）。
- **真机验证**：09:31:45.322、09:33:01.522、09:35:35.723 三次按屏幕急停均记录 `estop button double-pulse haptic=sent`；同秒系统 `VibratorManagerService: Starting vibrate ... uid 10126 package com.motioncontroller`、`Check AppOp mode VIBRATE ... allow`；按后立即进入 `EMERGENCY STOP` 锁存。音量键振动逻辑未改。

## 4. 急停退出重开保持页面 + 右上角齿轮手动强制解除

### 4.1 保持急停页（既有锁存语义，本轮复验）

- E-STOP 锁存写入独立安全 prefs（`motion_controller_safety`），不随进程结束清除；`EmergencyScreen` 消费返回键，Home/切后台/从最近任务划掉/`am force-stop` 后重新进入均先恢复锁存并停留在急停页。
- 真机：旧构建锁存状态下覆盖安装本轮新包 → 启动直接进入急停页；急停页按 Home → 从桌面/`am start` 返回仍是急停页（`急停锁存 / 解除急停`可见）；本轮开启/结束多次重开均保持。

### 4.2 齿轮入口与黑底红色样式

- `EmergencyScreen` 正常锁存内容顶部（`HeadlineRow`）最右侧新增 `GearButton`，位于 APP / DEV 链路灯之后，40dp 可点击；`contentDescription` = `手动解除急停` / `Manual E-STOP override`。
- **急停页专用样式**（`GearButton` 新增可选颜色参数，默认仍为普通页 POLAR 样式）：黑底 `EmergencyBlack #050506` + 红色描边 `EmergencyRed #E01F1F` + 红色齿轮 `EmergencyBrightRed #FF3B30`；禁用时 `EmergencyRedDim #7E1010`。真机截图 `build/perf/flux-estop-real/07-emergency-gear-black-red.png`：右上角为黑底红框红齿轮，与红黑警戒边框一致。
- 显示规则：普通锁存/复位失败（FAILED）时可用；`REQUESTED / RESETTING / SELF_CHECK` 复位进行中禁用（避免与异步复位竞态）；`RELEASED` 过渡页不显示；`onManualOverride` 仅由该齿轮触发。

### 4.3 手动强制解除语义（新增安全边界）

- 齿轮打开 `McConfirmDialog`（急停红黑配色）：标题「手动解除急停？」/ `CLEAR E-STOP MANUALLY?`，正文说明「仅在确认设备已经停止时使用。此操作会跳过 APP 回执与系统自检，直接清除本机急停锁存；控制不会自动启动。」；取消 / **强制解除**（红色）。
- 确认后调用 `ControllerService.manualOverrideEmergencyStop()`：
  1. 仅锁存状态且无进行中的复位流程时允许；`estopResetInFlight=true`、`estopResetToken++`，防并发；
  2. 停用音量键合成会话与控制租约；`mapper.reset()` + `waveEngine.endSession()`；
  3. **best-effort** 再调 `link.emergencyStop()`（A/B 归零 + `device.op.clear`）并 `link.clearEmergencyStop()`；不等待 APP 回执/不要求链路在线/不走自检；
  4. `persistEstopLatch(false)`；状态：`emergencyStopped=false、armed=false、target/current=0、waveActive=false、estopResetCompletedAtMs=now、estopDeviceStopUnverified=true`（仍 UNVERIFIED）；
  5. 日志 `! E-STOP MANUAL OVERRIDE：用户强制解除锁存（跳过 APP 回执与自检；已重发归零/clear；保持 DISARMED，不自动启动；DEVICE STOP 仍为 UNVERIFIED）`，刷新通知并落盘配置；
  6. 后续仍由 MainActivity 的 RELEASED → RECOVERY CHECK（逐项变绿）→ RESTORED/PREFLIGHT 流程处理；**不会自动 START**。
- **真机结果**：
  - 离线（Fake 未连接）：确认后 `MANUAL OVERRIDE` 日志、通知回「待机|等待 APP」、恢复检查显示 APP/设备未连接并超时落回 PRE-FLIGHT；之后重开不再停留急停页。
  - 已连接（Fake）：确认后恢复检查全部 8 项依次变绿、动画转场回 OPERATION，`控制引擎 待机 / 开始控制`（DISARMED，不自动启动），显示恢复横幅与「急停恢复」警告。
  - 最终黑底红齿轮版：Home 退出重开仍急停 → 点齿轮 → 弹确认框 → 强制解除 → OPERATION 待机（`08-final-override-operation.png`）。

### 4.4 安全语义变化与限制（重要）

- **常规复位路径未变**：仍需链路/APP 回执/自检；失败保持锁存。
- **新增的“手动强制解除”是用户显式要求的逃生口**：它只清除**本机软件锁存**，跳过 APP 回执与自检，不验证 APP/设备是否在线，也不代表设备已停止；`estopDeviceStopUnverified` 仍为 true，`DEVICE UNVERIFIED` 永远显示。使用前必须自行确认设备已停止。
- 强制解除后控制保持 DISARMED、输出目标 0，不自动恢复输出；若链路正常仍会 best-effort 重发归零/clear（不保证送达）。
- 与 Phase 8 文档旧表述“链路/设备不在线时不能复位”的关系：常规复位仍拒绝；仅齿轮手动覆盖可清本地锁存。这是明确的、需二次确认的例外，不是自动解除。
- 本轮仍为 Fake APP，无真实 BLE 输出；不替代硬件急停/断电。

## 5. 构建与验证

- JVM：**351 tests / 54 suites / 0 failures / 0 errors / 0 skipped**（新增 `RecoveryRevealModelTest` 4；更新 `QuickControlModelTest` 应用名断言、`DiagnosticsAndConnectionModelTest` 报告头断言；i18n 键完整性/占位符通过）。
- R8 release：0 警告、`lintVitalRelease` 通过；`verify_apk.py --expect-version-name 1.10.2 --expect-version-code 261227` 与 `zipalign -c -P 16` 通过；`aapt2`：`application-label:'Flux'`、`versionName=1.10.2`、`versionCode=261227`。
- 最终 arm64-only 产物（2026-12-27，含黑底红齿轮）：
  - `app-debug.apk`：`67,114,520 B`，SHA-256 `3ce0a1f9ad1c6ea9f30865ec46aca9c45835267aa52663ea9aedb633418790c3`
  - `app-release-unsigned.apk`：`37,899,211 B`，SHA-256 `b5a5aa19b46364afa41348bbbff8e36d9f82dffe7d5673edd3738d24bbd72b17`
  - 实机测试副本 `build/perf/flux-estop-release-arm64-test-signed.apk`（debug keystore 测试签名，非生产签名）：`37,913,958 B`，SHA-256 `7c9c3c4c57b10f7911d94b47174b9308a816a66440314236bd4e753682007462`
- 真机最终状态：安装测试副本（`versionName=1.10.2`）；桌面图标下方标签 `Flux`；Fake APP 已停止、`adb forward` 已移除、`screen_off_timeout=120000`、`mStayOn=false`、三条动画缩放为 1；`省电策略=无限制` 保留；应用在后台，控制为待机（DISARMED）。
- 真机证据（本地忽略目录 `build/perf/flux-estop-real/`）：`01-emergency-gear-offline.png`（旧版式齿轮，历史）、`02-override-dialog.png`、`override-offline-frames/`、`04-operation-flux.png`、`override-connected-frames/`、`normal-reset-frames/`、`07-emergency-gear-black-red.png`（最终黑底红齿轮）、`09-home-flux-label.png`、`10-home-flux-icon-label.png`。未提交个人真机截图。
- 未验证/边界：真实 DG-LAB APP/BLE 物理停止、生产签名、模拟器回归；手动覆盖路径未做自动化 instrumented 测试（Service 仅真机 + 编译/JVM 纯逻辑覆盖恢复揭示）；`emergencyStopFromButton` 的振动实际手感未人工确认，仅验证系统振动服务启动 + 波形代码 + 双脉冲时序。
