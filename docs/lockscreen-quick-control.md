# Phase 5 / 5.1：锁屏快捷控制（LOCK SCREEN QUICK CONTROL）

> 2026-11-21 · 模拟器 Pixel_10_Pro_XL（Android 17 / API 37）全链路验证；
> 交付 APK 仍为 arm64-only（64.99MB）。单测 268 全绿（新增 16）。
>
> **2026-12-26 · Phase 5.1（锁屏完整性 & 可靠性）Iteration 1–3 已实施完成**：
> - **Iteration 1（状态正确性）**：FAULT / PAUSED / E-STOP RESET FAILED 独立主标题与原因；`OUTPUT CMD` / `输出指令`
>   语义；展开通知不重复标题；STANDBY 预测类别变化与语言切换即时刷新通知；
> - **Iteration 2（生命周期与刷新）**：G10 快捷操作 Service 实例清理、G8 快捷 Intent 一次性消费、G14 Tile 渲染去重、
>   G15 节流补发按剩余窗口计时、G12 急停锁存独立安全 prefs 并从云备份/设备迁移排除；
> - **Iteration 3（用户可达性）**：ENGINEERING → DIAGNOSTICS 新增「锁屏快捷控制」就绪面板（通知权限 / 通知渠道 /
>   添加 Tile 引导），Tile 增加 `contentDescription` + `stateDescription` 无障碍状态描述。
>
> **286 个 JVM 单测全绿 + `assembleDebug` 成功（63.56 MiB）**；Phase 5.1 未重新执行模拟器/真机验证，
> 也未进入 Phase 6（不包含日志解耦、滑杆去抖、Compose 状态切片、250→160 等性能优化）。
>
> **2026-12-26 · Phase 7 后续状态**：Phase 6（日志环/去抖/状态切片/历史 160）已完成；三分类模型更新后当前全量 **323 tests / 48 suites**；版本升级为 **1.7.0 / 261226**，完整 R8。Phase 7 用 **R8 release x86_64 测试签名包**在 Android 17 模拟器（真实 PIN 安全锁屏 + Fake DG-LAB APP）复测：锁屏通知 RUNNING/连接行可见、展开 STOP/E-STOP、锁屏 STOP→DISARMED/STANDBY、锁屏 E-STOP→LATCHED、解锁 RESET→RECOVERY→STANDBY（不自动 START）、Tile 锁屏运行中 QUICK_STOP / 锁存与待机 NO-OP / 解锁 OPEN_OPERATION、息屏后台 45s 保活均通过；证据 `docs/screenshots/phase7-lockscreen-2026-12-26/`，详见 [phase7-release-hardening.md](phase7-release-hardening.md) §6。**Redmi K90 PM 真机/OEM 锁屏/生产签名仍 NOT MEASURED，下一轮实机最终测试。** 本文 Phase 5/5.1 的数字（268/286、APK 大小）为当时点历史值。
>
> **2026-12-26 · 实机追加（Redmi K90 PM / HyperOS OS4.0 / Android 17，R8 release debug-signed 测试副本）**：
> - **全量主流程实机通过**（真实 IMU/GNSS、ONNX 6ms、人工接管、包络、START/STOP、E-STOP 复位恢复、ENGINEERING/诊断）；本轮为 Fake DG-LAB APP + adb forward，真实 BLE 未测。
> - **真机锁屏控制未通过（BLOCKED）**：① 新渠道系统「在锁定屏幕上」默认 **完全不显示通知**（应用级锁屏通知已开、`vis=PUBLIC` 仍不可见）；需用户进 系统设置→应用通知→通知类别「运动控制服务」→「在锁定屏幕上」手动改为「显示通知及其内容」（应用侧 `CHANNEL_ID v3 + lockscreenVisibility=PUBLIC` 的尝试未能改变 HyperOS 默认，已回退 v2）；② 手动允许后锁屏只显示紧凑只读卡片，**长按/下拉均无 STOP/急停按钮**（解锁通知栏长按可弹出按钮模态——动作本身存在但 HyperOS 锁屏不暴露）；③ adb 模拟触摸在小米锁屏被限制，无法自动化点击；QS Tile 仅验证添加，真机锁屏手动点击未验证（测试后已移除 Tile 并恢复设置）。
> - **动效消失排查**：自动化开头将系统三条动画缩放设为 0，触发 `rememberReduceMotion()`（设计上跳过 E-STOP 跑马灯/展开与复位转场）；已恢复为 1、重启应用并实测跑马灯/自检进度/`E-STOP RELEASED`/`SYSTEM REINITIALIZING` 全部恢复（实机截图 `docs/screenshots/phase7-real-2026-12-26/07/08`，含个人锁屏画面仅本地保留、不入库）。**不是应用回归**；后续自动化勿长期保持动画缩放为 0。
> - 详细实机记录、证据与待决方案见 [phase7-release-hardening.md](phase7-release-hardening.md) §11。

