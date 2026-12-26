# HyperOS 实机偶发「无法连接 / APP 断开」诊断与修复（2026-12-26）

> 范围：Redmi K90 PM（`25102RKBEC`）/ HyperOS OS4.0（`OS4.0.8.0.XPMCNXM`）/ Android 17 / arm64，真实 DG-LAB APP 4.x（`com.bjsm.dungeonlabs4`）+ 真实控制会话导出的诊断报告。本文所有系统冻结证据来自该设备的 `logcat`；应用侧日志来自用户导出的 `MOTION CONTROLLER — DIAGNOSTIC REPORT`（generated 2026-12-26 21:52:43）及同机 `adb logcat`。真实 BLE 设备物理停止确认仍不可得（`DEVICE UNVERIFIED`）。

## 1. 现象与导出报告关键时间线

用户反馈：实机用真实 DG-LAB APP 控制时，偶发「无法连接 / APP 断开」。导出报告（`version 1.7.0`，`targetId=a606a91f`，导出时 `apps=0`、`serviceRunning=true`）最近日志：

```
21:44:29.790 APP 断开 clientId=6d408057 code=1006 reason=- remote=true
21:49:46.853 idle_timeout: 控制器 a606a91f 已 300s 无 APP 接入（单机形态不主动断开，等待重连）
21:49:46.856 WS 握手 UA=okhttp/3.14.9 Connection=Upgrade; close
21:49:46.863 APP 接入 clientId=135cd00b targetId=a606a91f 总数=1
21:49:46.926 → APP devices.get reqId=50 targets=1
21:50:01.177 APP 断开 clientId=135cd00b code=1000 reason=disconnect by user remote=true
21:50:02.340 WS 握手 ...
21:50:02.341 APP 接入 clientId=47ce1206 ...
21:50:02.361 ← t=ev ev=devices.snapshot payload=[COYOTE_030 connected ...]
21:50:06.891 控制租约已启用（600ms；需持续续期） / ARMED
21:50:07.026 → APP device.op reqId=52 ... ; ... 真实控制正常
21:50:09.734 volume-key E-STOP: double VOLUME_UP received
21:50:09.735 急停下发 A/B 归零 + clear（targets=1，queued=3）→ 21:50:09.784 三条响应
21:50:15.591 E-STOP RESET COMPLETE ...
21:52:39.053 APP 断开 clientId=47ce1206 code=1006 reason=Connection reset by peer remote=false
21:52:39.053 APP 全部断开：控制器归零、清空设备
```

两个异常点：

1. **21:49:46 首次连接**：WS 握手成功、APP attach 成功、controller 发出 `devices.get reqId=50`，但 14 s 内没有 `devices.snapshot` / 任何响应；用户手动断开（code=1000 "disconnect by user"），重连后 20 ms 内 snapshot 正常到达。
2. **21:52:39 连接被重置**：`code=1006 reason=Connection reset by peer remote=false`，随即 `apps=0`；无重连（DG-LAB APP 在 socket 1006 后不会自动重连，Phase 3 已知行为）。

## 2. 根因：HyperOS 后台冻结了 MotionController 进程（不是 V4 握手失败）

### 2.1 直接证据（同机 logcat，uid 10126 / pid 22134）

- 21:50:56.230 `PolicyMaker: uid=10126 pkg=com.motioncontroller reason=freeze_able`
- 21:50:56.231 `GreezeManager: FZ uid = 10126 reason =screen_off success !`
- 21:50:56.233 `ActionExecute: freezeUid SUCCESS: uid=10126 pkg=com.motioncontroller reason=screen_off`
- 21:52:38.847 `GreezeManager: THAW uid = 10126 pid = [ 22134 ] reason : screen_on caller : 1`
- 21:52:39.053（解冻后 206 ms）`V4: APP 断开 clientId=47ce1206 code=1006 reason=Connection reset by peer remote=false`

进程被冻结约 102 s，期间中继 socket 无人读取/应答；解冻后 Java-WebSocket 的 `handleIOException` 以 1006 + `Connection reset by peer`（`remote=false`）关闭并上报。DG-LAB APP 不自动重连，因此用户看到「无法连接 / APP 断开」。

首次连接失败同样发生在后台冻结窗口：系统日志显示 21:49:46.840 `THAW ... activity_front`，随后 21:49:48.713 / 21:49:54.236 `triggerQuickFreezeMode ... com.motioncontroller reason=quit`；DG-LAB APP 日志在 21:49:46.153 变为 `mAppVisible=false`（刚发起连接就切走）。此时 `devices.get reqId=50` 没有回应，首帧 snapshot 也缺失；重连（APP 回到前台）后立刻成功。

### 2.2 为什么应用侧看起来「已连接但无设备」/「连不上」

