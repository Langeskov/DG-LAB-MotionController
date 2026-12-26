# Phase 6 — Stage 6.0 运行时性能基线（2026-12-26）

> 状态：**修改前基线**（Phase 5.1 未提交工作区，286 JVM 单测基线）。
> 本文件记录 Phase 6 代码改动**之前**可实际测得的数据与明确无法测量的项目。
> 所有数据均来自当前工作区真实运行；没有用代码阅读或理论估算伪造"实测"数字。

---

## 1. 测试环境（必须与真机数据区分）

| 项 | 值 |
|---|---|
| 物理设备 | **未连接**（`adb devices` 初始为空）；Redmi K90 PM 真机数据 **NOT MEASURED** |
| 模拟器 AVD | `Pixel_10_Pro_XL`（Google Play x86_64 image） |
| 模拟器 product / model | `sdk_gphone64_x86_64` / `sdk_gphone64_x86_64` |
| CPU / ABI | x86_64 虚拟 CPU，`hw.cpu.ncore=4`；**不是**真机 arm64（Redmi K90 PM / 骁龙） |
| RAM | 2048 MB（AVD `hw.ramSize`） |
| Android | **17 / API 37**（`ro.build.version.release=17`, `ro.build.version.sdk=37`） |
| GPU / window | headless `-no-window -gpu swiftshader_indirect`（软件渲染，帧耗时/掉帧仅可做同环境相对比较，不可外推真机） |
| 构建类型 | **debug**，临时在 `app/build.gradle.kts` 的 `abiFilters` 追加 `x86_64` 的模拟器验证包（验证后已撤回，交付构建仍 arm64-only）。**不是 release/R8 包**。 |
| 基线 APK 指纹 | `build/perf/baseline-x86_64-debug.apk` SHA-256 `70A60876971A792FD1FC3F6E44D313B9CDFCAEA0EE9F0ED35C5C2FD12171D21D` |
| 持久化探针 APK | `build/perf/baseline-probe-x86_64-debug.apk` SHA-256 `A8D9A8CCE3B1BED052E25E1885290FDBAA16615C57E884F39EB72C837FD3C6C9`（仅 Scenario C 计数用；生产代码临时加 `Log.d("PerfProbe", ...)`，测完已移除，未进入后续实现） |
| 测试输入 | Fake DG-LAB APP（`build/perf/fake_dglab.py`，临时脚本，经 `adb forward tcp:9998 tcp:9998` 连本地中继）；**无真实 BLE、无真实 Coyote 输出**；传感器为模拟器静态虚拟传感器（MotionPipeline 仍约 1Hz 产生真实推理） |
| 时间 | 2026-12-26 15:07–15:20 左右（模拟器时钟 UTC-8，见 logcat 07:xx） |

> **重要限制**：没有物理设备在线，因此本基线不是 Redmi K90 PM 数据；模拟器为 x86_64 + 软件 GPU + debug 包。
> 表中 `NOT MEASURED` 项没有被估算数字替代。真机复测仍是 Phase 6 结束前未闭环的外部依赖。

---

## 2. 测量方法

- **CPU**：`adb shell cat /proc/<pid>/stat` 的 `utime+stime`（`CLK_TCK=100`）前后差 / 场景实际时长；
  表中 `avg_one_core_percent` 为"占单核百分比"（4 vCPU 模拟器上 100% 即一个核满载，不是设备总 CPU 百分比）。
- **内存**：`adb shell dumpsys meminfo com.motioncontroller` 的 `App Summary`（TOTAL PSS / TOTAL RSS / Java Heap / Native Heap，单位 KB）。
- **帧**：`adb shell dumpsys gfxinfo com.motioncontroller`，场景前 `reset`，场景后读取 `Total frames rendered` / `Janky frames` / 分位数（软件 GPU 环境下抖动明显）。
- **应用日志**：`adb logcat -c` 后采集 `-v threadtime`，按 tag 统计 `V4` / `Svc` / `Map` / `ML` / `QsTile` / `PerfProbe`；
  `ML` 行的 `inference Nms`（由 `MotionPipeline` 现有日志输出）是**整段推理 try 块**（特征 + scaler + finite gate + ORT + energy/log 准备），
  **不是 FeatureExtractor 单独耗时**，也不是 ONNX Runtime 单独耗时。
- **滑杆计数**：Scenario C 用持久化探针 APK 的 `PerfProbe` 日志：在 `setManualOffset` / `setWaveConfig` / `updateMappingConfig` /
  `persistMappingState` 入口各打一条 `Log.d`；清空 logcat → `adb shell input swipe` 连续拖动 8s → 统计各 tag 行数。
  **计数为真实服务调用次数；JSON 编码与 SharedPreferences `apply()` 在基线实现中与 `persistMappingState` 一一对应**。
