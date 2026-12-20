# 2026-12-20 第二轮缓存/死代码清理与精简优化评估

> 范围：当前工作区 Phase 5 之后的状态。只做清理、构建验证与只读分析；**未改任何安全/协议/映射/推理特征契约**，未安装真机/模拟器。
> 验证：`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug` → BUILD SUCCESSFUL，**268 tests / 0 failures**，debug APK **62.98 MiB**。
> 额外：`.\gradlew.bat :app:assembleRelease` 构建成功（**未签名、未安装、未跑真机**），`app-release-unsigned.apk` **37.22 MiB**。

---

## 1. 本轮清理结果

### 1.1 缓存

| 项 | 结果 |
|---|---|
| `build/` 13.2MB、`app/build/` 395.5MB、`.gradle/` 3.4MB、`.kotlin/` | 已删除（约 412MB；`app/build` 先因 APK 只读分析占用，后清理完成） |
| 临时 APK 分析副本 | `%TEMP%\MotionController-preclean-app-debug.apk` 用完删除 |
| 全仓 `.pyc/__pycache__/.pytest_cache/.log/.bak` | 无残留；`.gitignore` 规则已覆盖 |
| `Motion-ml/`、`dglab-websocket-server/`、`.idea/`、`docs/` | 未触碰 |

验证重建会重新生成 `app/build/` 与 `.gradle/`（属正常构建产物）；release 构建产物只是验证用，最终工作区保留 debug APK。

### 1.2 删除的死代码/冗余（均全仓 grep 零引用/不可达复核）

- **ControllerService**：`ACTION_START`、`ACTION_STOP` 及 `onStartCommand` 的 ACTION_STOP 分支（服务 `exported=false`，全仓无发送者）、`shutdown()`、`SHUTDOWN_TIMEOUT_MS`、旧兼容方法 `ControllerService.clearEmergencyStop()`（仅 deprecated 日志 + 转发，旧 UI 已走 `requestEmergencyReset()`）。
  - 注意：`DglabLinkApi/V4Link/V4Controller.clearEmergencyStop()` 仍被复位流程/单测使用，保留。
- **UiState / FeatureExtractor / Mapper**：`UiState.canControl`（无读取）、`FeatureExtractor.featureDim`（无读取，用内部 `FEATURE_DIM`）、`MotionIntensityMapper.lastPrediction`（只写不读；`MotionPrediction` 入参仍在用）。
- **UI 模型**：`OutputProfileSnapshot.classLabelCn`；`EmergencySnapshot.intensityTargetA/intensityEstimateA/intensityReportedA`（只构造不读取）；`QuickControlSnapshot.tileSubtitle`（恒等于 `headline`，Tile 改用 `snap.headline`）；`QuickAction.QUICK_ESTOP` 枚举值及 Tile 的不可达分支（通知按钮直接走 `ACTION_QUICK_ESTOP`，不经过 `QuickAction`）。
- **枚举展示标签（只有声明/构造、无读取）**：`MotionClass.labelCn`、`ControlPhase.labelEn`、`ConnectionMode.labelEn/labelCn`、`CheckStatus.labelEn`、`MappingSource.labelEn`。中文展示仍由 `UiStrings` 提供。
- **Phase 4A**：`PulseTaskState.IDLE`（从未使用，实际状态从 RUNNING 开始）。其余 PulseTask/`pulseTasksEnabled=false` 实验层按 AGENTS §3.13 有意保留。
- **工具**：`tools/rest_override_eval.py` 删除未用 `import pandas as pd` 与 `DROP`/`RAW` 常量（ast 语法检查通过）。
- **androidTest 模板**：删除 `app/src/androidTest/.../ExampleInstrumentedTest.kt` 及空的 `androidTest` 目录。
- **清单**：删 `xmlns:tools` 与源码中未使用的 `ACCESS_NETWORK_STATE` 声明；合并清单里该权限仍由 `onnxruntime-android:1.31.1` AAR 引入（实测 `manifest-merger-blame` 指向 ORT），运行时权限集合不变。

### 1.3 依赖精简（真实包体收益）

仓库无 `@Preview`、无 Compose UI 测试；删除：
- `implementation(libs.androidx.compose.ui.tooling.preview)`
- `debugImplementation(libs.androidx.compose.ui.tooling)`、`debugImplementation(libs.androidx.compose.ui.test.manifest)`
- 全部 `androidTestImplementation(...)` 与 `testInstrumentationRunner`
- `gradle/libs.versions.toml` 中对应的 6 个无用 library/2 个 version 条目