---

## 1. 本轮范围

**只做**（与产品约定一致）：

- ✅ 现有前台服务通知扩展（不新建独立控制服务）；
- ✅ 锁屏显示**连接 / 运行 / 急停**状态；
- ✅ **STOP** 和 **E-STOP** 快捷操作（锁屏可用）；
- ✅ **Quick Settings Tile**；
- ✅ 解锁后进入完整 **OPERATION**；
- ✅ 复用 `ControllerService` 现有控制接口（`disarm()` / `emergencyStop()`）；
- ✅ 息屏、锁屏、解锁和后台运行验证。

**不做**（明确排除）：

- ❌ 完整自定义 Android 锁屏替代界面；
- ❌ 锁屏启动控制（锁屏永远不 arm / 不复位）；
- ❌ 锁屏强度调整；锁屏修改波形；
- ❌ 新建独立控制服务；
- ❌ 完整设备波形编辑器（产品默认：DG-LAB APP 负责底层脉冲波形，
  MotionController 负责运动识别 + 强度映射 + 可选强度包络，见 §3.13 / `docs/phase4-device-waveform-plan.md`）。

---

## 2. 架构与安全语义

### 2.1 组件

| 组件 | 文件 | 职责 |
|---|---|---|
| 状态派生（纯 JVM 可测） | `ui/model/QuickControlModel.kt` | `derive(UiState, UiStrings)` → 通知/磁贴的标题、连接行、详情行、磁贴状态；`tileAction(state, locked)` → 点击决策 |
| 状态发布点 | `service/ControllerStateHub.kt` | 进程内唯一 UiState flow（唯一写入者仍是 ControllerService）；磁贴/通知只读 |
| 通知扩展 | `service/ControllerService.kt` | `VISIBILITY_PUBLIC` 通知：连接/运行/急停三行 + STOP/E-STOP 动作按钮；内容点击 → OPERATION |
| Quick Settings Tile | `service/QuickControlTileService.kt` | 状态展示（label/subtitle/state）+ 点击路由 |
| 入口路由 | `MainActivity.kt` | `EXTRA_OPEN_OPERATION` → 组合内走既有 `enterOperation` 门禁 |

### 2.2 快捷操作语义（安全优先）

- **STOP**（通知按钮 / Tile 单击）→ 复用 `ControllerService.disarm()`：A/B 归零 + `device.op.clear`
  + 清 PulseTask，**非锁存**，可恢复。按钮语义与 OPERATION 页 STOP 完全一致。
- **E-STOP**（通知按钮）→ 复用 `ControllerService.emergencyStop()`：归零 + clear + **锁存**；
  已锁存时按钮退化为「重发停止命令」（与 EmergencyScreen 的重发入口同语义，幂等安全）。
- **锁屏不放 E-STOP 到 Tile 单击**：单击是易误触的粗粒度手势，误触 E-STOP 的代价 = 锁存 + 完整复位流程；
  锁屏 E-STOP 由**带标签的通知按钮**提供（明确的有意动作）。