- 原始输出（`build/perf/raw/*.txt`、`build/perf/baseline_*.json`）为临时测量产物（`build/` 不提交）。

---

## 3. 场景与实测结果

### 3.1 Scenario A：OPERATION 待机（30.17 s）

状态：Fake APP 已连接（1 client + device ready），进入 OPERATION，未 START；模拟器静态传感器 → 约 1Hz 推理。

| 指标 | 实测值 |
|---|---|
| CPU 时间 / 占单核平均 | 1.83 s（utime 117 + stime 66 ticks）/ **6.07%** |
| 内存（前→后） | TOTAL PSS 114,019 → **112,081 KB**；RSS 250,916 → 249,184 KB；Java Heap 14,440 → **12,268 KB**；Native Heap 23,580 → 23,764 KB |
| 应用日志行数 | 62（ML 31 + Map 31；V4 0、Svc 0） |
| ML inference | 31 次 / 30s；平均 **2.65 ms**，最大 4 ms（`inference Nms` 整段口径） |
| gfxinfo | **Total frames rendered 0**；Janky 0；无新帧（待机无可见状态变化，软件渲染器也不需绘制） |
| 通知刷新 | `notification posted` 0 次（无状态切换） |
| UiState 直接发射频率 | **NOT MEASURED**（未在生产代码加计数器；按代码每次推理/映射状态更新会 `_uiState.update`，但无可靠实测次数） |
| Compose 实际重组次数 | **NOT MEASURED**（无 Layout Inspector/重组计数工具；gfx 帧=0 只能说明无绘制帧，不等价于“无重组”） |

### 3.2 Scenario B：日志密集状态（60.17 s）

状态：OPERATION 待机可见；Fake APP 在已连接基础上以 **10 Hz** 发送合法 `slots.patch`（正常协议事件，报告A通道 10/20 交替，控制器目标 0 → 产生零位修正 `device.op` 往返），持续 60s。

| 指标 | 实测值 |
|---|---|
| 日志量 | **V4 866 行 / 60s ≈ 14.4 行/s**；ML 61、Map 61；应用相关总行 **988**；logcat 总行 4,450 |
| CPU 时间 / 占单核平均 | 11.09 s（utime 513 + stime 596）/ **18.43%**（对比 Scenario A 的 6.07%） |
| 内存（前→后） | TOTAL PSS 113,255 → **97,297 KB**；RSS 250,628 → 227,296 KB；Java Heap 12,948 → **13,440 KB**；Native 23,944 → 23,948 KB（PSS 波动含 GC/系统回收，不可只看单点） |
| gfxinfo | **215 帧 / 60s**；Janky **215（100%）**；p50 **34 ms** / p90 **46 ms** / p95 **53 ms** / p99 **85 ms**（swiftshader 软件 GPU） |
| ML inference | 61 次；平均 **6.15 ms**（高于待机 2.65ms，受系统负载影响），最大 **52 ms**；含 10/8/24/12… 多次 >10ms |
| 通知刷新 | 0 次 `notification posted` |
| 每行日志 → 展示路径（代码事实，非额外测量） | 基线每条 V4 日志：`V4Controller.log()` 复制 200 行快照 + 发射 `_logLines`；Service collector 将累计快照与 `serviceLogs`（120）再次合并复制并 `_uiState.update(logs=...)`；每次更新新 `UiState` → MainActivity `uiState` → OPERATION 根重组 + 4 个派生模型 + 各面板。即 **日志条数≈UiState 发射/根重组的触发次数**；未单独仪器化计数 |
| 诊断显示缺陷（实测观察） | 打开 DIAGNOSTICS 后的 UI dump（07:10:42）出现大量**重复行**（同一 `reqId`/帧多次出现、顺序错乱）；`LOG BUFFER 120 lines` 在协议密集时被重复项占满。对应静态审计中 `pushExternalLogs` 把累计快照再次拼接的历史问题 |

### 3.3 Scenario C：连续拖动滑杆（每次 8s，探针计数）

基线中这些路径每次 `onValueChange` 直接调用 `persistMappingState()`（构造快照→`MappingJson.encode`→`SharedPreferences.edit().putString().apply()`）。
8 秒连续 `adb shell input swipe`，各组计数如下：

