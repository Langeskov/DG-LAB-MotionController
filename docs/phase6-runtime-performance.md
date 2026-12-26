# Phase 6 — 运行时性能收口（Runtime Performance Refinement）

> 状态：**Phase 6 已完成并停止在当前阶段**，不进入下一阶段、不自动 commit/push。
> 工作区保留 Phase 5.1 的全部未提交改动；Phase 6 在其上增量修改。
> 基线见 [phase6-performance-baseline.md](phase6-performance-baseline.md)。本文所有"实测"均为当前工作区真实运行结果；
> 未测量的项目明确标为 **NOT MEASURED**，没有用理论或伪造数字代替。
>
> **后续状态（2026-12-26 Phase 7 后）**：本文性能数字/构建数字（322 单测、debug 63.08 MiB / `fcd7ea8f…`）属于 **Phase 6 时点**；之后完成三分类模型更新、Phase 7 旧接口/死文案清理（旧 `logLines` 兼容已删除，`logSink` 默认 no-op）、版本 1.7.0/261226 与完整 R8。当前 **323 tests / 48 suites**；最终 debug **66,122,882 bytes** SHA-256 `a3593fc6…67f69a`、未签名 release **37,566,951 bytes**（完整 R8）SHA-256 `e72c6b9e…7390a89e`；Phase 7 的 R8 release 模拟器验证见 [phase7-release-hardening.md](phase7-release-hardening.md)。`Redmi K90 PM` 真机、arm64、真实触摸/GC 仍 **NOT MEASURED**。

---

## 1. 最终结论摘要

1. **Stage 6.1 日志解耦完成**：Service 日志与 V4/中继协议日志统一进入**唯一 120 行环**，按真实发生顺序交错；
   `append` O(1) 只标脏，250ms 批量发布到独立的 `Service.logs`（不再进入 `UiState`）；诊断 UI 仅在 ENGINEERING/DIAGNOSTICS 消费者读取。
   `V4Link(logSink=...)` 生产直写；停止阶段日志在 collector 取消后也不丢；`notification posted` 等高频回声只进 logcat。
   诊断页实测 `LOG BUFFER 120 lines`、`RECENT EVENTS (40/120)`，同一 `reqId` 不再重复/错位成多批（旧基线缺陷已消除）。
2. **Stage 6.2 滑杆持久化去抖完成**：`MappingPersistDebouncer`（250ms 单 pending 尾沿 + generation 守卫 + 写时最新完整快照）。
   连续编辑只更新内存/UiState 并 schedule；滑杆抬手、离散按钮、STOP、E-STOP（安全动作完成后）、引擎重启前、onDestroy、MainActivity onStop 强制同步 flush；
   同时修复 Wave 到期自动关闭在锁外回写旧 `UiState.wave` 的竞态。
   8s 连续滑杆实测：ENGINEERING 手动偏移 **251→1 次 JSON/磁盘写入（-99.6%）**；Wave 频率 **66→6（-90.9%）**；
   OPERATION 手动偏移 18→16（adb 稀疏事件，降幅小）；Wave 深度 10→10（事件间隔已 >250ms，每个窗口各自落盘；flush 未重复写）。
3. **Stage 6.3 状态切片完成**：`OperationSlices` 生成 10 个只读快照；OPERATION 根与各面板不再互相传整份 `UiState`；
   MainActivity 用 `remember` 的稳定 `OperationActions` 回调集合。Compose 编译器报告确认 **9 个面板全部 `restartable skippable`**，
   面板快照/回调参数为 `stable`；`OperationScreen` 根仍因 `state: UiState` 为 `unstable`（Level 1 设计，根会重组，但子面板可按快照跳过）。
   全量 **322 单测全绿**、arm64-only debug APK **63.08 MiB**、模拟器 after 场景 A/B/E/C/D 与关键功能回归完成（见 §6）。
4. **Stage 6.4 历史缓冲 250→160 完成**：只改 `SlidingWindowBuffer.DEFAULT_HISTORY_FRAMES=160`、相关注释与网格不变量（新增"至少覆盖滚动历史 9 帧"校验）；
   `HistoryCapacityDifferentialTest` 与**仅存在于测试内的 250 帧参考**逐位比较：全部场景 **0 ULP**（`Double.doubleToRawLongBits` 严格相等），
   覆盖 T=149…1000、golden_features(260)、golden_gnss_dropout(300)、golden_real_session 两段 270+282、StreamingResampler 断段、固定 seed 随机多段。
5. **Stage 6.5 判断：不实施 FeatureExtractor workspace scratch 复用**。JVM 微基准（OpenJDK 25，真实 golden 552×10，transform only）实测
   n=250→160：分配 **91,784→59,152 B/op（-35.6%）**，min **0.200→0.094 ms**、p50 **0.231→0.158 ms**、mean 0.332→0.141 ms；
   但无 Android allocation/GC/Perfetto 证据，1Hz 推理下每窗仅约 0.1–0.3ms JVM 耗时、约 59KB 分配，收益很小且引入可变 workspace/线程所有权/ONNX 别名风险，
   按"只有 Profile 证据充分且收益明显才做"的要求**不做**；保留纯 `transform(raw)` 与 6.4 的容量收益。
6. **Stage 6.6 验证完成范围**：单元测试、arm64-only debug 构建、模拟器 x86_64 after 场景性能采集、STOP、E-STOP（含 APP 断连时复位被阻断 + 重连后 RESET→恢复→STANDBY）、
   诊断日志顺序/去重/行数、滑杆落盘最终值回归均通过。
   **Redmi K90 PM 真机本轮未连接：所有真机数据/流畅度/GC/内存结论 NOT MEASURED。**
   Phase 5.1 的锁屏通知按钮/Tile/语言切换/Intent 一次性/备份排除未在 Phase 6 重新逐项做 UI 回归（JVM 测试继续通过，相关代码除日志/诊断签名外未改）。

---

## 2. 环境与测量口径（务必与真机区分）

