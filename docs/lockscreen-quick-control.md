# Phase 5：锁屏快捷控制（LOCK SCREEN QUICK CONTROL）

> 2026-11-21 · 模拟器 Pixel_10_Pro_XL（Android 17 / API 37）全链路验证；
> 交付 APK 仍为 arm64-only（64.99MB）。单测 268 全绿（新增 16）。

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

- 标题 = 控制阶段：`启动中 / RUNNING · INTENSITY n / 待机 / 停止中 / 故障 / E-STOP LATCHED / E-STOP RESETTING`；
- 连接行 = `APP CONNECTED|WAITING FOR APP · DEVICE READY|DEVICE NOT READY`；
- 详情行 = `AUTO|MANUAL OVERRIDE · <类别> [· PAUSED]`；
- 文案走 `UiStrings`（新增 10 个键，Zh/En 双语，键完整性单测覆盖），跟随界面语言设置；
- 阶段判定复用 `ControlModel`（同一状态机，不另起一套）。

---

## 3. 实现清单

**新增**：
- `app/src/main/java/com/motioncontroller/ui/model/QuickControlModel.kt`
- `app/src/main/java/com/motioncontroller/service/ControllerStateHub.kt`
- `app/src/main/java/com/motioncontroller/service/QuickControlTileService.kt`
- `app/src/main/res/drawable/ic_status_pulse.xml`（通知小图标 + Tile 图标）
- `app/src/main/res/drawable/ic_action_stop.xml` / `ic_action_estop.xml`
- `app/src/test/java/com/motioncontroller/ui/model/QuickControlModelTest.kt`（16 个）

**修改**：
- `ControllerService.kt`：`ACTION_QUICK_STOP` / `ACTION_QUICK_ESTOP`（onStartCommand 处理）、
  通知扩展（PUBLIC + 三行状态 + 动作按钮 + BigText）、通知节流补发（见 §5.1）、
  channel 迁移 `controller_channel_v2`（见 §5.2）、`_uiState` 挂到 Hub、onDestroy 重置 Hub、
  过渡结束/控制循环补通知刷新、Tile 刷新钩子（`TileService.requestListeningState`）；
- `MainActivity.kt`：`EXTRA_OPEN_OPERATION` + `onNewIntent`/`handleQuickIntent` +
  组合内 `LaunchedEffect` 走 `enterOperation` 门禁；
- `AndroidManifest.xml`：`QuickControlTileService`（`BIND_QUICK_SETTINGS_TILE` + `QS_TILE` intent-filter）；
- `ui/i18n/UiStrings.kt` / `ZhUiStrings.kt` / `EnUiStrings.kt`：quick* 10 键。

---

## 4. 测试

- **JVM 单测 268 全绿**（Phase 4A 252 + 本轮 16）：状态行（待机/运行/启动中/急停锁存/急停复位中/服务未运行）、
  连接行、详情行（AUTO/MANUAL/暂停）、中文文案、Tile 点击矩阵（解锁恒 OPERATION、锁屏 STOP/NONE 分支）。
- **模拟器实机验证**（Pixel_10_Pro_XL，Android 17 / API 37，真实中继 + 假 DG-LAB APP
  `build/dev/fake_dglab_app.py` + `adb forward`；**非真实 BLE 设备**）：

| 验证项 | 结果 |
|---|---|
| 通知显示 连接/运行/急停 三类状态 | ✅ `RUNNING · INTENSITY 0 / APP CONNECTED · DEVICE READY / AUTO · STATIONARY` 等组合均验证 |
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
5. 减少动态效果 / TalkBack 全量走查未做（与前几轮相同）。
6. 未做 Compose instrumented UI 测试（与前几轮相同）。