| 滑杆入口 | 时长 | Service setter 调用 | `persistMappingState` 调用 | JSON 编码 / SharedPreferences apply | 结束后的最终值 |
|---|---:|---:|---:|---:|---|
| OPERATION → OUTPUT PROFILE → MANUAL OFFSET（±40, steps=39） | 8 s | `setManualOffset` **18** | **18** | **18 / 18** | `manualOffset=30.0`（本次拖动右移；mapping_json 验证） |
| ENGINEERING → OUTPUT → MANUAL OFFSET（±40, **steps=0** 连续） | 8 s | `setManualOffset` **251** | **251** | **251 / 251** | 后续经其他拖动覆盖（最终 mapping_json `manualOffset=-19.729218`） |
| OPERATION → INTENSITY ENVELOPE → FREQUENCY（0.1–1.5Hz, steps=13） | 8 s | `setWaveConfig` **66** | **66** | **66 / 66** | `frequencyHz=1.2`（后续保持） |
| OPERATION → INTENSITY ENVELOPE → DEPTH（0–100%, steps=19） | 8 s | `setWaveConfig` **10** | **10** | **10 / 10** | `depthPercent=10`（后续保持） |

- 8s 内最高 **251 次**持久化（ENGINEERING 连续 offset，约 **31 次/s**）；每次都是完整 JSON 编码 + SharedPreferences `apply()`。
- 同一场景的 `adb input swipe` 在不同滑杆上的事件采样数不同（18/251/66/10），所以表内按每个滑杆自己的调用次数比较，而非把不同滑杆绝对值互相比较。
- `classBase[0..4]` / `safetyMax` 已在 `onValueChangeFinished` 才调用 `onApplyMapping`（一次手势 1 次持久化）；但仍是手势结束即同步编码写盘，无 250ms 合并（本次未单列探针计数，代码审查确认）。
- 内存变化 per drag：**NOT MEASURED**（未在每次 8s 拖动前后单独采样 meminfo）。

### 3.4 Scenario D：连续运行（60.18 s）

状态：OPERATION 已 START（RUNNING / armed=true）；Fake APP 连接；本地 SINE 包络开启（此时配置为 `frequencyHz=1.2`、`depthPercent=10`、`durationSec=0`）；静态虚拟传感器使推理稳定 1Hz、目标输出保持 0（无真实设备输出）。测试环境为持久化探针版但本轮未改滑杆（日志中 `PerfProbe=0`）。

| 指标 | 实测值 |
|---|---|
| CPU 时间 / 占单核平均 | 5.82 s（utime 336 + stime 246）/ **9.67%** |
| 内存（前→后） | TOTAL PSS 118,302 → **117,668 KB**；RSS 253,480 → 253,324 KB；Java Heap 13,844 → **12,900 KB**；Native 25,456 → 25,344 KB |
| ML inference | 61 次 / 60s；平均 **2.67 ms**，最大 **7 ms** |
| 日志 | V4 2、Svc 3、ML 61、Map 61；`notification posted` 2 次（arm 过渡附近） |
| gfxinfo | **19 帧 / 60s**；Janky 9（47.37%）；p50 46 ms / p90 93 / p95 97 / p99 97 ms |
| FeatureExtractor 单独耗时 | **NOT MEASURED**（现有 `inference Nms` 是整段口径，未拆分特征/ORT） |
| 每有效窗口分配量 / GC 次数 | **NOT MEASURED**（未抓 Android allocation/JFR；无可靠 GC 计数） |
| 控制循环/通知/Tile | 按现有代码：控制 tick 100ms；通知 1s 节流；Tile 有监听才更新；本场景无可靠独立计数，**NOT MEASURED**（通知日志 2 次为实际 logcat 计数） |

### 3.5 Scenario E：ENGINEERING → DIAGNOSTICS 观察日志（30.18 s）

状态：ENGINEERING → DIAGNOSTICS 打开并滚动到 RECENT EVENTS；Fake APP 10Hz `slots.patch` 日志密集输入持续。

| 指标 | 实测值 |
|---|---|
| 日志量 | V4 **449 行 / 30s ≈ 14.9 行/s**；ML 31、Map 31；应用相关总行 **511** |
| CPU 时间 / 占单核平均 | 7.13 s（utime 409 + stime 304）/ **23.62%** |
| 内存（前→后） | TOTAL PSS 108,939 → **106,205 KB**；RSS 240,756 → 238,164 KB；Java Heap 15,596 → **12,236 KB**；Native 27,420 → 27,976 KB |
| gfxinfo | **152 帧 / 30s**；Janky **148（97.37%）**；p50 34 ms / p90 48 / p95 57 / p99 101 ms |
| ML inference | 31 次；平均 3.71 ms，最大 12 ms |
| 观察 | 诊断页能连续显示新日志（功能正常）；但基线因整份 `UiState` 更新 + 重复合并，每来一行 V4 日志都会驱动整页状态更新/渲染；UI dump 实测出现重复行/顺序错乱（同 §3.2） |

---

## 4. 基线汇总（修改前）