效果（同一份代码）：
- debug APK：**66,545 KiB / 64.99 MiB → 62.98 MiB（66,041,747 B），-2.0 MiB / -3.1%**；
- dex：**31.16 MiB（11 个）→ 29.17 MiB**，减少 5 个 `META-INF/*.version` 条目；
- 合并清单不再含 `PreviewActivity` / `ComponentActivity`（debug 仍 `debuggable=true`）。

### 1.4 有意保留（复核仍成立）

- `PulseTask` 全套 + `pulseTasksEnabled=false` + 8 个协议单测（安全实验层，AGENTS §3.13；生产无启用）。
- `ControllerStateHub`（Tile 同进程同步读，32 行，避免 bindService 竞态）。
- `MotionPipeline.clearModelCaches`（预留 native 释放接口）、`ControlModel.canReturnToAuto`（有单测）、`RelayProtocol.CLOSE_IDLE_TIMEOUT`（AGENTS §3.2 协议常量）。
- 根目录 `motion_encoder.onnx` 与 assets 副本哈希相同，但被 3 个 `tools/` 脚本用作默认 `--onnx`；保留（如需去重可改脚本默认路径，属独立小改动）。
- `ControllerService.ACTION_QUICK_STOP/ACTION_QUICK_ESTOP`、通知/Tile 快捷键均仍被使用。
- `res/mipmap-*` 的 10 个 legacy webp（约 33KB）与空模板 backup 规则：未删，作为低优先候选。

---

## 2. 压缩/包体方向（实测 + 评估）

### 2.1 APK 构成实测

| 版本 | 大小 | dex | native libs | assets | resources |
|---|---:|---:|---:|---:|---:|
| 清理前 debug（旧 SHA-256 `60D860…12492`） | 64.99 MiB | 31.16 MiB / 11 dex | 32.75 MiB | 0.49 MiB | 0.50 MiB |
| 本轮精简后 debug | **62.98 MiB** | 29.17 MiB / 11 dex | 32.75 MiB | 0.49 MiB | 0.50 MiB |
| 本轮 `assembleRelease`（未签名） | **37.22 MiB** | **3.79 MiB / 1 dex** | 32.75 MiB | 0.49 MiB | 0.13 MiB |

- 最大单项 `lib/arm64-v8a/libonnxruntime.so` = **32.62 MiB（约 87.6% of release APK）**；`classes.dex` 3.79 MiB；ONNX 模型 612KB。
- 应用自身 DEX 仅约 1.7 MiB；大头是未裁剪的 Compose/Material3/AndroidX/Kotlin 运行时与 ONNX Runtime native。
- Release 的 `optimization.enable=true` + 现有 `packageScope = {androidx.**, kotlin.**, kotlinx.**}` 生效：R8 把 11 个 debug dex 收敛为单 dex 3.79 MiB；离线上限估算 37–41 MiB 与实测 37.22 MiB 一致。
- 合并清单仍有 `extractNativeLibs=false`，release 不含 `debuggable`/`PreviewActivity`。

### 2.2 推荐优先级

| 优先级 | 方向 | 实测/预期收益 | 代价/风险 |
|---|---|---|---|
| **P0（已实测）** | **交付走 release**：保持 R8；建议把 `packageScope` 放宽到默认 `**`（至少补 `com.motioncontroller.**`），补正式签名与必要 keep 规则；本轮的 `assembleRelease` 只是未签名验证包 | 已实测 **64.99→37.22 MiB（-42.7%）**；全范围可能再略小几十 KB～~2 MiB（估算） | release 从未真机验证；必须回归 ORT XNNPACK/CPU、V4 握手、device.op/急停 ACK、锁屏/Tile、进程重建；R8 反射风险点：ORT JNI、Java-WebSocket/SLF4J；**不要用 debug 签名发布** |
| **P0-条件性** | `packaging { jniLibs { useLegacyPackaging = true } }` 压缩 native 库 | 实测库 deflate 可省 **20.44 MiB**（34.34MB→12.90MB）；单独叠加约 **37→17 MiB 量级** | 首次安装/启动需解压 ~34MB `.so`，安装后占用增加；需测冷启动/升级；若走 App Bundle 由渠道压缩则收益降低。**与 R8 独立，必须单独度量** |
| P1 | iOS/其他暂不；保持 `abiFilters arm64-v8a` | 已避免 ~101MB 其它 ABI | 不要加 x86 进交付（模拟器验证用临时构建且已撤回） |
| P2 | 换更小 ORT（mobile/LiteRT/裁剪）或降版本 | 理论省 15–25MB native | 需算子/精度/延迟/XNNPACK 回退全量验证，当前无缓存、风险高；**本轮不做** |
| P2 | 删 legacy mipmap webp / 细致资源裁剪 | ≤0.04 MiB | 收益极小；不值得动资源匹配 |
| **不做** | 删 `libandroidx.graphics.path.so`(10KB)、`noCompress` ONNX、缩 i18n、`META-INF` 乱排除 | 省 <0.3MiB 或负收益 | 可能破坏 Compose/资源/合规/中英切换 |