- **锁屏不做启动/复位**：Tile 在锁屏 + 已急停/空闲时点击无动作（`QuickAction.NONE`）；
  复位是多步安全流程，必须解锁后在紧急页完成。
- **解锁后**（通知内容点击 / Tile 点击）→ 进入完整 OPERATION；仍受 `enterOperation` 门禁约束
  （APP 未连接一律落回 PRE-FLIGHT）；急停锁存时渲染紧急页（既有优先级不变）。
- 陈旧入口不拉引擎：`ACTION_QUICK_*` 仅在引擎已在运行时执行（服务未运行 → 忽略 + 日志）。

### 2.3 Tile 点击矩阵（`QuickControlModel.tileAction`，JVM 可测）

| 设备状态 | 锁屏 | 解锁 |
|---|---|---|
| 运行中 / 启动中 | **QUICK_STOP**（disarm） | OPEN_OPERATION |
| 待机 / 服务未运行 | NONE（不做锁屏启动） | OPEN_OPERATION |
| 急停锁存 | NONE（复位不在锁屏做） | OPEN_OPERATION（→ 紧急页） |

### 2.4 通知内容（`QuickControlModel.derive`）

- 标题 = 控制阶段，安全/异常状态优先：
  `E-STOP RESET FAILED > E-STOP RESETTING > E-STOP LATCHED > FAULT > SERVICE NOT RUNNING > STARTING > PAUSED > RUNNING > STANDBY/STOPPING`；
  - 运行中：`RUNNING · OUTPUT CMD n` / `控制运行中 · 输出指令 n`（n 是控制侧下发值，**不是** APP 上报值或设备实测值）；
  - 看门狗暂停：`PAUSED · OUTPUT CMD 0` / `已暂停 · 输出指令 0`（不再显示成 RUNNING · INTENSITY 0）；
  - 故障：`FAULT` / `故障`；急停复位失败：`E-STOP RESET FAILED` / `急停复位失败`；
- 连接行 = `APP CONNECTED|WAITING FOR APP · DEVICE READY|DEVICE NOT READY`；
- 详情行 = `AUTO|MANUAL OVERRIDE · <类别>`；FAULT 时显示 `engineError` 原因；E-STOP RESET FAILED 时显示
  `estopResetFailureText` 失败原因；PAUSED 已由主标题表达，不再重复追加；
- 展开通知的大文本只包含连接行 + 详情行（`QuickControlModel.notificationBigText`），标题由 contentTitle 单独展示，不重复；
- 文案走 `UiStrings`（当前 quick* 11 个键，Zh/En 双语，键完整性单测覆盖），跟随界面语言设置；
- 阶段判定复用 `ControlModel`（同一状态机，不另起一套）。

### 2.5 Phase 5.1 Iteration 1 刷新一致性修复

- **FAULT**：`reconcileEngines` 启动失败分支在 `engineError` 落定后强制刷新一次通知（此前
  `publishStoppedState` 先于错误写入，通知停留在“服务未运行”）。
- **STANDBY 类别刷新**：`handlePrediction` 每次预测更新后调用非强制 `refreshNotification(force = wasPaused)`；
  签名未变直接返回，1s 节流被命中时挂补发，因此第三行不会长期停留旧类别。
- **语言切换即时同步**：`MainActivity.applyLanguageMode` 写入语言偏好后调用
  `service?.refreshQuickControlForLanguage()` → 强制重发按新语言派生的通知（不改变任何控制状态）。
- 仍保留：`VISIBILITY_PUBLIC`、channel `controller_channel_v2`（DEFAULT + 静默）、1s 节流 + 尾部补发；
  Iteration 1 未重做通知架构，未处理 Service 生命周期、Tile 去重、Intent 一次性消费、备份策略与权限引导
  （这些在 Iteration 2/3 处理，见 §2.6/§2.7）。

### 2.6 Phase 5.1 Iteration 2：生命周期与刷新