与基线相同：`Pixel_10_Pro_XL` 模拟器（`sdk_gphone64_x86_64`），Android 17 / API 37，x86_64 4 vCPU，2GB RAM，headless `-gpu swiftshader_indirect`，**debug 构建**。
Fake DG-LAB APP 经 `adb forward tcp:9998 tcp:9998` 本地连接；**无真实 BLE/真实设备输出**；模拟器静态传感器约 1Hz 推理。
**没有任何物理设备在线（Redmi K90 PM 未连接）→ 真机数据全部 NOT MEASURED。**

- **基线 APK**：`build/perf/baseline-x86_64-debug.apk`（SHA-256 `70A608…71D21D`）；持久化计数用 `baseline-probe-x86_64-debug.apk`（`A8D9A8…3C6C9`，临时 `PerfProbe` 探针）。
- **Phase 6 后验证 APK（x86_64 模拟器用，含临时但 A/B/E/D 中未执行的 PerfProbe）**：`build/perf/after-probe-x86_64-debug.apk`（SHA-256 `91F276B21C5DAF61AD9B5EC0A4861B8F6A475A6BA7B6EC0416DFEF5D91579018`）。
  **临时探针已从生产源码移除**；after A/B/E/D 的 raw logcat 中 `PerfProbe=0`，仅 after C 计数使用探针。最终交付 APK 不含探针（见 §7）。
- CPU：`/proc/<pid>/stat` utime+stime / 时长，`avg_one_core_percent` 为单核百分比（4 vCPU 模拟器上 100% = 一个核）。
- 内存：`dumpsys meminfo` App Summary；帧：`dumpsys gfxinfo`（软件 GPU，帧时间仅同环境参考，不能外推真机）。
- 日志：`logcat -v threadtime` 按 tag 统计（`ML` / `Map` / `V4` / `Svc` / `QsTile`）；`ML inference Nms` 是**整段推理**（特征 + scaler + ORT 等），不是 FeatureExtractor 单独耗时。
- 每场景单次运行；模拟器运行间 CPU/内存/帧噪声明显（见下表解释），不做统计显著性声明。

---

## 3. 实施内容

### 3.1 Stage 6.1 — 日志与 UiState 解耦、批量发布

**新增**
- `service/ControllerLogBuffer.kt`（纯 JVM）：唯一 `ArrayDeque<String>` 环（capacity=120，旧→新），`append` O(1) 只入环 + dirty；
  `snapshot()` 同步最新完整日志；`flushIfDue(nowMs)` 250ms 窗口批量发布到 `StateFlow<List<String>> published`；`flushNow()` 强制发布；`clear()`。
  无新行/未到窗口不复制 List、不发射；发布在锁外进行。
- 测试 `ControllerLogBufferTest` 10 个：容量 120/顺序/无重复、交错、250ms 批量、旧合并 bug 回归、snapshot 即时可读、flushNow 不改变节拍、
  时钟倒退、clear、空行/capacity=1、并发追加；`V4LogSinkTest` 1 个（真实 V4Link+假 APP：逐行 sink、生产路径不再填充 `logLines`、stop 后仍收到"中继已停止"）。

**修改**
- `dglab/V4Controller.kt`：构造新增可选 `logSink: ((String) -> Unit)? = null`；生产注入时每行格式化 `HH:mm:ss.SSS message` 后只调 sink，不再复制 200 行快照/发射 `_logLines`；
  **默认 null 保留旧行为**（供所有既有 `V4*` JVM 测试/兼容调用）。`log()` 中 sink 调用 `runCatching` 防护；`RelayLog.i` logcat 输出与文本不变。
- `dglab/V4Link.kt` / `DglabLinkApi.kt`：透传 `logSink`；注释说明 `logLines` 为兼容/测试路径。
- `service/ControllerService.kt`：
  - 新增 `logBuffer = ControllerLogBuffer()`、`val logs: StateFlow<List<String>>`、`currentLogs()`（同步快照，复制/导出用）；
  - `onCreate` 启动 250ms `logFlushJob`；`createEngine` 使用 `V4Link(logSink = logBuffer::append)`；`launchEngineJobs` 删除 `link.logLines.collect`；删除 `serviceLogs/logLock/pushExternalLogs/snapshotLogs`；
  - `log()` 只 `Log.i` + `logBuffer.append`，**不再 `_uiState.update`**；`UiState.logs` 删除；
  - `onDestroy`：停止引擎收尾 → 取消 `logFlushJob` → 取消 scope/落盘配置 → `logBuffer.flushNow()`（保留最后停止阶段日志）→ `ControllerStateHub.reset()`；
  - `refreshNotification` 的 `notification posted: $signature` 仅 `Log.i`（logcat 保留）**不进展示环**；`! notification refresh failed…` 仍进环。
- `MainActivity.kt`：`uiLogs` 独立 `mutableStateOf`，与 `uiState` 在同一个 `collectJob` 内两路收集；`EngineeringScreen(logs=uiLogs)`；复制用 `service?.currentLogs() ?: uiLogs` 取最新 120 行；导出 `DiagnosticsText.build(uiState, appVersion, latestLogs)`。
- `EngineeringScreen.kt` / `EngineeringDiagnosticsTab.kt`：接收独立 `logs`；`recentEvents = logs.takeLast(40).reversed()`；`errorEvents = remember(logs){ logs.filter(::isErrorLine) }`；行数/标题用 `logs`。
  （错误过滤/最近事件/导出条数保持一致；`errors` 仍是全部缓冲过滤，`reportLines` 仍含完整报告行数。）
- `ui/model/DiagnosticsText.kt`：`build(state, appVersion, logs: List<String> = emptyList(), nowMs = ...)`，`[RECENT LOGS]` 用 `logs.takeLast(80)`、顺序不变。
- 测试更新：`DiagnosticsAndConnectionModelTest` 改传 logs + 新增顺序/最新80条测试；`QuickControlModelTest` 移除 `UiState(logs=...)` 噪声字段（其余噪声字段保留）。

**不变量**：所有原有重要日志（急停/复位/ARMED/DISARMED/看门狗/连接/协议 requests/responses/丢弃/错误/波形等）的调用时机、文本与顺序保留；
仅 `notification posted` 回显改为 logcat-only，普通 `Log.i` 仍每条输出。

### 3.2 Stage 6.2 — 映射/波形持久化 250ms 尾沿去抖 + 强制 flush