| 指标 | 修改前基线（模拟器 x86_64 / debug / swiftshader） |
|---|---|
| 日志引起的 UiState 更新 | **NOT MEASURED 直接计数**；代码路径上**每条日志一次** `_uiState.update`（≈14.4 次/s@Scenario B） |
| 日志发布频率 | 每行即发（V4 866 行/60s ≈14.4 行/s；无批量）；诊断页重复项占满 120 环 |
| OPERATION 页面状态派生次数 | **NOT MEASURED**（无重组计数工具；每次 UiState 发射会重新 `ControlModel/SpeedModel/MotionDisplay/OutputModel` 派生） |
| 滑杆拖动期间 JSON 编码次数 | 8s 拖动：OPERATION offset 18；ENGINEERING offset 251；Wave freq 66；Wave depth 10（= `persistMappingState` 次数） |
| 滑杆拖动期间 SharedPreferences 写入次数 | 同上：18 / 251 / 66 / 10 次 `apply()`（每次手工验证探针 `Log.d` 计数） |
| 主要场景 CPU（占单核平均） | A 6.07%；B 18.43%；D 9.67%；E 23.62% |
| 内存占用（TOTAL PSS 后测） | A 112,081 KB；B 97,297 KB；D 117,668 KB；E 106,205 KB |
| GC 次数 | **NOT MEASURED**（Android GC 次数/分配未采集） |
| FeatureExtractor 分配量 | **NOT MEASURED**（仅静态估算 ~90 KiB/窗@250，非实测；JVM 测量见最终报告） |
| 单次特征计算耗时 | **NOT MEASURED**（`inference Nms` 为整段：A 2.65ms / B 6.15ms / D 2.67ms / E 3.71ms 平均值，不能当特征耗时） |
| ONNX 推理耗时 | **NOT MEASURED 单独拆分**；仅整段 `inference Nms` 见上 |
| 缓存容量 | `SlidingWindowBuffer` 历史 **250 行**（稳态每窗处理 250 行 / 16 个 DFT 窗） |
| 真机 Redmi K90 PM / arm64 release | **NOT MEASURED（无设备连接）** |

---

## 5. 初步结论（用于指导后续阶段）

1. **日志密集输入确实带来可观测的成本**：Scenario B（14.4 行/s）相比待机 A CPU 占单核从 6.07% 升到 18.43%，并有 100% janky 帧（软件 GPU，需同环境相对比较）；E 打开诊断观察时 CPU 23.62%、152 帧/30s。日志与 UiState 解耦 + 250ms 批量发布是首要目标（Stage 6.1）。
2. **滑杆直接落盘问题在最连续的 ENGINEERING offset 上最严重**：8s 内 251 次 JSON 编码 + `apply()`（31 次/s）；Wave frequency 66 次/8s。去抖 250ms + `onValueChangeFinished`/STOP/ESTOP/停止/销毁 flush 值得做（Stage 6.2）。
3. **OPERATION 每次 UiState 发射重新派生 4 个模型并把完整 state 传给 8 个面板**：虽然没有重组计数工具不能报"次数"，代码审计确认了依赖面；日志解耦后其余高频状态（推理 1Hz、pipeline status ~5Hz、control tick 10Hz）仍在，状态切片仍有意义（Stage 6.3）。
4. **250→160**：静态索引推导与只读 Python 复刻均显示稳态只使用末 150 行 + 9 行 rolling 历史；160 满足网格且少算 9 个无用 DFT 窗；须用正式 Kotlin 差分测试验证后才能实施（Stage 6.4，另见最终报告）。
5. **FeatureExtractor 分配优化（Stage 6.5）暂不立项**：本次基线没有 Android allocation/GC 或拆分耗时证据；先做 6.4 的 JVM 严格等价与 JVM 微基准，再决定是否值得承担 scratch 复用风险。

---

## 6. 未测 / 未验证清单（诚实记录）

- 真机 Redmi K90 PM（arm64, 真实 CPU/ART/GPU）全部场景：**NOT MEASURED**（物理设备未连接）。
- Android Studio Profiler / Perfetto / 重组计数：**未使用**；无法给 Compose 实际重组次数。
- GC 次数、每次分配字节（Android）：**NOT MEASURED**；无 ART 内部计数。
- FeatureExtractor 独立耗时与 ONNX Runtime 独立耗时：**NOT MEASURED**（仅整段 `inference Nms`）。
- UiState 实际发射次数：**NOT MEASURED 直接计数**（用日志触发路径作代码级依据）。
- 通知/Tile 的实际 IPC 次数：**NOT MEASURED**（仅 logcat `notification posted` 计数）。
- 滑杆拖动期间每场景的内存变化：**NOT MEASURED**。
- 所有数字仅适用于本模拟器/debug/软件 GPU 环境；严禁当作真机性能承诺。