- **G10 快捷操作 Service 生命周期**（`ControllerService.onStartCommand`）：`ACTION_QUICK_STOP / ACTION_QUICK_ESTOP`
  路径中若 `handleQuickAction` 返回 false（服务/引擎未运行，例如通知 PendingIntent 在服务销毁后重新创建了 Service），
  立即 `stopSelf(startId)` 并返回 `START_NOT_STICKY`——不拉起引擎、不进入前台、不遗留无通知/无引擎的 Service 实例与
  HandlerThread。若引擎在跑但 `foregroundStarted=false`，先 `startForegroundSafe()` 再返回 `START_STICKY`。
- **G8 快捷 Intent 一次性消费**（`MainActivity`）：`handleQuickIntent` 读取后立刻 `removeExtra(EXTRA_OPEN_OPERATION)`；
  `onNewIntent` 先 `setIntent(intent)` 再消费；`onCreate(savedState != null)` 不重放旧 extra，只从 saved state 恢复
  “待消费” `pendingOpenOperation`；待办标志写入 `onSaveInstanceState`，组合内消费后清零。配置变化/进程重建不会
  因旧 extra 再次跳 OPERATION，同时旋转屏幕时尚未消费的请求不会丢失。
- **G14 Tile 更新去重 + 无障碍**（`QuickControlTileService` + `QuickControlModel`）：
  - `tileRenderKey = tileState | appName | headline | stateDescription | contentDescription`；
    仅当签名变化才调用 `tile.updateTile()`，忽略 logs / predictionAgeMs 等无关 UiState 高频字段；
  - `lastRenderKey` 在 `onStartListening` / `onTileAdded` / `onDestroy` 重置；`onTileAdded` 立即发布；
  - `tile.contentDescription = appName · headline · connectionLine`（紧凑磁贴仅图标时 TalkBack 也能读出状态与连接），
    `tile.stateDescription = headline`。
- **G15 节流补发时机**（`NotificationRefreshPolicy.remainingThrottleMs` + `ControllerService`）：
  非强制刷新在节流窗口内被跳过时，补发只等待**剩余窗口**（`minInterval - elapsed`，至少 1ms），不再固定再等满 1s；
  窗口末尾变化的可见延迟从最坏接近 2s 收敛到约 1s。
- **G12 急停锁存备份隔离**（`ControllerService` + `res/xml/backup_rules.xml` + `data_extraction_rules.xml`）：
  - 锁存写入独立安全 prefs `motion_controller_safety`（key `estop_latched`），不再放普通 `motion_controller`；
  - 升级迁移：若安全 prefs 无该 key 而旧普通 prefs 有，则迁移到安全 prefs 并删除旧 key（旧锁存不丢）；
  - 云备份、设备间迁移（Android 12+ data-extraction-rules）与旧版 fullBackupContent 都只排除
    `motion_controller_safety.xml`；**不关闭 `allowBackup`**，`mapping_json` / 连接配置等普通偏好继续按系统默认备份。
  - 锁存仍是设备本地安全状态，不能靠云备份/迁移到另一台设备恢复；清除 App 数据/卸载仍会绕过（硬件急停仍是最终手段）。

### 2.7 Phase 5.1 Iteration 3：用户可达性

- **就绪面板位置**：既有 **ENGINEERING → DIAGNOSTICS** 页内新增 `LockScreenQuickControlPanel`（不新增页面、不改 OPERATION 密度）。
  纯模型 `LockScreenReadinessModel.derive(LockScreenReadinessInput)`（JVM 可测）读取：
  - **通知权限 / 应用通知**：Android 13+ 运行时权限 + `NotificationManager.areNotificationsEnabled()`
    → `已就绪` / `未授权（锁屏通知不可见）` / `通知已关闭（请在系统设置中开启）`；
  - **通知渠道 `controller_channel_v2`**：未创建（服务尚未启动，提示等待）、`OK`、关闭（IMPORTANCE_NONE）、
    重要性低于 DEFAULT（Android 17 可能隐藏锁屏通知）、锁屏隐藏（VISIBILITY_SECRET）→ 后三者提供「打开渠道设置」；
  - **快速设置磁贴**：说明锁屏运行中单击=停止；提供「添加快速设置磁贴」：Android 13+ 走
    `StatusBarManager.requestAddTileService(...)` 系统确认（按 `TILE_ADD_REQUEST_*` 结果 Toast：已添加/已存在/未添加/失败）；
    Android 12 无该 API，提示到快捷设置编辑中手动添加。