**新增**
- `service/MappingPersistDebouncer.kt`（纯 JVM）：`onChanged()` 重置 250ms 单 pending 定时器（generation++、取消旧 timer）；
  `onDue(g)` 仅 g==generation 且 pending 时写 `snapshot()`（最新完整 `MappingSnapshot`）；`flush()` 取消定时器、若无 dirty 返回 false、否则同步写最新快照并清 pending；
  回调 lock 内执行，保证写盘不乱序。`hasPending` 供测试/诊断。固定锁顺序：debouncer.lock → mapperLock（短）→ persistLock。
- 测试 `MappingPersistDebouncerTest` 8 个：12 次连续变更仅尾沿 1 次、旧 generation 无效、flush 立即写最新并取消旧定时器、无 dirty 不重复写、
  写时取最新快照、多字段合并 + JSON 往返、Wave 到期/新启用交错、flush 与定时器竞态只写一次。

**修改 `ControllerService`**
- 新增 `MAPPING_PERSIST_DEBOUNCE_MS = 250L`、`mappingPersistDebouncer`（timer = `scope.launch { delay(250); onDue() }`；snapshot 在 `mapperLock` 内取 `MappingSnapshot(mapper.config, mapper.manualOffset, waveEngine.config)`；write 进 `persistMappingSnapshot`）。
- `setManualOffset`：锁内更新并返回一次 `manualOffset`；更新 UiState；`scheduleMappingPersist()`（不直接写盘）。
- `updateMappingConfig`：锁内更新；UiState；原有 `mapping updated` 日志；schedule。
- `setWaveConfig`：`waveEngine.setConfig(safe)` 与 `_uiState.update { copy(wave = applied) }` 放进**同一 `mapperLock` 临界区**，与 controlLoop 到期自动关闭线性化；日志使用实际生效配置；schedule。
- controlLoop 到期自动关闭：在同一 `mapperLock` 内 `setConfig(disabled)` 并发布 `wave=disabled/waveActive=false/waveGain=1/waveRemainingSec=0`（不再锁外覆盖并发用户设置）；锁外 `log("wave: duration reached → auto disabled")` + `scheduleMappingPersist()`（写时快照含最新完整配置）。
- `persistMappingSnapshot`：单锁串行 `MappingJson.encode + prefs.edit().putString(...).apply()`；失败保持 `! mapping_json persist failed: ...` 日志；schema 不变。
- `flushMappingPersistence(): Boolean`：同步、best-effort；在 **startEngine 的 restoreMappingState 之前**、**stopEngine 入口（含早退）**、**disarm 早退与安全动作/通知之后**、**emergencyStop 早退与安全动作/通知之后**、**onDestroy 取消 scope 后** 调用；
  删除旧 `persistMappingState()` 直接调用点 4 处。
- `onDestroy` 顺序：`destroyed=true; log("service destroy")` → `stopEngineAwait()` → 取消 `logFlushJob` → `scope.cancel()` → `flushMappingPersistence()` → `logBuffer.flushNow()` → `ControllerStateHub.reset()` → 引擎线程清理 → `super.onDestroy()`。
  **不依赖已取消的 scope**；急停/停止路径中 flush 位于 `link.emergencyStop()/resetAllIntensities()/persistEstopLatch/通知` 之后，不阻塞/延误安全命令。

**UI 接线（不改 `McSlider` 组件；其本来支持 `onValueChangeFinished`）**
- `OperationScreen` 新增 `onMappingEditFinished: () -> Unit = {}`：手动偏移滑杆 `onValueChangeFinished`；偏移旁 `0` 按钮先 `onManualOffset(0f)` 再 finished；
  `WavePanel` 新增 `onEditFinished`：频率/深度滑杆 `onValueChangeFinished`；开关/形状/持续时间选择后调用；`MainActivity` 传 `{ service?.flushMappingPersistence() }`。
- `EngineeringScreen` / `EngineeringOutputTab` 新增 `onMappingEditFinished`：手动偏移滑杆 finished；classBase 5 条滑杆、safetyMax 滑杆在 `onApplyMapping(...)` 之后调用 finished；`MainActivity` 同传。
- `MainActivity.onStop` 先 `service?.flushMappingPersistence()`（系统手势/辅助功能跳过 finished 时兜底）。
- 映射/安全算法、公式、`MappingJson` schema、E-STOP 拒绝逻辑均未改。

### 3.3 Stage 6.3 — OPERATION 快照切片与稳定回调

**新增**
- `ui/model/OperationSlices.kt`（纯 JVM）：`OperationTopSnapshot`, `OperationAlertsSnapshot`, `SpeedGaugeSnapshot`, `MotionModeSnapshot`, `ControlAuthoritySnapshot`,
  `OutputProfilePanelSnapshot`（保留原始 Float `manualOffsetValue`/`manualLimit`，不用 rounded Int 代替滑杆与 remember key）, `StartStopSnapshot`（`primaryBlocker` + 仅多阻塞时 `extraBlockersText`，不传 List）,
  `WavePanelSnapshot`, `ReadinessSnapshot`（用 `pipeline.scalerValid` 而非顶层），`EmergencyStopSnapshot`；`OperationSlices` 提供对应派生函数，复用 `ControlModel/SpeedModel/MotionDisplayModel/OutputModel`。
- 测试 `OperationSlicesTest` 10 个：字段映射、无关高频/诊断噪声不改任何快照、target/offset/GPS/manual/EMERGENCY/语言/阻断聚合/阈值边界、原始 Float 保留、pipeline scaler 与顶层 scaler 区分、非 null prediction 内容变化不改阻断快照等。

**修改**
- `ui/operation/OperationScreen.kt`：保留对外签名（仍接收 `state: UiState` 与回调）；顶层一次 `ControlModel.derive` + `OperationSlices` 派生 10 个快照；9 个面板改为只接收各自快照/必要回调；
  `OutputProfilePanel` 用 `remember(snapshot.manualOffsetValue)` 与 `valueRange = -snapshot.manualLimit..snapshot.manualLimit`；`StartStopPanel` 用 `snapshot.primaryBlocker`/`extraBlockersText`；`ReadinessPanel` 用 `snapshot.pipelineScalerValid`；所有布局/文案/颜色/展开状态/动画/Crossfade/rememberSaveable 保持。