> Release 构建验证命令：`.\gradlew.bat :app:assembleRelease`；产物为 `app/build/outputs/apk/release/app-release-unsigned.apk`，不属于可发布包。

---

## 3. 运行优化方向（未在本轮实施，建议按优先级）

1. **P1｜日志与 UiState 解耦/批量化**（当前最大结构性放大点）
   - 现状：每条日志触发 `V4Controller.log()` 复制 200 行 + `_logLines` 发射，Service `pushExternalLogs`/`log()` 再复制合并并 `_uiState.update`；`UiState` 是整页单状态，`MainActivity` 把整份 state 传给 `OperationScreen` 的 8 个面板 → 一行协议日志可引发多次列表拷贝 + 整页重组。armed 调功/波形时协议日志峰值约 10 行/s，`notification posted` 日志（最多 1/s）也写入 UiState 并额外触发一次发射。
   - 方向：日志拆独立 `StateFlow` 或 250ms 批量 flush（保留 120/200 环、保留工程页诊断与 logcat）；`notification posted` 改走 `Log.i` 不进 UiState；不要减少安全/诊断日志。
   - 验证：诊断页日志顺序/容量不变；`dumpsys gfxinfo`/Perfetto 前后对比。
2. **P1｜滑杆持久化去抖**：`OperationScreen` 手动偏移（≤40 步）、`EngineeringOutputTab` 连续 `steps=0` 偏移、`WavePanel` 频率/深度滑杆每次 `onValueChange` 都走 `persistMappingState()`（JSON 编码 + `SharedPreferences.apply`），连续拖动可达几十次/s。改为内存立即更新、200–300ms 去抖落盘 + `onValueChangeFinished`/STOP/onDestroy/急停强制 flush；保留 `MappingJson` 校验回退语义。
3. **P1｜Compose 状态切片**：`OperationScreen` 每次 state 变化整页重新 derive `ControlModel/SpeedModel/MotionDisplay/OutputModel`，8 个面板都接收整份 `state`。按面板只传所需字段/稳定 lambda，或把派生包进 `derivedStateOf`；`Brush.verticalGradient` 两端同色可简化纯色并 remember。需 UI 回归。
4. **P1｜历史帧 250 → 160（精确等价）**：`SlidingWindowBuffer`/`MotionPipeline` 当前保存 250 行，只取最后 150 行；滚动需 9 行历史，FFT 窗口与末 150 行对齐需 `150+10=160`，且 `160%10==0`、`≥150` 满足网格不变量。预估每窗处理帧 -36%、DFT 窗 16→7、DFT 点 81,600→35,700（-56%）；Python 逐行端口随机输入稳态 max abs diff=0.0。**必须过全部 golden/真实会话/断段单测与 `tools/validate_e2e.py` 后才可合入**；不改 24 维公式/窗 150/stride 50/网格。
5. **P2｜通知/Tile 去重**：`refreshNotification` 在 1s 节流命中前已做 `LanguagePreferences.read` + derive + 签名字符串；`QuickControlTileService.publish` 每次 `UiState` 发射无条件 `updateTile()`（日志/年龄也触发系统 IPC）。可先用廉价 key 短路、Tile 按 render key 去重、语言缓存；**必须保留** force 立即发、同签名去重、节流 trailing 补发、`requestListening`、channel `_v2` DEFAULT+静默。
6. **P2｜FeatureExtractor/分配**：现为朴素 DFT + lazy 三角表；推理仅 1Hz、ORT 2–20ms 主导，不是瓶颈。可做 real-FFT/只算末尾窗口（必须 golden 数值校验）；`featureExtractor.transform` 每窗约 80–100KB 分配，250→160 自然下降，可选 scratch 复用；“%.4f”日志格式化可加 `Log.isLoggable` 守卫。
7. **P2｜看门狗暂停态/空闲循环**：暂停期间每 100ms 重复 `mapper.reset()`+两次零目标 setTarget（`setTargetIntensity` 每次 `publishLocked` 分配）可微调，但属安全核心且收益小；`setTargetIntensity` 不能简单 early return（estimate 发布依赖它）。**无真机 profile 前不建议动**。
8. **不要做**：改 `PREDICTION_STALE_MS`/零目标/急停帧优先级/ACK 状态机、V4 tick/opInterval/MAX_STEP/握手头、24 维特征公式与 scaler/REST/EMA/slew、GNSS 2s 策略、锁屏 channel/可见性/动作矩阵；不要为了省 0.1–0.5MB 大改资源或删诊断。