- **操作入口**：权限未授权时请求运行时权限；若已“不再询问”/不可再弹窗则跳应用通知设置；
  应用通知总开关关闭 → `ACTION_APP_NOTIFICATION_SETTINGS`；渠道异常 → `ACTION_CHANNEL_NOTIFICATION_SETTINGS`（带 CHANNEL_ID）；
  面板在 `onResume`、权限回调、`onServiceConnected` 时刷新真实状态（`onCreate` 首帧前也先读一次）。
- **Tile 无障碍**：见 §2.6，`contentDescription` 含应用+当前状态+连接行，`stateDescription` 含当前状态行；
  语言切换后 Tile 渲染签名变化，下次监听/通知驱动刷新时同步新语言无障碍文案。
- **i18n**：新增 `lockScreen*` 24 键（Zh/En 同步，键完整性单测覆盖）；quick* 仍为 11 键。

---

## 3. 实现清单

**新增**：
- `app/src/main/java/com/motioncontroller/ui/model/QuickControlModel.kt`
- `app/src/main/java/com/motioncontroller/ui/model/LockScreenReadinessModel.kt`（Phase 5.1 Iteration 3 纯派生）
- `app/src/main/java/com/motioncontroller/ui/engineering/LockScreenQuickControlPanel.kt`（既有 DIAGNOSTICS 页内面板）
- `app/src/main/java/com/motioncontroller/service/ControllerStateHub.kt`
- `app/src/main/java/com/motioncontroller/service/NotificationRefreshPolicy.kt`（Iteration 2 节流剩余窗口纯逻辑）
- `app/src/main/java/com/motioncontroller/service/QuickControlTileService.kt`
- `app/src/main/res/drawable/ic_status_pulse.xml`（通知小图标 + Tile 图标）
- `app/src/main/res/drawable/ic_action_stop.xml` / `ic_action_estop.xml`
- `app/src/test/java/com/motioncontroller/ui/model/QuickControlModelTest.kt`（23 个）
- `app/src/test/java/com/motioncontroller/ui/model/LockScreenReadinessModelTest.kt`（6 个）
- `app/src/test/java/com/motioncontroller/service/NotificationRefreshPolicyTest.kt`（5 个）

**修改**：
- `ControllerService.kt`：`ACTION_QUICK_STOP` / `ACTION_QUICK_ESTOP`（onStartCommand 处理 + G10 `stopSelf(startId)`）、
  通知扩展（PUBLIC + 三行状态 + 动作按钮 + BigText）、通知节流补发（见 §5.1；G15 剩余窗口）、
  channel 迁移 `controller_channel_v2`（见 §5.2）、`_uiState` 挂到 Hub、onDestroy 重置 Hub、
  过渡结束/控制循环补通知刷新、Tile 刷新钩子（`TileService.requestListeningState`）、
  G12 独立安全 prefs + 旧锁存迁移、Iteration 1 的 FAULT 失败后刷新/STANDBY 预测刷新/语言切换刷新；
- `QuickControlTileService.kt`：G14 渲染签名去重 + `onTileAdded` + `contentDescription` / `stateDescription`；
- `MainActivity.kt`：G8 Intent 一次性消费/`setIntent`/saved pending；Iteration 3 就绪状态采集与刷新、
  权限请求/系统通知设置/渠道设置/`requestAddTileService` 回调；