- `ui/operation/WavePanel.kt`：签名改 `snapshot: WavePanelSnapshot`；只读取 wave/active/estopLatched/armed/gain/base/target/remaining；视觉与展开逻辑不变。
- `MainActivity.kt`：新增 `OperationActions` + `remember { OperationActions(...) }`，回调调用时读取当前 `service`/`currentStrings()`，避免每次 UiState 更新创建新 lambda；传给 OperationScreen 各回调。
- 未做 Level 2（`State<UiState>` + 各 Host `derivedStateOf`）：当前编译器已验证子面板 skippable；根仍接收 `unstable UiState` 的重组保留为后续可选优化，不在 Phase 6 进一步扩散改动面。
- 未改 `McColors`/主题/背景渐变/布局尺寸；减少动态效果逻辑不变。

**Compose 编译器验证（临时在 app/build.gradle.kts 加 `composeCompiler` reports，生成后已还原 gradle 配置；报告副本在 `build/perf/after-compose-composables.txt`）**
- 9 个面板均 `restartable skippable` 且快照/回调参数 `stable`：
  `TopStatusBar`, `SpeedGaugePanel`, `MotionModePanel`, `ControlAuthorityPanel`, `OutputProfilePanel`, `ReadinessPanel`, `StartStopPanel`, `EmergencyStopBar`, `WavePanel`。
- `OperationScreen`：`restartable skippable`，回调参数（onArm/onDisarm/onEmergencyStop/onTakeManualControl/onSelectManualClass/onReturnToAuto/onManualOffset/onWaveConfig/onMappingEditFinished/onOpenEngineering）均 `stable`；但 `state: UiState` 为 `unstable`（根级仍会重组）。这是 Level 1 已知边界，不伪称"根不再重组"。
- **实际 Compose 重组次数 / UiState 发射次数**：没有 Android Profiler/Layout Inspector 计数 → **NOT MEASURED**；编译器静态 skippability 是"子面板可跳过"的证据，不等价于运行时实测次数。

### 3.4 Stage 6.4 — 历史缓冲 250→160（最小精确解）

**语义推导（与只读审计一致）**：模型窗口 = 最近 150 行；rolling(10) 首行需窗口前 9 帧 → 共 159 行；150/50/159 对 10 帧频域网格，historyFrames 必须为 10 的倍数 →
最小合法 **160**。旧 250 的前 90 帧不会被模型窗口使用；T=150/200/≥250 时新旧模型末 150 行的绝对位置与 DFT 窗对齐一致。

**生产改动**
- `ml/WindowBuffer.kt`：`DEFAULT_HISTORY_FRAMES = 160`；注释更新（最小精确解/对齐依据）；`requireGridCompatible` 新增 `historyFrames >= windowSize + FeatureExtractor.DEFAULT_ROLLING_WINDOW - 1` 校验
  （拒绝 150：网格对齐但缺前 9 行滚动历史；159/155 同时违反网格/下限；160 通过；其它满足条件的对齐配置如 200/40/300 仍通过）。
- `ml/MotionPipeline.kt`：仅注释更新（150/50/160）；`WINDOW_SIZE=150`、`STRIDE=50`、网格/断段/特征/Scaler/ONNX 全部未动。
- 未改 FeatureExtractor 任何公式/常量/数据顺序、未改 golden、未改 stride、未加 lookahead、未改 bufferedFrames 对外显示（仍封顶150，仅 `bufferedRawFrames` 容量由 250→160）。

**测试**
- 新增 `ml/HistoryCapacityDifferentialTest.kt` 6 个（旧 250 参考只存在于测试内 `SlidingWindowBuffer(150,50,250)`；生产默认 160）：
  1) 默认常量 + 网格不变量 + T=200 保留160；2) 合成数据 T=149/150/199/200/249/250/251/300/400/1000（逐产窗时刻/旧[150,200,250…] vs 新[150,160…]/逐位）；3) golden_features260 + golden_gnss_dropout300；4) golden_real_session 两段 270+282（不跨段）；5) 固定 seed 随机 12 段多边界；6) `SegmentWindowFeeder(StreamingResampler)` 三段 [260,40,260] 断段。
  每个产窗断言：totalFrames 序列相同、旧行数 min(T,250)、新行数 min(T,160)、进入模型末 150 原始帧逐位相同、`FeatureExtractor.transform` 末 150×24 特征用 `Double.doubleToRawLongBits` **严格相等（0 ULP）**；任何不等即失败，未放宽容差。
- 更新现有测试：`WindowBufferTest`（160、T=200 保留 841..1000 等）、`WindowGridInvariantTest`（160 + 159/155/150 拒绝）、`SegmentWindowFeederTest`（[150,160,160,160,160,160]；400 帧后 bufferedRawFrames=160、末窗首帧 241）、`StreamingReplayTest`（产窗时刻仍 150/200/250、行数 150/160/160、Spectral 对齐 51+51+51=153 不变）。
- **结果：所有差分 0 ULP 通过；322 全量测试通过。** 未出现需回退 250 的情况。

### 3.5 Stage 6.5 — FeatureExtractor / ONNX Profile 与决策

**JVM 微基准（临时探针测试，跑完已删除；结果文件 `build/perf/feature_extractor_jvm_profile.txt`）**
- 环境：OpenJDK 25.0.4 HotSpot（桌面 JVM，**不是 Android ART**）；输入 golden_real_session `features.raw` 552×10 的末 n 行；只调用 `FeatureExtractor.transform(rows)`（不含 scaler/ONNX/日志）；每 n warmup 40 次、测量 80 次；分配来自 `com.sun.management.ThreadMXBean.getThreadAllocatedBytes`。

| 送入行数 n | min ms | mean ms | p50 ms | max ms | 分配 B/op |
|---:|---:|---:|---:|---:|---:|
| 250（旧） | 0.200 | 0.332 | 0.231 | 4.865 | 91,784 |
| 200 | 0.140 | 0.155 | 0.144 | 0.373 | 73,632 |
| **160（新默认）** | **0.094** | **0.141** | **0.158** | 0.203 | **59,152** |
| 150（理论下限，缺9帧历史） | 0.083 | 0.093 | 0.086 | 0.274 | 55,536 |

