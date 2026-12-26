# MotionController

Android 本地运动识别与控制终端：`IMU/GNSS → ONNX 运动分类 → 映射为强度 → 本地 V4 中继 → DG-LAB 4 APP → 郊狼主机`。

- 个人研究与实验项目，**不是医疗器械、安全设备或生命支持系统**；不是汽车品牌配套软件，不读取车辆总线、车机或车企云；异常时请优先物理断开设备电源。详见[安全声明](#安全声明)与[已知限制](#已知限制)。
- 识别与控制默认在手机本地完成，不上传传感器数据；单机监听 `127.0.0.1`，双机/局域网模式监听 `0.0.0.0`，仅限可信局域网。

## 当前版本与基线（2026-12-26）

- **版本**：`versionName = 1.7.0`，`versionCode = 261226`（YYMMDD 日期码）；后续未特别说明沿用该版本。
- **三分类模型**：`0 STATIONARY`（人静止；原始 `STATIONARY/CAR/TRAIN` 帧标签全部并入，载具可行驶）/ `1 WALKING` / `2 CYCLING`。ONNX 输入 `[batch,150,24]`、输出 `[batch,3]` logits（端上 softmax 并校验类别数=3）；`scaler.json` 为 `labelScheme=3class`。
- **资产**：`assets/motion_encoder.onnx` 611,688 B，SHA-256 `8dcd86976097313ecbd2f2ec68a802813f854481553ac5876984f98504d0553e`；`assets/scaler.json` 1,972 B，SHA-256 `ca4d63b7c5a0946743e5f12ef801036fa96ddaa03dd10de73d0e45ae94bc3305`。旧五类完整备份仅在 `Motion-ml/checkpoints/legacy_5class_20261029/`；回滚旧五类须同时回滚 App 代码 + ONNX + scaler。
- **最终产物（arm64-v8a only，Phase 7 重建；SHA-256 见[构建与校验](#构建--测试--校验)）**：
  - debug：`app/build/outputs/apk/debug/app-debug.apk`（可用 Android debug 签名直接安装）；
  - release：`app/build/outputs/apk/release/app-release-unsigned.apk`（**未签名**验证包，不可发布/分发）。
- **当前验证范围（重要）**：Phase 7 在 x86_64 模拟器完成 R8 release 测试副本的锁屏/Tile/ONNX/二维码/复位/保活验证；随后在 **Redmi K90 PM（HyperOS 4 / Android 17 / arm64）实机**用 R8 release 测试签名包完成 **PRE-FLIGHT、真实 IMU/GNSS 推理、人工接管、强度包络、START/STOP、E-STOP 复位恢复、ENGINEERING/诊断** 验证；**真机锁屏控制未通过**：HyperOS 默认将新通知渠道的「在锁定屏幕上」设为「完全不显示通知」，手动允许后锁屏卡片可见但为只读样式（长按/下拉均不出现 STOP/急停按钮；解锁后的通知栏长按可显示按钮），OEM 锁屏限制与后续方案见 [Phase 7 报告](docs/phase7-release-hardening.md)。**生产签名仍未做。**

## 功能与安全语义

### PRE-FLIGHT（启动前自检）
单机/双机模式与连接地址/二维码；7 项真实自检（本地服务、模型、Scaler、引擎、APP 连接、设备、就绪状态）。APP 未连接、模型/scaler 无效时阻止进入 OPERATION（有意安全收紧）。可选 E-STOP 锁存恢复项。

### OPERATION（运行控制）
- GNSS 地面速度：`LIVE / STALE / UNAVAILABLE`；>2s 无有效定位速度按 0 特征，界面诚实标注非实时。
- 当前/稳定运动类别、AUTO / MANUAL OVERRIDE（人工选类别参与映射，公式与上限不变；归还自动要求预测新鲜）。
- 映射：`target = clamp(classBase[pred] + manualOffset, 0, safetyMax)`；默认 `classBase=[0,10,20]`、offset ±40、safetyMax 60、上升/下降 slew 20/60 per s、EMA 0.4、连续 2 窗口切换；REST 仅纠正“静止却判 CYCLING”：`gyroMean<0.02 rad/s` 且 `accStd<0.06 m/s²` 连续 2 窗口 → STATIONARY。旧 5 项 `classBase` 自动回退默认。
- START / STOP 状态与阻塞原因；本地**强度包络**（FLAT/SINE/TRIANGLE/SQUARE/SAWTOOTH/BURST，增益 ∈[0,1] 只向下调制）——**不是 APP 脉冲波形控制**；V4 外部只有强度指令，脉冲波形由 DG-LAB APP 负责。
- 未 arm / APP 未连 / 断连 / 急停 → 立即归零停发；armed 但 >3s 无新预测（死手看门狗）→ 归零并暂停，不自动 re-arm。

### ENGINEERING（工程与诊断）
CONNECTION / MOTION / OUTPUT / DIAGNOSTICS：三类实时概率、连接/映射/波形诊断、统一 120 行日志环、分享诊断、语言切换、锁屏就绪面板（通知权限/渠道/磁贴）。

### E-STOP 急停
- 全屏紧急页 + 跨进程锁存（独立安全 prefs `motion_controller_safety`，已排除云备份/设备迁移；清数据/卸载仍会绕过，旧版锁存首次启动自动迁移）。
- 命令链：A/B 双通道 `t=7 v=0` + `device.op.clear`；**设备端 BLE 无回执，`DEVICE` 永远 `UNVERIFIED`**；APP ACK / 复位成功均不等于设备物理停止。
- 锁存时 UI 仅渲染紧急页、Service 双层拒绝 arm/接管/映射/波形/非零下发；**复位只清锁存、不自动 START**；复位失败保持锁存并停留 Emergency。成功路径：`RESET REQUESTED → RESETTING → SELF_CHECK → E-STOP RELEASED → RECOVERY CHECK → OPERATION RESTORED`（会话保持、控制 DISARMED，需手动 START）；若复位成功但恢复检查失败则显示失败项并回 PRE-FLIGHT。
- 锁屏只展示状态与**停止类**快捷操作：通知按钮 `STOP` / `E-STOP`；QS Tile 仅锁屏运行中 STOP、锁屏待机/锁存无动作、解锁点击进完整 OPERATION。**不做锁屏启动/复位/强度调整/波形修改**；E-STOP 只放带标签的通知按钮，不放在 Tile 单击。

## 数据流与关键不变量

```
IMU+GNSS → 50Hz 重采样（帧间 >200ms 断段）→ rolling(10)+FFT(100/stride10) → 24 维
→ 标准化 → 最近 ≤160 帧历史取最后 150 帧（stride 50）→ ONNX [batch,3]
→ softmax / EMA / 2 窗口防抖 → 映射 / 包络 / slew → V4 中继 → DG-LAB APP → BLE 设备
```

- 24 维顺序/公式与 golden 不可改，无 lookahead；历史容量 160 是 150 窗口 + rolling 历史的最小精确解（0 ULP 差分测试保护）。
- 输出类别数必须=3、logits 必须 softmax；三分类契约与旧五类隔离。
- E-STOP 锁存优先于一切；MAP/波形/协议只能降低风险，不能替代硬件急停/断电。
- `t=0 AppendPulseData` 为 Phase 4A 默认关闭实验协议层（`pulseTasksEnabled=false`，不接 UI、未验证）；勿在人体启用。
- 日志唯一环在 Service（120 行/250ms 批量），V4 通过 `logSink` 直写；不再保留旧 `logLines` 兼容副本。

## 环境与 ABI 预留

- Android 12+（`minSdk=32`；`target/compileSdk=37`）；Kotlin 2.2.10、AGP 9.5.3、Compose BOM 2026.02.01、ONNX Runtime 1.31.1、Java-WebSocket 1.6.0、zxing 3.5.4。
- 交付包默认**仅 `arm64-v8a`**；其它手机架构按需预留：`-P"mc.extraAbis=x86_64"`（白名单 `arm64-v8a,armeabi-v7a,x86,x86_64`，自动保留 arm64 再追加；PowerShell 建议给整个参数加引号）。`x86_64` 已用于模拟器验证；其余 ABI 未实测。
- 正式包门禁：`tools/verify_apk.py` 默认拒绝任何额外 ABI；不要将 `mc.extraAbis` 写入项目/全局 gradle 属性。
- 当前 3 个 arm64 `.so`（`libonnxruntime.so`、`libonnxruntime4j_jni.so`、`libandroidx.graphics.path.so`）均为 ELF64 AArch64、PT_LOAD 16KB 对齐、ZIP 偏移 16KB 对齐；`zipalign -c -P 16` 通过，满足 16KB page 新机要求。多 ABI 会显著增大 APK（验证双 ABI release 约 78.5 MB），不用于交付。

## 构建 / 测试 / 校验

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest   # 323 tests / 48 suites（0 失败）
.\gradlew.bat :app:assembleDebug       # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat :app:assembleRelease     # 未签名 app\build\outputs\apk\release\app-release-unsigned.apk（完整 R8 + lintVitalRelease）
.\gradlew.bat :app:assembleDebug "-Pmc.extraAbis=x86_64"   # 仅模拟器/其它 ABI 验证；正式构建不要带
```

- **R8 / ProGuard**：`release.optimization.enable=true`，不使用实验性 `packageScope`；完整 R8（shrink/optimize/obfuscate + 资源优化）已启用。自有规则 `app/src/main/keepRules/*.keep`：`ort.keep` 保留 `ai.onnxruntime.**`（JNI 字面绑定必需）；`app.keep` 保留清单组件构造器与应用枚举成员名。构建 0 警告；映射归档于 `build/perf/phase7-r8-mapping/`（gitignored，发布后用于 retrace）。
- **APK 校验**：`tools\verify_apk.py <apk> --aapt2 <aapt2.exe> --expect-version-name 1.7.0 --expect-version-code 261226`（默认要求仅 arm64；模拟器包加 `--allow-extra-abis`）。另用 `zipalign -c -P 16 -v 4 <apk>` 检查 16KB 对齐。
- 离线/卡顿时可加 `--offline --no-daemon --no-configuration-cache`；APK 体积异常先 `:app:clean`。全量 `:app:lintDebug` 当前未纳入验证基线（`assembleRelease` 仅跑 `lintVitalRelease`，通过）。

**最终产物（arm64-only，1.7.0 / 261226）**

| 产物 | 大小 | SHA-256 |
|---|---:|---|
| debug `app-debug.apk` | 66,727,162 B（63.64 MiB） | `b6e7cfb175ea69cd77924e9be207ad40ecbebbaac795deb01407a2f1ea78a15f` |
| release `app-release-unsigned.apk` | 37,566,951 B（35.83 MiB） | `96c66c408699aa633e8b3d3644e9546072f23cbd33f0297be886e89502d226b0` |

> release 仍是**未签名**验证包（无生产 keystore/CI/正式分发）；debug 由 Android 标准 debug keystore 签名。数据契约/模型评测/补采工具见的 [数据契约](docs/data-contract.md) 与 [模型更新报告](docs/model-update-2026-12-26.md)。

## 验证状态

**已验证（2026-12-26，Phase 7 后）**
- JVM：**323 tests / 48 suites / 0 failures / 0 errors / 0 skipped**（清理旧接口/文案后基线不降低；日志断言改注入 `logSink` 后保留）。
- R8：完整 release 构建成功、无 R8 警告；release APK 由 39,091,395 → 37,566,951 bytes；应用及 ORT/Java-WebSocket/zxing 均实际裁剪/混淆；`lintVitalRelease` 通过。
- 原生/产物：debug/release `tools/verify_apk.py` 通过、仅 arm64、三 arm64 `.so` 哈希与 16KB 对齐通过、`zipalign -c -P 16` 通过；模型/scaler 哈希与三分类契约通过。
- **R8 release 运行验证**（x86_64 / Android 17 / API 37 模拟器，Pixel_10_Pro_XL，Fake DG-LAB APP，PIN=1234 安全锁屏，debug keystore 仅签测试副本）：ONNX 推理 2–3ms（STATIONARY，无 JNI 错误）、二维码渲染、WS/JSON 正常；锁屏通知可见（RUNNING/连接行）并可展开 STOP/E-STOP；锁屏 **STOP → DISARMED/STANDBY**、锁屏 **E-STOP → 锁存/E-STOP LATCHED**；E-STOP RESET→RECOVERY→STANDBY（不自动 START）；Tile 锁屏运行中 QUICK_STOP、锁屏锁存/待机 NO-OP、解锁 OPEN_OPERATION；**息屏 + 后台 45s** PID 保持、ML/Map 各 45 行、通知仍 RUNNING。截图见 [锁屏验证证据](docs/phase7-release-hardening.md#6-虚拟机锁屏控制验证r8-release-测试签名包x86_64-模拟器) 与 `docs/screenshots/phase7-lockscreen-2026-12-26/`。
- **Redmi K90 PM 实机（部分通过，2026-12-26；arm64 / HyperOS 4 / Android 17，R8 release 的 debug 签名测试副本）**：PRE-FLIGHT 7 项（含真实 GNSS 定位）就绪；真实 IMU ONNX 推理 6ms（STATIONARY 0.9986）；人工接管 WALKING → effective/manual=1、target=10；本地强度包络只向下调制（target 10，applied 6–8，t=3 出现负增量）；STOP 下发 A/B 归零与 clear 并收到 Fake APP ACK；E-STOP 锁存三条命令 ACK、`DEVICE UNVERIFIED`；RESET → 恢复检查 8/8 → OPERATION STANDBY（不自动 START，PID/tid 保持）；ENGINEERING 四页、120 行日志环与锁屏就绪面板正常；R8 release ONNX/WS/JSON/通知在实机运行正常。**真实 DG-LAB APP/BLE 仍未测（本轮为 Fake APP + adb forward）**。
- **真机锁屏控制（未通过 / BLOCKED）**：详见报告 §11；原因与临时规避（系统通知设置手动允许锁屏显示）见上。模拟器上的锁屏/Tile 通过结果**不外推**到 HyperOS。
- **实机动画消失排查（已恢复）**：本轮自动化开始时把系统 `window/transition/animator_animation_scale` 设为 0，触发应用 `rememberReduceMotion()`（设计上跳过 E-STOP 展开/跑马灯与复位转场）。已恢复为 1、重启应用并实测 E-STOP 跑马灯、自检进度、E-STOP RELEASED、SYSTEM REINITIALIZING 转场均恢复；**不是应用回归**。后续自动化勿长期保持动画缩放为 0。

**未验证 / NOT MEASURED**
- 真实 **HyperOS 锁屏上的 STOP/E-STOP/Tile 操作**（当前不可达；只读卡片可见前提是用户在系统通知类别里手动允许锁屏显示）；QS 磁贴在锁屏的可达性、PIN/指纹、长时间后台/省电策略、真实触摸。
- 真实 **DG-LAB APP + 真实 Coyote/BLE** 断连重连、物理停止确认（本轮实机用 Fake APP + `adb forward`）；双机真机联调。
- 生产签名/keystore、AAB、CI/正式分发；`armeabi-v7a` / `x86` 仅预留未验证；`t=0 PulseTask` 未验证。
- 全量 lint、instrumented UI 测试、TalkBack 全量走查、真实设备性能/GC/重组计数。
- 历史真机验证（2026-11-15 E-STOP 恢复、2026-11-20 Phase 3 真实 APP+Coyote 3.0 虚拟输出部分通过）属旧五类/旧 UI 口径，**不外推**到当前三分类/Phase 7；三分类模型尚未在真机/模拟器做真实传感器联调。

**模型与数据限制（不得省略）**
- 单次固定留出 acc 99.47% / macro-F1 0.9853（单种子、选 epoch）不是泛化保证；单种子 3 折 OOF acc 92.68% / macro-F1 0.8104，折间 80.2–99.7% 波动大；REST 被误判 WALKING/CYCLING 占 4.22%。
- **未证明新模型超过旧模型**：旧五类 ONNX 在新 5,991 窗口按组概率并入后 99.97%（2 错）；本次主要收益是语义/契约统一与数据多样性。
- 数据：26 可用会话 / 25,991 窗口（REST 22,536 / WALKING 1,631 / CYCLING 1,824），类别仍不均衡；新数据未补 CYCLING/STATIONARY/TRAIN；12.1s 的 `CAR_20261217_164437` 自评 PASS 但训练 QA 拒训。完整指标/回滚见 [model-update-2026-12-26.md](docs/model-update-2026-12-26.md)。

## 核心文档

- [docs/phase7-release-hardening.md](docs/phase7-release-hardening.md) — Phase 7：R8/ProGuard、arm64/16KB、ABI、清理、VM 锁屏验证、下一轮实机清单（**本轮必读**）
- [docs/lockscreen-quick-control.md](docs/lockscreen-quick-control.md) — 锁屏通知/Tile 语义、安全边界与验证缺口
- [docs/model-update-2026-12-26.md](docs/model-update-2026-12-26.md) — 三分类模型、数据审计、对比实验、限制与回滚
- [docs/phase6-runtime-performance.md](docs/phase6-runtime-performance.md) — 日志环、去抖、状态切片、历史 160 与模拟器性能口径
- [docs/estop-recovery-transition.md](docs/estop-recovery-transition.md) — E-STOP 恢复/会话保持/失败语义
- [docs/data-contract.md](docs/data-contract.md) — 采集/标注/QA 契约（§5/§6 的旧五类计划仅历史参考）
- [docs/phase4-device-waveform-plan.md](docs/phase4-device-waveform-plan.md) — 为什么不做设备脉冲波形与 `t=0` 准入条件
- 内部开发记忆 `AGENTS.md`（本地维护，不随仓库发布）— 长期记忆/完整契约/构建坑/历史细节；历史 UI、清理、截图归档见 `docs/`（历史截图不代表当前三分类/最新 UI）

## 已知限制

1. V4 只有强度指令（`t=3` 相对增量、`t=7` 仅 `v=0`、`device.op.clear`），**不能切换 DG-LAB APP 的脉冲波形**；本项目“波形”是本地强度包络（只向下、不放大）；`t=0` 默认关闭。
2. E-STOP 设备端无 BLE 回执 → `DEVICE UNVERIFIED` 永远显示；APP ACK ≠ 物理停止；复位需 APP/设备在线，极端失联只能物理断电或等恢复。
3. 模型/数据限制见上文“验证状态”；新模型真机/实时未验证，不保证泛化，也不证明优于旧模型。
4. release 未签名、无 CI/正式分发；`app-release-unsigned.apk` 不可直接发布；测试签名副本/模拟器结果不外推 OEM 真机。
5. 双机 `0.0.0.0` 仅可信局域网，真实双机未联调；无 instrumented UI 测试/TalkBack 全量走查；`t=0` 未验证。
6. 锁存持久化已隔离云备份/迁移，但清数据/卸载仍可绕过；硬件急停/断电是最终保障。
7. 旧五类配置/资产不可只替换 ONNX；需同时回滚代码与 ONNX/scaler；`MotionRecorder 1.7.0` 是另一工程版本，不是本 App 版本。

## 安全声明

- 本项目仅供个人学习、研究与实验，**不是医疗器械、安全设备或生命支持系统**，不用于疾病诊断/治疗或任何生命安全场景。
- 软件 `safetyMax`、slew、看门狗、E-STOP 锁存只能降低风险，**不能替代硬件断电、物理急停开关与现场人工监护**；异常时优先物理断开设备电源。
- 请确认自身健康状况、遵守设备厂商说明与当地法规，并对使用后果自负；不得用于驾驶中操作或任何需要保持注意力的危险场景。
- 锁屏快捷控制仅提供状态展示与停止类操作；任何复位/启动/参数修改必须在解锁后的完整界面显式完成。

## 许可与引用

- 协议参考 [dglab-kit](https://github.com/dungeonlab-open/dglab-kit) 与本仓 `dglab-websocket-server/`（GPL-3.0；仅按协议重写，未复制实现）；ONNX Runtime Android / XNNPACK 链接按其许可执行；其余依赖许可见 Gradle 依赖记录。