- `res/xml/backup_rules.xml`、`res/xml/data_extraction_rules.xml`：G12 排除 `motion_controller_safety.xml`；
- `ui/engineering/EngineeringScreen.kt` / `EngineeringDiagnosticsTab.kt`：接入 `LockScreenQuickControlPanel`；
- `ui/i18n/UiStrings.kt` / `ZhUiStrings.kt` / `EnUiStrings.kt`：quick* 11 键（Phase 5.1 新增 `quickStatusEstopResetFailed`）
  + `lockScreen*` 24 键（Iteration 3）。

---

## 4. 测试

- **JVM 单测 286 全绿**（Phase 4A 252 + Phase 5 16 + Phase 5.1 新增 18 = Iteration 1 5 + Iteration 2/3 13）：
  - Phase 5：状态行（待机/运行/启动中/急停锁存/急停复位中/服务未运行）、连接行、详情行（AUTO/MANUAL）、
    中文文案、Tile 点击矩阵（解锁恒 OPERATION、锁屏 STOP/NONE 分支）；
  - Phase 5.1 Iteration 1：FAULT 优先于服务未运行并带原因、PAUSED 主标题显示输出指令 0、
    E-STOP RESET FAILED 独立标题与失败原因、急停状态优先于服务未运行、展开通知大文本不重复标题、
    STANDBY 类别变化改变派生详情行；中文新文案同步验证；
  - Phase 5.1 Iteration 2/3：Tile 无障碍描述（中/英）、Tile 渲染签名去重（忽略 logs/predictionAgeMs/detailLine，
    反映输出指令与语言变化）、节流剩余窗口（5 个边界）、锁屏就绪模型（权限缺失/通知关闭/渠道未创建/关闭/重要性低/
    锁屏隐藏/磁贴支持能力，6 个）；锁屏就绪面板 24 个新 i18n 键由 `UiStringsTest` 反射覆盖；
  - **未覆盖**：G10 Service 实例清理、G8 Activity Intent 生命周期、G12 SharedPreferences 迁移/系统备份规则
    需要 Android 运行时/仪器测试或模拟器验证，本轮仅编译 + 代码审查 + JVM 纯逻辑测试覆盖。
- **模拟器实机验证**（Phase 5 历史，2026-11-21；Pixel_10_Pro_XL，Android 17 / API 37，真实中继 + 假 DG-LAB APP
  `build/dev/fake_dglab_app.py` + `adb forward`；**非真实 BLE 设备**；Phase 5.1 未重跑）：

| 验证项 | 结果 |
|---|---|
| 通知显示 连接/运行/急停 三类状态 | ✅（Phase 5 历史文案）`RUNNING · INTENSITY 0 / APP CONNECTED · DEVICE READY / AUTO · STATIONARY` 等组合均验证；Phase 5.1 起改为 `OUTPUT CMD` 语义 |
| 通知在**安全锁屏**可见（PIN 锁） | ✅ 截图 10：`E-STOP LATCHED · AUTO · PENDING / WAITING FOR APP · DEVICE NOT READY` |
| 锁屏 STOP 快捷操作 | ✅ `quick action: STOP (disarm)` → DISARMED → 通知 STOPPING→STANDBY |
| 锁屏 E-STOP 快捷操作 | ✅ `quick action: E-STOP` → 锁存 → 通知 `E-STOP LATCHED` |
| STARTING→RUNNING / STOPPING→STANDBY 过渡显示 | ✅ 450ms 过渡窗口后通知自动补发 |
| 急停复位过程显示 | ✅ 通知 `E-STOP RESETTING` → 复位完成 → STANDBY（假 APP ACK 链路） |
| QS Tile 状态展示 | ✅ 锁屏 QS 可见（ACTIVE 深蓝 = 运行/锁存）；label=MOTION CONTROLLER |
| Tile 锁屏点击（运行中） | ✅ `click: locked=true action=QUICK_STOP` → DISARMED |
| Tile 锁屏点击（待机/锁存） | ✅ `click: locked=true action=NONE`（无动作，符合设计） |
| Tile 解锁点击 | ✅ `click: locked=false action=OPEN_OPERATION` → 落 OPERATION |
| 通知内容点击（解锁进入） | ✅ topResumedActivity = MainActivity → OPERATION |
| 息屏 + 后台 45s | ✅ 服务/推理/通知持续（Map/ML 每秒心跳、通知保活） |
| 急停锁存跨重装修复 | ✅ `install -r` 后恢复锁存（`estop_latched` prefs） |