---

## 4. 锁屏快捷控制：已验证基线、缺口与扩展路线

### 4.1 已有基线（Phase 5，模拟器 Android 17 验证；真机待复测）
- 通知 `VISIBILITY_PUBLIC` 三行状态（连接/APP+设备、运行/强度/急停、自动/人工+类别+暂停），STOP/E-STOP 动作按钮（`PendingIntent.getService` → `disarm()/emergencyStop()`），内容点击进 OPERATION（受 `enterOperation` 门禁）。
- Quick Settings Tile：状态 + 锁屏运行中 STOP / 解锁进 OPERATION / 锁屏空闲或急停 NONE；E-STOP 只在带标签通知按钮（不在易误触的 Tile 单击）。
- `ControllerStateHub` 同进程共享 UiState；`QuickControlModel` 纯派生；channel `controller_channel_v2`（DEFAULT + 静音/无振动）+ 1s 节流签名去重 + trailing 补发；安全契约成立（锁屏不启动/不复位/不调强度/不拉起引擎）。

### 4.2 代码可证的体验/一致性缺口（本轮未修）
- **G1** `ControlPhase.FAULT` 被 `QuickControlModel.derive` 的 `!serviceUp` 先判吞掉 → 通知显示“服务未运行”而非故障；失败分支写 `engineError` 后未刷新通知。
- **G2** armed + `recognitionPaused` 时仍显示 `RUNNING · INTENSITY 0`（锁屏/息屏看门狗暂停是最常见场景）；应独立显示 `PAUSED · OUTPUT 0` 类标题。
- **G3** 急停复位 FAILED 无法从锁屏区分（`estopResetPhase==FAILED` 不参与派生），仅显示 LATCHED。
- **G4** “INTENSITY n” 是控制侧下发值，不是设备/APP 实测值；建议改 `OUTPUT/CMD` 或分开标注 APP 上报值。
- **G5** 展开通知 `bigText` 重复 title 行（截图 04 可见）；只放 connectionLine + detailLine。
- **G6** STANDBY 下模型类别变化不调 `refreshNotification`（只在 wasPaused 时 force 刷新），第三行可能长期 PENDING/旧类别。
- **G7** 语言切换不刷新已发布通知；签名不含语言/动作标签；channel 名/描述硬编码中文。
- **G8** `EXTRA_OPEN_OPERATION` 一次性 Intent 未消费（未 `removeExtra`/`setIntent`），冷启动后旋转/重建可能重放跳 OPERATION。
- **G9** 通知内容 Intent 缺 `FLAG_ACTIVITY_NEW_TASK`（Tile 已有），冷启动可靠性待真机确认。
- **G10** 快捷 action 在 Service 已销毁时触发会新建实例，`handleQuickAction` 忽略后未 `stopSelf`；可能残留短暂后台 Service。
- **G11** 已待机/锁存时点 STOP 仍闪 STOPPING/重复零帧日志。
- **G12** `allowBackup=true` + 空备份规则会把 `estop_latched` 随 Auto Backup 迁移（旧备份恢复可能清锁存）；建议独立 safety prefs 并排除备份。
- **G13** 服务销毁后 Hub reset 显示“服务未运行”，持久锁存在锁屏不可见；重启设备后需手动开 App 恢复服务（无 BOOT_COMPLETED）。
- **G14** Tile 每次 UiState 发射无条件 `updateTile()` 且重读语言 prefs；`runCatching` 静默吞错。
- **G15** trailing 通知补发固定 `delay(1000)` 而非剩余窗口，最坏延迟近 2s。
- **G17/G18/G19** 测试缺 FAULT/PAUSED/RESET FAILED/通知策略/Tile 去重；App 内无锁屏快捷说明/权限与渠道健康检查/添加 Tile 引导（`POST_NOTIFICATIONS` 被拒或 channel 被降级时锁屏入口会静默消失）。
- **待验证假设**：armed 进程被强杀时物理输出是否停止（H1，最高安全未知）；息屏看门狗暂停→亮屏仍在锁屏是否自动恢复输出（H2）；OEM HyperOS 锁屏策略、Doze/整夜、重启 BFU、多用户（H3/H4/H9）；`TileService.isLocked` 在 AOD/信任代理下的竞态（H7，误判方向仅可能少 STOP 或被当锁屏→体验问题，不会锁屏启动）。