- 冻结期间 relay 线程不运行：APP 的 `devices.get` 收不到响应、snapshot 无法处理；APP 侧也可能因切后台/冻结而延迟发送 snapshot。
- 之前 `devices.get` **只在 attach 后发送一次，没有超时重发**（Phase 3 风险 #2）：首帧丢失/APP 未就绪时，设备列表可能一直为空，直到用户重连。
- 冻结可能让系统销毁 Service；旧 `MainActivity` 只在 `onCreate` 调 `startForegroundService`，`onStart` 只 `bindService(BIND_AUTO_CREATE)`。若 Service 在后台被销毁，返回已有 Activity 时只绑定、不走 `onStartCommand`/`startEngine` → 实机可见「本地服务 失败 / V4 中继 失败」、9998 不监听 → APP 必然无法连接（本次冻结复现中实际出现）。

### 2.3 为什么必须改 HyperOS 的「省电策略」而不是普通电池优化

HyperOS（MIUI PowerKeeper）有独立于 AOSP 的冻结策略：

- 应用未在最优先列表时：`PolicyMaker ... reason=freeze_able` → `GreezeManager FZ uid=... reason=screen_off / tobg success`；即使应用有 `specialUse` 前台服务、通知常驻，仍会被冻结。
- DG-LAB APP 的状态是 `PolicyMaker ... reason=NO_RESTRICT_APP`（系统「省电策略 → 无限制」列表），所以它不被冻结。
- 系统设置 `Settings.System.MILLET_NO_RESTRICT_APP` 保存该列表。本次实测：
  - 仅用 `cmd deviceidle whitelist +com.motioncontroller`（AOSP 电池白名单）后，仍出现 `reason=freeze_able` + `FZ uid=10126`（21:58:23）。
  - 仅把 `RUN_ANY_IN_BACKGROUND` 设为 allow 后，仍出现 `reason=freeze_able` + `FZ uid=10126`。
  - 在系统「电量详情 → 省电策略」选择 **无限制** 后，`MILLET_NO_RESTRICT_APP` 变为包含 `com.motioncontroller`；随后 `PolicyMaker ... reason=NO_RESTRICT_APP`，息屏后台 80 s 无 `FZ`。
  - 还原额外测试白名单/appop、只保留 `MILLET_NO_RESTRICT_APP` 后，再次 80 s 息屏仍是 `reason=NO_RESTRICT_APP`、无 `FZ`。
- 应用不能直接写这个 OEM 设置（需用户授权/系统页面）；正确做法是**检测 + 明确引导**。

## 3. 本次修复

### 3.1 HyperOS 省电策略检测与一键入口