- n=250→160：分配 **-32,632 B/op（-35.55%）**；min -53.0%、p50 -31.6%、mean -57.5%（JVM 调度抖动明显，max 4.865ms 是离群值；只报观察值，不做显著性/真机外推）。
- 静态估算：每窗 transform 行数 250→160；DFT 计算窗 16→7，内层操作约 81,600→35,700（-56%）；实测分配降幅 35.6% 与其量级一致。
- **Android 端**：`ML inference Nms` 整段平均约 2.6–3.2ms（after A/D/E），并无 FeatureExtractor 单独耗时/RT allocation/GC 次数 → **NOT MEASURED**。
- **决策：不实施 scratch/workspace 复用。** 理由：JVM 上 transform 仅约 0.1–0.3ms（推理整段约 2.6ms 量级），流水线约 1Hz 一窗，单窗 59KB 分配 ≈ 59KB/s；scratch 最多再省一部分 transform 耗时/分配，却引入可变 workspace 的所有权/线程安全/ONNX 输入别名风险并破坏 `transform(raw)` 纯函数；缺乏 Android Profile/GC 证据证明收益明显。保留当前纯函数与 6.4 的容量/计算量下降。**ONNX 推理优化、跳过首窗、复用 output/probs 均未实施。**

---

## 4. 性能对照（基线 vs Phase 6 后；同模拟器 x86_64/debug/软件 GPU，单次运行）

> 下表所有基线数据来自 `docs/phase6-performance-baseline.md`；after 数据来自 `build/perf/after_*.json` 与 raw。真机全部 NOT MEASURED。

### 4.1 场景 A/B/E/D 总表

| 指标 | A 待机 前→后 | B 日志密集 前→后 | E DIAGNOSTICS 前→后 | D 连续运行 前→后 |
|---|---|---|---|---|
| 时长 | 30.17→30.19s | 60.17→60.20s | 30.18→30.18s | 60.18→60.18s |
| CPU 秒 | 1.83→1.92 | 11.09→**9.53** | 7.13→7.38 | 5.82→5.73 |
| 平均占单核 | 6.07%→6.36%（+4.8%） | 18.43%→**15.83%（-14.1%）** | 23.62%→24.45%（+3.5%） | 9.67%→9.52%（-1.6%） |
| TOTAL PSS 后测 KB | 112,081→116,483 | 97,297→113,973 | 106,205→126,394 | 117,668→127,504 |
| Java Heap 后测 KB | 12,268→16,788 | 13,440→13,072 | 12,236→18,260 | 12,900→16,080 |
| Native Heap 后测 KB | 23,764→23,772 | 23,948→24,136 | 27,976→27,724 | 25,344→28,740 |
| ML inference 次数 | 31→31 | 61→61 | 31→31 | 61→61 |
| ML 平均/最大 ms | 2.65/4→3.10/4 | 6.15/52→**2.85/4** | 3.71/12→3.19/11 | 2.67/7→2.62/4 |
| V4 行数 | 0→0 | 866→858（≈14.4→14.3 行/s） | 449→441（≈14.9→14.6 行/s） | 2→0 |
| Svc 行数 | 0→0 | 0→0 | 0→0 | 3→0 |
| 应用日志行 | 62→62 | 988→980 | 511→503 | 127→122 |
| gfx 帧数 | 0→0 | 215→215 | 152→139 | 19→0（窗口事件不同，见下） |
| Janky 帧 | 0→0 | 215/100%→215/100% | 148/97.37%→137/98.56% | 9/47.37%→0/0 |
| 帧 p50 / p90 / p95 / p99 ms | 无帧 N/A | 34/46/53/85 → **24/34/34/34** | 34/48/57/101 → 34/48/48/117 | 46/93/97/97 → 无帧 N/A |

**逐场景解读（诚实口径）**
- **A 待机**：CPU 6.07→6.36%、ML 2.65→3.10ms、PSS +4.4MB；无可见帧；在模拟器单次运行噪声范围内，**待机无收益也无明显回退**。
- **B 日志密集（14.4 行/s）**：CPU 占单核 **18.43→15.83%（-14.1%）**；整段推理平均 **6.15→2.85ms**、最大 52→4ms；帧数相同 215，但帧耗时 p50 **34→24ms**、p90 46→34、p95 53→34、p99 85→34（软件 GPU 上明显更轻）；janky 比例仍 100%（swiftshader 下阈值严格，且单次运行）。与 6.1 去掉"每条日志触发 UiState/整页状态更新"一致，**但这是多因素单次实测，不等价于因果定量归因**。
- **E DIAGNOSTICS**：CPU 23.62→24.45%（+3.5%，**无改善**）、帧 152→139、janky 97.37→98.56%、p50/p90 不变、p99 101→117；ML 3.71→3.19ms。诊断页在 10Hz 日志压力下仍需持续重绘日志列表，批量发布只是把日志更新与 `UiState` 解耦，并未降低该页渲染成本；**不宣称 E 有 CPU/帧收益**。结构性收益是其他页面不再被日志更新驱动，以及重复合并 bug 消失（见 §6）。
- **D 连续运行**：CPU 9.67→9.52%、ML 2.67→2.62ms，与基线基本持平（稳态无额外收益/回退）。帧数 19→0 **不可直接比较**：基线 D 采集窗口包含 2 条 V4/3 条 Svc/2 次 notification posted（启动/通知过渡重绘），after D 采集窗口内为 0 条此类日志；after 稳态下折叠的 Wave 摘要不显示实时 gain，无可见文本变化→无新绘制帧。不对 D 的帧/流畅度做前后优劣结论。
- **内存口径**：after 的 PSS/Java Heap 后测在 A/B/E/D 均高于基线（PSS 高 4.4–20.2MB）；原因未隔离（进程历史、GC 时机、安装/清数据后的堆保留差异、单次采样噪声；分配减少也可能让 GC 更晚发生而堆保留更高）。**Phase 6 不宣称内存优化收益，也没有观察到 OOM/内存异常增长**（均 <130MB PSS）。需要真机/更多轮次/GC 指标才能下结论（NOT MEASURED）。
- **GC 次数 / 每场景 Android 分配量 / UiState 发射次数 / Compose 实际重组次数**：**NOT MEASURED**。