### 4.3 推荐迭代路线

**迭代 1（P0，优先做，低风险）：锁屏状态诚实化 + 刷新一致性**
- `QuickControlModel.derive` 补 FAULT、armed+PAUSED（OUTPUT 0）、RESET FAILED 标题；RUNNING 文案改从“强度”到“输出/下发值”；`bigText` 去重；STANDBY 预测/语言变化触发节流刷新；`notificationSignature` 纳入语言（或抽 `NotificationRefreshPolicy` 纯类）；trailing 补发按剩余窗口计时。
- `EXTRA_OPEN_OPERATION` 一次性消费（onNewIntent setIntent、removeExtra、saved state）；通知 Intent 加 NEW_TASK；忽略的快捷 action `stopSelf(startId)`。
- 测试：QuickControlModelTest 增 FAULT/PAUSED/RESET FAILED/语言/新文案；新增 NotificationRefreshPolicyTest（节流/签名/补发/窗口末尾）；模拟器回归旋转重建、STANDBY 刷新、无重复标题。

**迭代 2（P0/P1，中成本）：锁屏可达性闭环**
- 新增 `LockScreenReadinessModel`（POST_NOTIFICATIONS、areNotificationsEnabled、channel importance/锁屏可见性 → 就绪/警告/动作）；PRE-FLIGHT/ENGINEERING 加“锁屏快捷控制”卡片：说明锁屏只停止/解锁后操作；请求通知权限（与位置权限分开，不阻塞控制）；跳系统通知/渠道设置；`StatusBarManager.requestAddTileService`（API33+，前台）引导添加磁贴。
- Tile：三态图标（待机/运行/急停）、`contentDescription/stateDescription`（紧凑 1×1 也能 TalkBack 读状态）、按 render key 去重 `updateTile()`、语言缓存、`onTileAdded` 立即 publish、`updateTile` 失败限频日志。
- 测试：LockScreenReadinessModelTest、QuickTileRenderModelTest、i18n 键完整性；模拟器拒绝/授予通知权限、添加磁贴、QS 打开时 updateTile 调用次数不随 10Hz 增长。

**迭代 3（P0/P1，真机验证 + 安全加固）**
- 真机 Redmi K90 PM / Android 17 + 真实中继 + 真实 DG-LAB APP/BLE 矩阵：锁屏通知/动作、息屏 >5min 触发看门狗、亮屏仍锁屏是否恢复输出（H2 决策）、armed 强杀进程物理输出（H1）、锁屏/Doze/整夜、重启/多用户、通知权限拒绝/渠道降级。
- `estop_latched` 独立 prefs + 备份排除（或 allowBackup=false）；`disarm()` 锁存/空闲过渡与日志收敛（始终发安全零帧）；STOP 结果反馈（APP 回执 `STOPPED · APP ACK` / `SENT · UNCONFIRMED`，永不称设备已停止）；E-STOP 标题可附 APP ACK 状态但 DEVICE 永远 UNVERIFIED。
- 明确不做（安全契约）：锁屏启动/复位/调强度/波形/接管、Tile 单击 E-STOP、自定义锁屏、新建独立控制服务、MediaSession/Wear 伪映射（当前无 BLE 直连、无设备确认，不建议）。

---

## 5. 验证与遗留

- 已执行：全量 JVM 单测 268 失败 0；debug APK 构建 62.98 MiB；release 未签名验证构建 37.22 MiB；`tools/rest_override_eval.py` 语法解析 OK。
- 未执行：真机/模拟器运行、release 安装/签名、任何 runtime profile；运行期优化与锁屏缺口均**未实施**（除本轮删除冗余 `tileSubtitle`/不可达 `QUICK_ESTOP` 与依赖精简）。
- 改动未提交（沿用工作区不自动 commit 约定）。