- 新 `ui/model/BackgroundPolicyModel.kt`：解析 `MILLET_NO_RESTRICT_APP` 为 `UNRESTRICTED / RESTRICTED / UNKNOWN / NOT_APPLICABLE`（仅 Xiaomi/Redmi/POCO 生效），纯 JVM 可测。
- 新 `ui/components/BackgroundPolicyNotice.kt`：
  - 每 1 s 重读设置；受限/未知时在 **PRE-FLIGHT、OPERATION** 显示醒目警告与按钮「打开省电策略 · 设为无限制」；进入 **ENGINEERING → DIAGNOSTICS** 显示当前状态（无限制时绿色）。
  - 按钮通过 `Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（`package:` URI）打开系统页面；本机实测直接进入 HyperOS `PowerDetailActivity`（电量详情），用户点「无限制」即可；返回后提示自动消失。失败则回退到应用详情页。
  - `AndroidManifest.xml` 增加 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 权限。
- 文案：Zh/En 新增 `batteryKeepAlive*` 5 个键。

### 3.2 服务在后台被销毁后，回前台自动重启

- `MainActivity`: `startForegroundService` 从 `onCreate` 移到 `onStart`（紧邻 `bindService`；Activity 重建/回前台都保证执行）。`startEngine` 对已运行引擎幂等。
- 实机验证：冻结导致 `service destroy` 后，回到/打开 MotionController → `V4: 中继启动/中继就绪/APP 地址`、`isForeground=true`、UI 本地服务通过、9998 重新监听；不再停留在「本地服务失败 / V4 中继失败」。

### 3.3 进程停顿（冻结）诊断日志

- 新 `service/ProcessStallDetector.kt`（纯 JVM 可测）+ `ControllerService` 每 2 s 的 liveness loop（`SystemClock.uptimeMillis()`，深睡不计入 uptime；OEM 冻结而 CPU 仍在跑时会看到大间隔）。
- 解冻后写入日志环（会出现在下次导出的诊断报告）：
  `! 进程停顿 77625ms（uptime）：系统冻结/休眠可能挂起了中继与 APP 长连接；…请将省电策略设为「无限制」`
- 实机复现：受限策略下后台息屏，`GreezeManager FZ ... reason=tobg` → 解冻后应用记录 `进程停顿 77625ms` / `78351ms`，紧接着 `APP 断开 ... Connection reset by peer`，与用户报告一致。

### 3.4 设备快照缺失时重试 `devices.get`

- `V4Controller`：attach 后首次 `devices.get` 仍延迟一个 tick；若之后仍未收到设备快照/增量/带 devices 的响应，则每 3 s 重试，最多 4 次（可在构造参数调整），收到任何 snapshot/patch/slots.patch 即停止；重试与耗尽都有日志。首帧丢失/APP 初始化较慢时不再永久空设备。
- 新 JVM 测试 `V4ControllerDevicesSyncTest`：不发送 snapshot → 收到初次 + 重试 `devices.get` 并记录重试；补发 snapshot 后停止重试、设备状态恢复。

### 3.5 去掉已确认的测试竞态

- `V4ControllerEstopPhaseTest.connectAndSnapshot` 回复 `devices.get` 的 `resp` 后等待该 pending 被控制器移除，再进入后续断言；此前多次偶发 `expected:<2> but was:<3>`（`devices.get` 回执尚未处理）。属测试时序问题，不是业务丢失命令。

## 4. 验证结果

- **JVM**：`345 tests / 53 suites / 0 failures / 0 errors / 0 skipped`（新增 `BackgroundPolicyModelTest` 6、`ProcessStallDetectorTest` 5、`V4ControllerDevicesSyncTest` 1，及原有全部测试）。
- **构建/产物**（arm64-only，R8 release，version 1.7.0 / 261226；R8 0 警告，`verify_apk.py` / `zipalign -c -P 16` 通过）：
  - debug `66,320,054 B`，SHA-256 `84f34af66ca5d8d0a5fdeb664d8e57ff78a088d13b45cf8905f54ed2bfe3c958`
  - release 未签名 `37,599,799 B`，SHA-256 `1ded25ee0c24f52153636f7848740167d19a163b4221c19a3749553ce66c1ce4`
  - 实机测试副本（debug keystore 仅测试签名，非交付物）`build/perf/phase8-connfix-release-arm64-test-signed.apk`：`37,614,838 B`，SHA-256 `e4dd10d3628830db76488be50e70c63bd0fa91d1b0df83138a1e34e501c9151e`
- **真机（Redmi K90 PM / HyperOS OS4.0 / Android 17）**：
  - 受限状态（省电策略=智能限制）：PRE-FLIGHT 立即出现后台保活警告；按钮打开系统 `PowerDetailActivity`；点「无限制」→ `MILLET_NO_RESTRICT_APP` 包含 `com.motioncontroller`；返回应用后警告自动消失；DIAGNOSTICS 显示已无限制。
  - 受限策略复现：后台息屏约 80 s → `GreezeManager FZ uid=10126`；解冻后 `进程停顿` 日志 + `APP 断开 ... Connection reset by peer`；`service destroy`。
  - 回前台自动恢复：打开应用 → `中继启动/就绪/APP 地址`、`isForeground=true`、本地服务通过、9998 恢复监听；不再需要手动重试服务。
  - 无限制策略下 80 s 息屏后台（Fake APP 经 `adb forward` 保持连接）：`PolicyMaker ... reason=NO_RESTRICT_APP`，无 `FZ`；PID 保持 `17072`；无 `进程停顿`、无 `APP 断开`；Fake APP 进程存活、连接未断；返回后服务与通知正常。
  - 设备最终保留「省电策略=无限制」（HyperOS 同时把包加入 `MILLET_NO_RESTRICT_APP` 与 user deviceidle whitelist；`RUN_ANY_IN_BACKGROUND` 仍为 default，说明真正生效的是 MIUI 无限制）。动画缩放 1、`screen_off_timeout=120000`、`mStayOn=false` 已恢复；`adb forward` 移除、Fake APP 停止。

## 5. 仍存在的边界 / 用户须知

- **必须让省电策略保持「无限制」**：应用只能检测并提供入口，不能替用户写入系统设置。若用户手动改回「智能限制」或卸载重装后系统重置策略，冻结/断连可能再次出现；应用会再次显示警告。
- **DG-LAB APP 在 socket 断开后不会自动重连**（APP 行为，Phase 3 已记录）；即使 MotionController 未被冻结，断线后仍需在 DG-LAB APP 里手动「连接服务器/重新连接」。现在冻结问题解决后，正常后台/息屏不应再触发该断线。
- 真实 DG-LAB APP 在设置无限制后的长时间后台/息屏稳定性，本次用 Fake APP 验证进程不冻结/连接保持；真实 APP 侧仍建议用户按自身场景再确认（真实 APP + 真实 BLE 的物理停止确认仍不可得，`DEVICE UNVERIFIED`）。
- 进程停顿监控只能作为诊断证据（解冻后才写日志）；无法在冻结期间执行看门狗/租约。若冻结确实发生，安全依赖 APP/BLE 链路或设备侧行为，不能把手机软件当作唯一物理安全措施。
- 本次未做模拟器回归（改动在真机完成主要验证；模拟器 R8 验证见 Phase 8 报告 §7）。`t=0` 波形实验、真实 BLE 断连/物理停止、生产签名仍按原状态未验证。