### 4.2 Scenario C：8s 连续拖动计数（基线 vs after；同 x86_64 模拟器、同一 `adb input swipe` 方式）

| 滑杆 | 基线 setter 调用 | after setter 调用 | 基线 persist | after persist | after flush 调用 | 写入降幅（基线→after） | 备注 |
|---|---:|---:|---:|---:|---:|---:|---|
| OPERATION 手动偏移（±40, steps=39） | 18 | 17 | 18 | **16** | 1 | **-11.1%**（按各自事件：1.00→0.94 次/事件） | adb 事件间隔约 0.47s > 250ms，多数事件各自成窗；末端 flush 合并最后待写；最终值 `30.0` 落盘 |
| Wave 频率（0.1–1.5Hz, steps=13） | 66 | 67 | 66 | **6** | 1 | **-90.9%** | 高密度连续编辑被 250ms 窗口 + 抬手 flush 合并；最终 `frequencyHz=1.2` 落盘 |
| Wave 深度（0–100%, steps=19） | 10 | 10 | 10 | **10** | 1 | **0%**（10→10） | adb 事件间隔约 0.8s > 250ms，每次变更合法独立落盘；抬手 flush 无重复写（persist 仍 10）；最终 `depthPercent=10` 落盘 |
| ENGINEERING 手动偏移（±40, steps=0 连续） | 251 | 236 | 251 | **1** | 1 | **-99.6%** | 连续拖动全程只写 1 次（抬手强制 flush）；最终 `manualOffset=-19.697021` 落盘（完整 config/wave 保留） |

- `persistMappingSnapshot` 探针数 = 实际 JSON 编码 + SharedPreferences `apply()` 次数；基线中 `persistMappingState` 与 setter 一一对应。
  第一次 OPERATION 拖动的 after setter 17（基线 18）说明 adb 每次注入事件数略有差异，因此除绝对次数外也列"写入/事件"。
- after `flushMappingPersistence` 探针为入口调用次数（包括手势结束与 onStop 等可能的 no-op flush）；例如 Wave 深度 persist=10 而 flush=1：说明最后 flush 时已无 dirty，**不重复写**。
- 最终持久化验证：OPERATION 偏移/深度拖动后 `mapping_json` 为 `manualOffset=30.0, wave={enabled:true,sine,1.2Hz,10%,0s}, config=完整默认+safetyMax60`；ENGINEERING 拖动后 `manualOffset=-19.697021` 且其它字段完整。
- **说明**：adb `input swipe` 在模拟器上产生的 `onValueChange` 事件密度有限且各滑杆不同；真实手指触摸事件密度、真实 ART/存储性能、进程被杀/断电时最后 250ms 数据是否保留（未 flush 窗口）**NOT MEASURED**。设计上通过手势结束/STOP/E-STOP/onStop/onDestroy 的同步 flush 覆盖正常退出；强杀进程无法保证未落盘的 250ms 窗口，与所有防抖方案一致。

---

## 5. 功能回归（Android 模拟器，实际运行）

环境：Pixel_10_Pro_XL x86_64 / Android 17 / debug x86_64 验证包（after-probe；A/B/E/D 无探针执行）。清空应用数据从默认状态开始（新 targetId `00f8fdf0`，PID 7240）。

1. **完整运行流程**：PRE-FLIGHT →（Fake APP 连接）→ OPERATION → 滑动/波形配置 → START（RUNNING）→ STOP（STANDBY）→ START → E-STOP → 紧急模式 → RESET → RECOVERY → OPERATION（STANDBY，E-STOP RECOVERY 警告，未自动 START）全部通过；无 crash/ANR。
2. **日志正确性（Stage 6.1 核心验收）**：Scenario E after（10Hz slots.patch 压力下）UI 实测：
   - `LOG BUFFER 120 lines`，`RECENT EVENTS (40/120)`；
   - 最近事件按新→旧，每个 `reqId` 只出现一次于其 4 行组（`→ APP device.op reqId=N ...` / `← t=resp reqId=N` / `device.op 响应 reqId=N` / `← t=ev ev=slots.patch`），未再出现基线的重复批次与错位；
   - 复位后诊断仍正常：Service 关键日志 `ARMED` / `DISARMED` / `EMERGENCY STOP（latch persisted…）` / `急停下发…` / `急停锁存…` 与 V4 协议日志按实际时间顺序交错；
   - `notification posted: ...` 高频回显在 logcat 中存在，但不在诊断显示缓冲中（UI dump 验证）；`REPORT READY: 127 lines`（80 条最近日志 + 47 行报告头）与预期一致。
3. **E-STOP / Recovery**：
   - 运行中触发：进入全屏紧急模式；四节点实测 `COMMAND ISSUED` / `FRAMES QUEUED` / `APP ACK: ACKED` / `DEVICE: UNVERIFIED`；日志含 `EMERGENCY STOP（latch persisted; output zero + clear; device confirmation unavailable）`、A/B 归零 + clear；
   - Fake APP 断开后点击复位：显示 `RESET BLOCKED: DG-LAB APP is not connected…`（安全收紧保持锁存）；
   - Fake APP 重连后 RESET → 二次确认 → 约 1.1s 完成 → OPERATION + `E-STOP RECOVERY` banner；`STANDBY`、`START CONTROL` 可见（未自动启动）；`motion_controller_safety.xml` 中 `estop_latched=false`；logcat `E-STOP RESET COMPLETE…` 与通知 `STANDBY…INACTIVE`。
4. **STOP**：RUNNING 点 `STOP CONTROL` → STANDBY；logcat `DISARMED`，通知 `STOPPING…`→`STANDBY…`；无异常。
5. **滑杆/存储**：见 §4.2；拖动后最终值正确落盘，完整 config/wave 未丢字段；Wave 到期自动关闭/并发新启用由 JVM 去抖测试覆盖（模拟器未单独等待 duration 到期）。
6. **未在 Phase 6 重新逐项执行的 Phase 5.1 行为**（代码未改/或仅签名适配；JVM 既有测试全部通过，但本轮不做虚假 UI 通过声明）：
   锁屏 PIN 上的通知 STOP/E-STOP 动作、Quick Settings Tile 添加/点击矩阵/签名去重、语言切换通知即时刷新、快捷 Intent 一次性消费/旋转恢复、云备份/设备迁移排除 XML 的真机验证。
   其中 `res/xml/backup_rules.xml`、`data_extraction_rules.xml`、`QuickControlTileService` 等文件仍是工作区 Phase 5.1 改动，**Phase 6 未改动其业务逻辑**；`UiStrings`/`QuickControlModel` 无 Phase 6 改动（仅测试移除 `UiState.logs` 字段引用）。