截图：`docs/screenshots/lockscreen-2026-11-21/`（02 PRE-FLIGHT 全通过、03/04/05 锁屏通知与动作、
06/08/09 QS Tile、10 安全锁屏通知可见）。

---

## 5. 验证中发现并修复的问题

### 5.1 通知节流丢更新 → 状态稳定后永久停留旧文案（实测复现，已修）

**根因**：`refreshNotification` 的 1s 节流在窗口内直接丢弃更新；而 `onLinkState` 只在链路状态**变化**时触发。
APP 握手→接入→设备快照在 ~100ms 内连续变更：只有第一条能发出，其余被节流；之后状态稳定 → 再无触发点
→ 通知永久显示「等待 APP」（实测 55s+ 不更新）。

**修复**：节流被跳过时挂一个**补发**（`scheduleTrailingNotificationRefresh`，同一时刻最多一个，
scope 取消兜底），窗口结束后补 post。另补两处触发点：`scheduleTransitionEnd`（STARTING/STOPPING →
RUNNING/STANDBY）与控制循环强度/波形更新（签名去重 + 节流仍生效）。

### 5.2 Android 17 锁屏隐藏静默/低重要性通知（实测，已修）

**现象**：`vis=PUBLIC` 的通知在安全锁屏上不显示（Messages 等 alerting 通知正常显示）。
两个触发因素（逐一实测确认）：
1. `setSilent(true)` 产生的 `FLAG_SILENT`；
2. channel `IMPORTANCE_LOW`（importance=2）。

**修复**：去掉 `setSilent(true)`；channel 改 `controller_channel_v2` + `IMPORTANCE_DEFAULT`，
声音/振动/灯光在 channel 层关闭（保持静默）+ `setOnlyAlertOnce(true)`。
**注意**：同 ID channel `delete` 后重建会**还原旧 importance**（系统保留已删除 channel 的设置），
必须换新 ID 迁移（已保留对旧 `controller_channel` 的清理）。

### 5.3 模拟器镜像的 Berberis arm64 翻译层启动即 SIGSEGV（环境问题，非本工程缺陷）

本 AVD（Android 17，`libndk_translation.so`/Berberis）翻译执行 APK 内 arm64 `.so`
（`libonnxruntime.so` / `libandroidx.graphics.path.so`）时在启动阶段崩溃
（tombstone：`/memfd:exec` 单帧 + `BERBERIS` 结构 + base.apk 内 AArch64 指令字节）。
本轮验证改用 **x86_64 原生库临时构建**（`abiFilters += x86_64`，onnxruntime-android AAR 自带 x86_64），
验证结束后已撤回；**交付 APK 仍为 arm64-only**。真机（Redmi K90 PM，arm64 原生）不受影响。
后续如需在该镜像跑 arm64 APK，可换旧版系统镜像或继续用 x86_64 验证构建。

---

## 6. 已知边界 / 后续

1. **仍为真实中继 + 假 DG-LAB APP**：真实 BLE 郊狼主机的端到端（尤其急停物理停止）仍未验证
   （与 §3.8 一致，DEVICE 永远 UNVERIFIED）。
2. **Tile 副标题显示依赖系统磁贴布局**：Android 15+ 紧凑磁贴只显示图标（副标题进 content-desc，
  TalkBack 可读）；用户在磁贴编辑中调大后显示 label+subtitle。锁屏状态主显示面是通知（已验证）。