7. **真机 Redmi K90 PM**：无物理设备连接 → **NOT MEASURED**（安装/arm64 运行/真实 BLE/锁屏/Tile/备份/流畅度/GC 全部待真机复测）。

---

## 6. 测试、构建与产物

### 6.1 JVM 单元测试

- 命令：`.\gradlew.bat :app:testDebugUnitTest`（JAVA_HOME = Android Studio jbr）。
- **最终结果：322 tests，0 failures/errors，48 suites**（`app/build/test-results/testDebugUnitTest/*.xml` 真实统计）。
- 基线 286 → Phase 6 新增 **36**：
  - `service.ControllerLogBufferTest` 10
  - `dglab.V4LogSinkTest` 1
  - `service.MappingPersistDebouncerTest` 8
  - `ui.model.OperationSlicesTest` 10
  - `ml.HistoryCapacityDifferentialTest` 6
  - `DiagnosticsAndConnectionModelTest` +1（原3→4）
- 既有测试改动：`WindowBufferTest`/`WindowGridInvariantTest`/`SegmentWindowFeederTest`/`StreamingReplayTest` 按 160 更新（预期产窗时刻 150/200/250…不变，仅缓冲行数 250→160 及末帧范围）；`QuickControlModelTest` 移除 `UiState.logs` 噪声；诊断测试改新 `build(... logs ...)` 签名。
- 历史 Phase 5.1 的 286 全绿记录保留在 `docs/lockscreen-quick-control.md` / AGENTS；当前数字以 322 为准。

### 6.2 构建产物

- `.\gradlew.bat :app:assembleDebug`（与全量测试同一次执行）：**BUILD SUCCESSFUL**。
- 最终交付包：`app/build/outputs/apk/debug/app-debug.apk`
  - 大小 **66,140,299 bytes = 63.08 MiB**（Phase 5.1 基线 63.56 MiB，约为 -0.48 MiB；不含 x86_64 临时库）
  - SHA-256 **`fcd7ea8f098c13d4af953b30c0dc49ea4707a093ceb0d5068895007fcf18496f`**
  - ABI 校验（zip 内容）：仅 `lib/arm64-v8a/`（`libonnxruntime.so`, `libonnxruntime4j_jni.so`, `libandroidx.graphics.path.so`）；**无 x86/x86_64 lib**。
  - `app/build.gradle.kts` 已还原为 `abiFilters += listOf("arm64-v8a")`；无临时 Compose 报告配置、无临时 PerfProbe、无临时 JVM probe 测试文件。
- 模拟器 after 验证用 `after-probe-x86_64-debug.apk`（SHA-256 `91F276…9018`）为临时双 ABI 构建，**不是交付包**。
- 未执行 commit / push / reset / checkout；工作区保持 Phase 5.1 + Phase 6 改动叠加。

### 6.3 本阶段新增/修改文件（Phase 6 部分）

**新增（生产）**
- `app/src/main/java/com/motioncontroller/service/ControllerLogBuffer.kt`
- `app/src/main/java/com/motioncontroller/service/MappingPersistDebouncer.kt`
- `app/src/main/java/com/motioncontroller/ui/model/OperationSlices.kt`

**新增（测试）**
- `app/src/test/java/com/motioncontroller/service/ControllerLogBufferTest.kt`
- `app/src/test/java/com/motioncontroller/dglab/V4LogSinkTest.kt`
- `app/src/test/java/com/motioncontroller/service/MappingPersistDebouncerTest.kt`
- `app/src/test/java/com/motioncontroller/ui/model/OperationSlicesTest.kt`
- `app/src/test/java/com/motioncontroller/ml/HistoryCapacityDifferentialTest.kt`

**修改（生产）**
- `app/src/main/java/com/motioncontroller/service/ControllerService.kt`（日志环/sink、去抖/flush、Wave 锁内发布）
- `app/src/main/java/com/motioncontroller/service/UiState.kt`（移除 `logs`）
- `app/src/main/java/com/motioncontroller/dglab/V4Controller.kt` / `V4Link.kt` / `DglabLinkApi.kt`（可选 logSink/兼容说明）
- `app/src/main/java/com/motioncontroller/MainActivity.kt`（独立 uiLogs 收集、复制/导出最新快照、OperationActions、onStop flush、诊断/工程回调）
- `app/src/main/java/com/motioncontroller/ui/model/DiagnosticsText.kt`（logs 参数）
- `app/src/main/java/com/motioncontroller/ui/engineering/EngineeringScreen.kt` / `EngineeringDiagnosticsTab.kt` / `EngineeringOutputTab.kt`
- `app/src/main/java/com/motioncontroller/ui/operation/OperationScreen.kt` / `WavePanel.kt`（切片 + finished 回调）
- `app/src/main/java/com/motioncontroller/ml/WindowBuffer.kt`（160 + 最小历史校验 + 注释）/ `MotionPipeline.kt`（注释）
- `README.md`（测试/APK/Phase 6 状态）

**修改（测试）**
- `app/src/test/java/com/motioncontroller/ui/model/DiagnosticsAndConnectionModelTest.kt`
- `app/src/test/java/com/motioncontroller/ui/model/QuickControlModelTest.kt`
- `app/src/test/java/com/motioncontroller/ml/WindowBufferTest.kt`
- `app/src/test/java/com/motioncontroller/ml/WindowGridInvariantTest.kt`
- `app/src/test/java/com/motioncontroller/ml/SegmentWindowFeederTest.kt`
- `app/src/test/java/com/motioncontroller/ml/StreamingReplayTest.kt`

**新增文档**
- `docs/phase6-performance-baseline.md`
- `docs/phase6-runtime-performance.md`（本文）