3. Tile 单击为单一动作（无双按钮）：锁屏 E-STOP 走通知按钮（有意设计，见 §2.2）；
   未做 Tile 长按自定义（系统默认打开应用设置）。
4. 通知动作按钮不可禁用（NotificationCompat 无禁用态）：两个按钮常显，
   空闲时点 STOP = 幂等 disarm（无害），锁存时点 E-STOP = 重发停止命令（安全）。
5. 减少动态效果 / TalkBack 全量走查未做（与前几轮相同）；本轮为 Tile 增加 `contentDescription` +
   `stateDescription`，但未在 TalkBack 真机走查确认实际朗读顺序/重复度。
6. 未做 Compose instrumented UI 测试（与前几轮相同）。
7. **Phase 5.1 已完成的后续项**：Iteration 2 的 G10/G8/G14/G15/G12 与 Iteration 3 的 G18/G19/Tile 无障碍描述
   均已在代码落地（见 §2.6/§2.7）；**未重新执行模拟器/真机验证**，以下需真机/仪器验证：
   快捷操作销毁后 Service 实例是否确实消失、通知点击/旋转/进程重建是否存在意图重放、Tile 是否只更新一次、
   补发延迟体感、云备份/设备迁移是否排除安全 prefs、系统「添加磁贴」确认框与通知权限/渠道设置页跳转、
   TalkBack 朗读效果。
8. **G12 边界**：独立安全 prefs 排除云备份/设备迁移；旧版本（Phase 5.1 之前）已生成的备份中若仍含
   `motion_controller/estop_latched`，恢复到新版本时会在首次启动被当作旧锁存迁移（保守显示急停锁存，需显式复位）；
   用户清除 App 数据/卸载仍会绕过锁存（硬件急停仍是最终保障）。
9. **Phase 6（未开始）**：日志与 UiState 解耦、滑杆持久化去抖、Compose 状态切片、特征分配/250→160 等性能优化
   本轮均未触碰。


## 7. HyperOS 锁屏兼容边界（2026-12-26 实机结论）

Redmi K90 PM / HyperOS OS4.0 / Android 17 实测：

- 新通知渠道默认可能被系统设为「锁屏完全不显示」。用户需要在系统通知类别中手动允许锁屏显示；应用的 `VISIBILITY_PUBLIC` 不能覆盖用户/OEM 的锁屏隐私设置。
- 即使允许显示，HyperOS 锁屏通知仍是只读紧凑卡片，不暴露 STOP/E-STOP 动作。解锁后的通知栏长按同一通知可以显示动作，说明 PendingIntent 本身可用；被隐藏的是锁屏 UI 的操作入口。
- Quick Settings Tile 在此设备上的锁屏点击尚未完成手动验证，不得宣传为已支持。Tile 可添加、AOSP 模拟器通过，都不能替代 HyperOS 真机确认。
- 诊断面板的“配置正常”只表示应用能读取到的通知权限/渠道设置无明显阻塞，不代表厂商 SystemUI 一定展示卡片或操作按钮。
- 产品边界：不播放音频、不伪造真实曲目，也不启动 `mediaPlayback` 前台服务或使用无障碍服务绕过锁屏。新增实验方案使用 `MediaSession + VolumeProvider` 远程音量路由，并在 ARMED 期间发布一个明确标记“控制按键路由 / NO AUDIO”的合成活动 PlaybackState；这是为了满足 AOSP 的默认音量会话选择条件，系统可能因此显示媒体控制卡片。音量上键双击依赖系统转发 `ADJUST_SAME` 释放事件，缺少释放事件时按 fail-closed 处理，不触发急停。厂商路由尚未验证前，锁屏通知/磁贴/音量键均不得宣传为可靠急停入口；请使用屏幕 E-STOP。任何入口均不得将 APP ACK 当作设备已停止的证明，底层设备停止回执仍为 `DEVICE UNVERIFIED`。