> 工作区还有 Phase 5.1 的既有未提交改动（如 `QuickControlModel.kt`、`NotificationRefreshPolicy.kt`、`LockScreenReadinessModel.kt`、`LockScreenQuickControlPanel.kt`、`QuickControlTileService.kt`、i18n、backup XML、`docs/lockscreen-quick-control.md`、对应测试等）；它们不是 Phase 6 新增/修改，请勿在提交时混淆。
> 测量脚本/原始产物位于 gitignored `build/perf/`（`perf_collect.py`, `fake_dglab.py`, `ui_text.py`, baseline/after `*.json`, `raw/`, `feature_extractor_jvm_profile.txt`, `after-compose-composables.txt`），不提交。

---

## 7. 约束保持核对（Phase 6 未破坏项）

| 约束 | 核对 |
|---|---|
| 运动识别 50Hz、24 维、150 帧、stride 50、GNSS、REST | 未改采集/重采样/特征公式/模型/scaler/REST 判定；6.4 只改历史缓冲容量 250→160 且严格 0 ULP 差分通过；150/50 不变；golden 未改；`FeatureExtractor` 未改 |
| ONNX / Scaler | 未改模型文件、Scaler、ORT 初始化/EP/warm-up/缓存；6.5 不做 scratch/别名改造 |
| 映射与安全（classBase/manualOffset/safetyMax/slew/EMA/看门狗/START-STOP/E-STOP 顺序） | 公式/常量/状态机/E-STOP 安全命令顺序未变；去抖仅在安全动作后同步 flush；锁存先于配置写盘；E-STOP 模拟器实测 |
| V4 协议 / tick / OutboxWriter / ACK / 急停回执 | 协议帧/队列/tick/回执逻辑未改；V4Controller 只改 `log()` 输出去向（默认旧路径兼容），`sink` 异常被吞不影响协议；V4Link 默认兼容；既有 V4 测试全过 |
| Phase 5.1 锁屏通知 / Tile / 安全 prefs / 备份排除 / Intent / 节流 trailing / 渲染签名去重 / Recovery | 业务代码未改（仅日志收集/诊断签名适配/测试字段调整）；286 中 Phase5.1 的 18 个测试与全部原测试通过；Recovery/E-STOP 实机模拟器回归通过；锁屏/Tile/语言/Intent/备份本轮未逐项 UI 复测（见 §5.6） |
| 无 UI 重设计、无新功能、无依赖替换/升级、未增权限/新服务 | 是；仅内部性能实现与测量脚本（不提交）；`README` 仅状态/数字更新 |
| 不自动 commit/push；不 reset/checkout/清理工作区 | 是；停止在 Phase 6 |

---

## 8. 未测 / 未实施 / 已知限制与后续建议（不在本轮执行）

### 8.1 NOT MEASURED（必须如实告知项目负责人）
- **Redmi K90 PM 真机 / arm64 / 真实 ART / 真实屏幕**全部性能与流畅度数据（无设备连接）。
- Release/R8 构建性能、真实存储延迟、真实 BLE/DG-LAB APP 行为（本轮仅 Fake APP + debug 模拟器）。
- Android 每窗分配量、GC 次数/暂停、FeatureExtractor/ORT 单独计时、UiState 发射次数、Compose 运行时重组计数、Tile/通知 IPC 次数。
- after C 的每拖动内存变化；真实手指触摸事件密度下的去抖合并率；强杀进程最后 250ms 配置是否落盘（仅正常退出路径有 flush）。
- 锁屏（PIN）上的通知 STOP/E-STOP/Tile/语言/Intent 一次性/备份排除/多轮旋转的 Phase 6 复测（仅 JVM 测试继续覆盖）。

### 8.2 未实施项及原因
- **Stage 6.5 workspace scratch 复用**：无 Android Profile 证据、1Hz 窗口收益小（JVM transform 约 0.1–0.3ms/窗）、风险/收益不划算 → 不实施。ONNX 推理优化/跳过首窗/输出复用同样未做。
- **Level 2 Compose 状态分区（`State<UiState>` + derivedStateOf）**：Level 1 已使所有子面板可跳过；根因 `state: UiState` 仍 unstable 属已知边界，进一步改造会扩大风险面，留待真机 Profile 证明需要时再评估。
- **诊断页自身渲染优化**：E 实测无 CPU/帧收益；日志列表 10Hz 压力下仍持续重绘；若后续要优化需专门做列表虚拟化/节流渲染（本轮不做 UI 重设计）。
- **真机验证**：受外部设备缺失阻塞；需项目负责人安排真机（Redmi K90 PM）补测后再决定下一阶段（不自动进入 Phase 7）。

### 8.3 已知边界/观察
- PSS/Java Heap 后测在 after 高于基线（单次运行、进程历史/GC 时机未隔离）；不宣称内存收益；无 OOM/异常增长（<130MB PSS）。
- B 模拟器场景 janky 仍 100%（软件 GPU）；帧耗时 p50/p90/p95/p99 明显下降，但单次运行/同环境才可比较。
- D 前后帧数不可直接比较（采集窗口内 V4/Svc/notification 事件数不同：基线 2/3/2，after 0/0/0）；D 的 CPU/ML 基本持平。
- 诊断日志中 Service 行沿用既有 `System.currentTimeMillis() % 100000` 前缀（V4 行 `HH:mm:ss.SSS`），未改变既有文本格式（保持兼容/测试；仅合并到唯一时间顺序环）。
- 250ms 窗口内未落盘的数据在强杀/断电时可能丢失最后一批；正常手势结束/STOP/E-STOP/onStop/onDestroy 均有同步 flush。
- Compose 编译器报告与 JVM 微基准为临时生成（构建脚本/探针已还原/删除），结果保留在 `build/perf/`（gitignored）；如需长期保留可另存报告，但不应提交构建产物。

---

## 9. 最终状态

- 阶段：**Phase 6 完成，停止在当前阶段，等待项目负责人决定下一步**；未开始 Phase 7，未自动 commit/push。
- 全量测试：**322 / 322 通过**；最终 APK：arm64-only debug **63.08 MiB**（SHA-256 `fcd7ea8f…18496f`）。
- 真机 Redmi K90 PM 数据仍为 **NOT MEASURED**；所有模拟器/软件 GPU/JVM 数据已标注环境，不外推真机。
