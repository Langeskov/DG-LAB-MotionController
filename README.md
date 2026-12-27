# Flux — DG-LAB Motion Companion

> 桌面/应用内名称：**Flux**；产品全称：**Flux — DG-LAB Motion Companion**。GitHub 仓库、包名/namespace 与 Gradle 模块暂时保留原名（`DG-LAB-MotionController`、`com.motioncontroller`、`app`），以兼容既有配置、备份与安全锁存。

Android 本地运动识别与控制终端：`IMU/GNSS → ONNX 运动分类 → 映射为强度 → 本地 V4 中继 → DG-LAB 4 APP → 郊狼主机`。

- 个人研究与实验项目，**不是医疗器械、安全设备或生命支持系统**；不是汽车品牌配套软件，不读取车辆总线、车机或车企云；异常时请优先物理断开设备电源。详见[安全声明](#安全声明)与[已知限制](#已知限制)。
- 识别与控制默认在手机本地完成，不上传传感器数据；单机监听 `127.0.0.1`，双机/局域网模式监听 `0.0.0.0`，仅限可信局域网。

## 当前版本与基线（2026-12-27）

- **版本**：`versionName = 1.10.2`，`versionCode = 261227`（沿用 2026-12-27 日期码，与 1.8.1 相同；1.7.0 为 261226）。桌面应用名称与名称/副标题已改为 **Flux** / `DG-LAB MOTION COMPANION`。
- **三分类模型**：`0 STATIONARY`（人静止；原始 `STATIONARY/CAR/TRAIN` 帧标签全部并入，载具可行驶）/ `1 WALKING` / `2 CYCLING`。ONNX 输入 `[batch,150,24]`、输出 `[batch,3]` logits（端上 softmax 并校验类别数=3）；`scaler.json` 为 `labelScheme=3class`。
- **资产**：`assets/motion_encoder.onnx` 611,688 B，SHA-256 `8dcd86976097313ecbd2f2ec68a802813f854481553ac5876984f98504d0553e`；`assets/scaler.json` 1,972 B，SHA-256 `ca4d63b7c5a0946743e5f12ef801036fa96ddaa03dd10de73d0e45ae94bc3305`。旧五类完整备份仅在 `Motion-ml/checkpoints/legacy_5class_20261029/`；回滚旧五类须同时回滚 App 代码 + ONNX + scaler。
- **Phase 8（当前版本新增）**：首次使用安全说明（必须滚动阅读+勾选确认，`arm()` 二次校验）；**锁屏实体音量上键短按两次 E-STOP 锁存**（`MediaSession` + 远程 `VolumeProvider`，失败关闭；仅硬件音量上键，需真机验证）；600 ms 控制租约 + 3 s 失效预测改为锁存急停；APP/设备/控制循环失效本地锁存；**HyperOS 后台保活检测与一键「省电策略→无限制」入口**、进程冻停诊断、`devices.get` 重试、后台被销毁后回前台自动重启服务。详见 [Phase 8 报告](docs/phase8-volume-key-failsafe.md) 与 [连接稳定性诊断](docs/connection-reliability-hyperos-2026-12-26.md)。
- **Phase 9（1.8.1 新增）**：PRE-FLIGHT / OPERATION / ENGINEERING 页面过渡改为淡入 + 小幅水平位移（前进/返回方向相反，遵循 Reduce Motion）；START/STOP 指示灯颜色与状态文字短过渡；E-STOP 进出为零时长切换、系统栏立即警报色；**静止证据门**把连续两个低能量窗口的 WALKING/CYCLING 稳定类别修正为 STATIONARY（陀螺均值<0.02 rad/s 且加速度模长标准差<0.06 m/s²，两者同时成立；缺任一传感器不提供静止证据；不依赖 GNSS 低速），旧默认 `{CYCLING}` 自动迁移为 `{WALKING,CYCLING}`，显式空/自定义集合保留。工程页把模型输出明确标为「ONNX 原始输出」。详见 [Phase 9 报告](docs/phase9-ui-transition-and-stillness-guard.md)。
- **Phase 10（拉取后 UI 与文案整理）**：PRE-FLIGHT 更紧凑（连接模式/安全说明单行/通过项精简/滚动兜底，保留失败项说明与 GNSS 细节）；OPERATION 把「运动模式」改为「人体状态」、压缩音量键面板与失效速度提示、移除重复就绪面板；连接页保留关键连接详情；文案去除机器味与重复防御性措辞（安全手册改为六条短说明、E-STOP 只保留一次清晰的 BLE 限制、工程说明改为直白解释；音量键媒体卡片标题/副标题改为本地化短文案）。详见 [Phase 10 记录](docs/phase10-ui-copy-and-layout.md)。
- **1.10.2 应用图标**：使用 `blue.png`（深海军蓝圆角方底 + 蓝色轨道/纸飞机）替换旧 Android 模板图标；自适应图标 = 纯色 `#050F20` 背景 + 各密度透明 PNG 前景（源图 90dp 居中），legacy 方形/圆形图标重新生成；移除旧模板矢量与不匹配的 monochrome 层。详见 [图标与 1.10.2 真机验证](docs/app-icon-v1.10.2.md)。
- **Flux 品牌与急停体验（2026-12-27）**：桌面标签/应用内标题 **Flux**，副标题 `DG-LAB MOTION COMPANION`，产品全称 **Flux — DG-LAB Motion Companion**（诊断报告头/README）；**急停恢复转场**：离开急停/恢复检查回控制页使用淡入+上浮+轻微放大，进入急停仍零时长；**恢复检查逐项变绿**：真实 PASS 项每 130ms 依次转绿（颜色/文字/明细过渡），非 PASS 项立即显示真实状态；**屏幕急停按钮双震动**（70ms/65ms 间隔/70ms，日志 `double-pulse haptic=sent`）；**急停退出重开保持急停页**；右上角 **黑底红框红齿轮** → 二次确认「强制解除」手动清除本机锁存（常规复位仍保持 APP 回执/自检门禁；强制解除保持 DISARMED/不自动启动/仍 UNVERIFIED）。详见 [Flux 品牌与急停恢复](docs/flux-branding-estop-recovery-2026-12-27.md)。
- **最终产物（arm64-v8a only，2026-12-27 Flux + 急停恢复/手动覆盖构建；SHA-256 见[构建与校验](#构建--测试--校验)）**：
  - debug：`app/build/outputs/apk/debug/app-debug.apk`（可用 Android debug 签名直接安装）；
  - release：`app/build/outputs/apk/release/app-release-unsigned.apk`（**未签名**验证包，不可发布/分发）。
- **当前验证范围（重要）**：Phase 7 在 x86_64 模拟器完成 R8 release 测试副本的锁屏/Tile/ONNX/二维码/复位/保活验证；**Redmi K90 PM（HyperOS OS4.0 / Android 17 / arm64）实机**用 R8 release 测试签名包完成 PRE-FLIGHT、真实 IMU/GNSS 推理、人工接管、强度包络、START/STOP、E-STOP 复位恢复、ENGINEERING/诊断，以及 Phase 8 的**实体音量上键双击锁屏 E-STOP（真实硬件按键）**、首次安全说明、APP 断连失效锁存、服务自动重启验证；Phase 9（1.8.1）在真机验证页面转场/Reduce Motion/E-STOP 零时长切换/START 指示过渡，以及静止 20s 观察与**用户手持真实步行 8–10s**（识别 WALKING、target 10、高能量未被静止门误压；放回静止后回 STATIONARY/target 0）。**1.10.2（Phase 10 布局/文案 + 新图标 + Flux 品牌/急停恢复动画/双震动/手动覆盖）已在真机完成回归**：桌面标签 Flux、新图标、Flux/DG-LAB MOTION COMPANION 标题、版本 1.10.2、安全手册/紧急页/工程页新文案、START/STOP、E-STOP 锁存与屏幕按钮双震动日志、退出重开保持急停页、标准复位与手动强制解除的逐项变绿+恢复转场动画（含离线/已连接两种）、黑底红齿轮与二次确认；本轮仍为 Fake APP，无真实 BLE。**HyperOS 锁屏普通通知按钮仍不可达**（只读卡片；解锁通知栏长按可用）；**HyperOS 会把未设「无限制」的应用在后台/息屏冻结，导致偶发无法连接**——已加入检测/入口并验证「省电策略→无限制」可阻止冻结。**生产签名、真实 DG-LAB APP+BLE 物理停止确认仍未做。**

## 功能与安全语义

### PRE-FLIGHT（启动前自检）
单机/双机模式与连接地址/二维码；7 项真实自检（本地服务、模型、Scaler、引擎、APP 连接、设备、就绪状态）。APP 未连接、模型/scaler 无效时阻止进入 OPERATION（有意安全收紧）。可选 E-STOP 锁存恢复项。

### OPERATION（运行控制）
- GNSS 地面速度：`LIVE / STALE / UNAVAILABLE`；>2s 无有效定位速度按 0 特征，界面诚实标注非实时。
- 当前/稳定运动类别、AUTO / MANUAL OVERRIDE（人工选类别参与映射，公式与上限不变；归还自动要求预测新鲜）。
- 映射：`target = clamp(classBase[pred] + manualOffset, 0, safetyMax)`；默认 `classBase=[0,10,20]`、offset ±40、safetyMax 60、上升/下降 slew 20/60 per s、EMA 0.4、连续 2 窗口切换；**静止证据门**：连续 2 个窗口同时满足 `gyroMean<0.02 rad/s` 且 `accStd<0.06 m/s²` 时，WALKING/CYCLING 稳定类别修正为 STATIONARY（`restOverrideActive=true`，目标 0）；不依赖 GNSS 低速，缺陀螺仪或加速度计时不提供静止证据，避免把慢速步行/骑行压成静止或把传感器缺失当静止。旧 5 项 `classBase` 自动回退默认。
- START / STOP 状态与阻塞原因；本地**强度包络**（FLAT/SINE/TRIANGLE/SQUARE/SAWTOOTH/BURST，增益 ∈[0,1] 只向下调制）——**不是 APP 脉冲波形控制**；V4 外部只有强度指令，脉冲波形由 DG-LAB APP 负责。
- 未 arm / APP 未连 / 断连 / 急停 → 立即归零停发；armed 但 >3s 无新预测（死手看门狗）→ **锁存 E-STOP**（不再只是暂停，迟到预测不能静默恢复输出）；600 ms 控制租约由 V4 ticker 独立检查。

### ENGINEERING（工程与诊断）
CONNECTION / MOTION / OUTPUT / DIAGNOSTICS：三类实时概率、连接/映射/波形诊断、统一 120 行日志环、分享诊断、语言切换、锁屏就绪面板（通知权限/渠道/磁贴）、**HyperOS 后台保活/省电策略状态与设置入口**；模型原始输出明确标记为「ONNX 原始输出」，稳定/生效类别与静止修正状态单独显示；静止规则说明同步为步行/骑行。

### E-STOP 急停
- 全屏紧急页 + 跨进程锁存（独立安全 prefs `motion_controller_safety`，已排除云备份/设备迁移；清数据/卸载仍会绕过，旧版锁存首次启动自动迁移）。
- 命令链：A/B 双通道 `t=7 v=0` + `device.op.clear`；**设备端 BLE 无回执，`DEVICE` 永远 `UNVERIFIED`**；APP ACK / 复位成功均不等于设备物理停止。
- 锁存时 UI 仅渲染紧急页、Service 双层拒绝 arm/接管/映射/波形/非零下发；**复位只清锁存、不自动 START**；复位失败保持锁存并停留 Emergency。成功路径：`RESET REQUESTED → RESETTING → SELF_CHECK → E-STOP RELEASED → RECOVERY CHECK → OPERATION RESTORED`（会话保持、控制 DISARMED，需手动 START）；若复位成功但恢复检查失败则显示失败项并回 PRE-FLIGHT。
- **恢复动画与逐项变绿**：RECOVERY CHECK 页的真实 PASS 项每 130ms 依次由「检查中」变绿（颜色 260ms / 文字 Crossfade 200ms / 明细淡入 220ms）；FAIL/WAITING/DISCONNECTED 立即显示真实状态，不用动画掩盖；计数只统计已揭示的 PASS 项。检查完成后离开急停使用**淡入 420ms + 上浮 480ms + 轻微放大（0.97→1）**的恢复转场进入 OPERATION/PRE-FLIGHT（旧 RecoveryScreen 同时淡出/上移）；进入急停仍为零时长；Reduce Motion 下全为 0 时长。详见 [Flux 品牌与急停恢复](docs/flux-branding-estop-recovery-2026-12-27.md) §2。
- **屏幕急停按钮双震动反馈**：按 OPERATION 底部红色急停按钮先触发两下连续短振（70ms / 间隔 65ms / 70ms），再走同一 `emergencyStop()` 锁存链路；日志 `estop button double-pulse haptic=sent`。音量键路径保持自己的单次/双次反馈，不重复。常规锁存/断连锁存同样保留。
- **退出 APP 后仍在急停页 + 手动强制解除**：锁存跨进程持久化；Home/切后台/强杀后重开先恢复急停页。急停页右上角新增**黑底红框红齿轮**（`EmergencyBlack` + `EmergencyRed` + `EmergencyBrightRed`）→ 二次确认「手动解除急停？」→ **强制解除**。该逃生口仅清除本机锁存：跳过 APP 回执/链路检查/自检，仍先停控制租约、复位映射/包络并 best-effort 重发 A/B 归零+clear；保持 DISARMED、目标 0、不自动启动、`DEVICE UNVERIFIED` 仍为 true；之后照常走恢复检查/转场（APP 离线则落回 PRE-FLIGHT）。复位进行中齿轮禁用；常规复位路径与失败保持锁存不变。**仅在确认设备已停止时使用**；详见 [Flux 品牌与急停恢复](docs/flux-branding-estop-recovery-2026-12-27.md) §4。
- 锁屏只展示状态与**停止类**快捷操作：通知按钮 `STOP` / `E-STOP`；QS Tile 仅锁屏运行中 STOP、锁屏待机/锁存无动作、解锁点击进完整 OPERATION。**不做锁屏启动/复位/强度调整/波形修改**；E-STOP 只放带标签的通知按钮，不放在 Tile 单击。
- **Phase 8 实体音量键急停**：ARMED 时启用无音频合成 `MediaSession`；短按两次实体音量上键（需间隔内收到释放标记 + 第二次按下）触发同一 `emergencyStop()`；长按重复忽略、缺释放标记失败关闭、未 ARMED 不响应。**Redmi K90 PM / HyperOS OS4.0 实机用真实硬件按键在锁屏成功触发 E-STOP 锁存**；`adb input keyevent` 在 HyperOS 锁屏会被 SystemUI 拦截，不能用于自动化验证该路径。实验性入口，不替代硬件急停/断电。
- **首次使用安全说明**：PRE-FLIGHT 必须滚动到底 + 勾选 + 确认；`ControllerService.arm()` 再次检查持久化确认，未确认拒绝 START。音量键路由实验性/占用音量键/APP ACK 非物理停止等限制写在说明中。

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
.\gradlew.bat :app:testDebugUnitTest   # 345 tests / 53 suites（0 失败）
.\gradlew.bat :app:assembleDebug       # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat :app:assembleRelease     # 未签名 app\build\outputs\apk\release\app-release-unsigned.apk（完整 R8 + lintVitalRelease）
.\gradlew.bat :app:assembleDebug "-Pmc.extraAbis=x86_64"   # 仅模拟器/其它 ABI 验证；正式构建不要带
```

- **R8 / ProGuard**：`release.optimization.enable=true`，不使用实验性 `packageScope`；完整 R8（shrink/optimize/obfuscate + 资源优化）已启用。自有规则 `app/src/main/keepRules/*.keep`：`ort.keep` 保留 `ai.onnxruntime.**`（JNI 字面绑定必需）；`app.keep` 保留清单组件构造器与应用枚举成员名。构建 0 警告；映射归档于 `build/perf/phase7-r8-mapping/`（gitignored，发布后用于 retrace）。
- **APK 校验**：`tools\verify_apk.py <apk> --aapt2 <aapt2.exe> --expect-version-name 1.10.2 --expect-version-code 261227`（默认要求仅 arm64；模拟器包加 `--allow-extra-abis`）。另用 `zipalign -c -P 16 -v 4 <apk>` 检查 16KB 对齐。
- 离线/卡顿时可加 `--offline --no-daemon --no-configuration-cache`；APK 体积异常先 `:app:clean`。全量 `:app:lintDebug` 当前未纳入验证基线（`assembleRelease` 仅跑 `lintVitalRelease`，通过）。

**最终产物（arm64-only，1.10.2 / 261227）**

| 产物 | 大小 | SHA-256 |
|---|---:|---|
| debug `app-debug.apk` | 67,114,520 B（64.00 MiB） | `3ce0a1f9ad1c6ea9f30865ec46aca9c45835267aa52663ea9aedb633418790c3` |
| release `app-release-unsigned.apk` | 37,899,211 B（36.14 MiB） | `b5a5aa19b46364afa41348bbbff8e36d9f82dffe7d5673edd3738d24bbd72b17` |

> release 仍是**未签名**验证包（无生产 keystore/CI/正式分发）；debug 由 Android 标准 debug keystore 签名。数据契约/模型评测/补采工具见的 [数据契约](docs/data-contract.md) 与 [模型更新报告](docs/model-update-2026-12-26.md)。

## 验证状态

**已验证（2026-12-27，Flux 品牌 + 急停恢复/双震动/手动覆盖后）**
- JVM：**351 tests / 54 suites / 0 failures / 0 errors / 0 skipped**（新增 `RecoveryRevealModelTest` 4 个：逐项揭示/真实状态优先/计数/节奏/Reduce Motion；更新 QuickControl 应用名与诊断报告头断言；i18n 键完整性与占位符通过；Phase 8/9 安全、租约、静止门等既有测试保留）。
- R8：完整 release 构建成功、无 R8 警告；当前 release APK 37,899,211 bytes；应用及 ORT/Java-WebSocket/zxing 均实际裁剪/混淆；`lintVitalRelease` 通过。
- 原生/产物：debug/release `tools/verify_apk.py` 通过、仅 arm64、三 arm64 `.so` 哈希与 16KB 对齐通过、`zipalign -c -P 16` 通过；模型/scaler 哈希与三分类契约通过。
- **Phase 8 音量键急停（AOSP Android 17 x86_64 模拟器，R8 release 测试签名副本）**：首次安全说明门禁（未确认无法进入）；单按 pending + 释放标记；长按重复忽略；音量下取消；双击 → E-STOP 锁存 + A/B 归零/clear 全部 ACK；人工 WALKING 非零输出中急停；**安全 PIN 锁屏下双击音量上键触发 E-STOP**；正常 STOP 释放合成会话；APP 断连本地锁存、复位阻断/重连复位；`333 tests / 50 suites` 当次通过。详见 [Phase 8 报告](docs/phase8-volume-key-failsafe.md) §7。
- **Phase 8 真机（Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64，R8 release 测试签名包，Fake APP）**：单按/长按/音量下取消（解锁）；双击 E-STOP（解锁 + 人工 WALKING 非零输出）；**用户真实硬件音量上键在 HyperOS 锁屏成功触发 E-STOP 锁存**（锁屏仍显示 E-STOP LATCHED，解锁后紧急页；A/B 归零+clear ACK）；锁屏下 adb 注入音量键被 SystemUI 忽略（只证明自动化限制，不代表实体键失败）；正常 STOP；APP 断连本地锁存、复位阻断、重连后复位重发停止并恢复 STANDBY；服务在后台被销毁后回前台自动重启中继。详见 [Phase 8 报告](docs/phase8-volume-key-failsafe.md) §8。
- **HyperOS 偶发「无法连接」根因与修复（真实 DG-LAB APP 报告 + 真机复现）**：根因是 HyperOS `GreezeManager` 冻结未设「无限制」的 MotionController（`reason=freeze_able` → `FZ uid=10126 reason=screen_off/tobg`），解冻后 `APP 断开 code=1006 reason=Connection reset by peer`；此外冻结可能销毁 Service，旧 onStart 只 bind 导致回前台后本地服务/中继失败。已增加省电策略检测+一键入口、`onStart` 重启服务、进程停顿诊断、`devices.get` 重试。真机验证：受限时警告/入口/系统页选择无限制后消失；无限制后 80s 息屏后台 `reason=NO_RESTRICT_APP`、无冻结、无停顿日志、无 APP 断开（Fake APP 连接保持）；回前台自动重启中继。详见 [连接稳定性报告](docs/connection-reliability-hyperos-2026-12-26.md)。
- **Phase 9 / 1.8.1 真机（Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64，R8 release 测试签名包，Fake APP）**：版本 `1.8.1 / 261227` 在 PRE-FLIGHT/包信息确认；页面过渡正常速度抓到中间帧；临时 animator=5 抓帧确认 OPERATION↔ENGINEERING 淡入淡出 + 方向相反的小幅水平位移、E-STOP 首个变化帧即纯紧急页（零时长/系统栏立即警报色）、START 指示颜色/文字过渡（随后稳定运行中）；animator=0 + 重启确认 Reduce Motion 下直接切换无中间帧；**静止 20s** 模型 STATIONARY/gyro≈0.0005/accStd≈0.002/target 0；**用户手持走动 8–10s**：pred CYCLING→WALKING、gyro 0.66–1.13、accStd 0.44–0.83、stable WALKING target 10 rest=false（真实步行未被静止门误压），放回静止后回 STATIONARY/target 0；MOTION 页显示「ONNX 原始输出/原始预测类别」。`rest=true` 真机未触发（需低能量却判 WALKING/CYCLING 的窗口；该分支由 JVM 测试覆盖）。详见 [Phase 9 报告](docs/phase9-ui-transition-and-stillness-guard.md) §4。
- **Phase 10 / 文案整理（2026-12-27，构建与 JVM）**：拉取远端 `007b0e0`、`cccce7c` 后先构建确认（347 tests / 53 suites 通过）；随后完成 UI 文案语气整理（Zh/En 同步、`UiStringsTest` 反射键/占位符检查通过，新增 `volumeKeyMediaTitle/Artist`；E-STOP/恢复/安全手册/工程说明等调整见 [Phase 10 记录](docs/phase10-ui-copy-and-layout.md)），再次 `testDebugUnitTest + assembleDebug + assembleRelease` 通过；`verify_apk.py`（1.8.1/261227）与 `zipalign` 通过。**本轮真机未连接，未做 Phase 10 新布局/新文案的实机截图或点击复验。**
- **1.10.2 真机（2026-12-27，Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64；R8 release debug-signed 测试副本；Fake APP）**：覆盖升级后桌面立即显示蓝色纸飞机/轨道新图标（自适应遮罩正常），从桌面点击新图标可启动；PRE-FLIGHT 显示「版本 1.10.2」、`dumpsys package` 为 `1.10.2 / 261227`；紧凑预检、安全手册六条新文案、OPERATION「人体状态」与精简音量键面板、工程 OUTPUT/MOTION 新文案均完整显示；START（ARMED/控制运行中）→ STOP（待机）正常；屏幕 E-STOP 锁存→新紧急页文案→复位确认框→`E-STOP RESET COMPLETE`→急停恢复/待机（不自动 START）正常。收尾已停 Fake、移除 forward、恢复超时/常亮/动画缩放，`省电策略=无限制` 保留。详见 [图标与 1.10.2 真机验证](docs/app-icon-v1.10.2.md)。
- **Flux / 急停恢复体验真机（2026-12-27，同一 Redmi K90 PM；R8 release debug-signed 最终测试包；Fake APP）**：桌面图标标签为 `Flux`；OPERATION 标题 `Flux` + 副标题 `DG-LAB MOTION COMPANION`，诊断头 `FLUX — DG-LAB MOTION COMPANION`；按屏幕急停三次均记录 `estop button double-pulse haptic=sent` 且系统 `VibratorManagerService` 为 uid 10126/com.motioncontroller 启动振动；从急停页 Home 退出再回来、以及旧锁存状态覆盖安装后启动，均保持急停页；右上角齿轮为黑底红框红齿轮（截图 `07-emergency-gear-black-red.png`），点击弹出二次确认；**手动强制解除**离线与已连接两种场景均通过：离线时恢复检查逐项揭示后落回 PRE-FLIGHT，已连接时 8/8 依次变绿并经淡入+上浮+放大转场回 OPERATION 待机+恢复横幅（不自动 START）；**标准复位**（解除急停→复位确认）同样经逐项变绿与恢复转场回 OPERATION，日志 `E-STOP RESET COMPLETE`；全程 `DEVICE UNVERIFIED` 保留。详见 [Flux 品牌与急停恢复](docs/flux-branding-estop-recovery-2026-12-27.md)。
- **R8 release 运行验证**（x86_64 / Android 17 / API 37 模拟器，Pixel_10_Pro_XL，Fake DG-LAB APP，PIN=1234 安全锁屏，debug keystore 仅签测试副本）：ONNX 推理 2–3ms（STATIONARY，无 JNI 错误）、二维码渲染、WS/JSON 正常；锁屏通知可见（RUNNING/连接行）并可展开 STOP/E-STOP；锁屏 **STOP → DISARMED/STANDBY**、锁屏 **E-STOP → 锁存/E-STOP LATCHED**；E-STOP RESET→RECOVERY→STANDBY（不自动 START）；Tile 锁屏运行中 QUICK_STOP、锁屏锁存/待机 NO-OP、解锁 OPEN_OPERATION；**息屏 + 后台 45s** PID 保持、ML/Map 各 45 行、通知仍 RUNNING。截图见 [锁屏验证证据](docs/phase7-release-hardening.md#6-虚拟机锁屏控制验证r8-release-测试签名包x86_64-模拟器) 与 `docs/screenshots/phase7-lockscreen-2026-12-26/`。
- **Redmi K90 PM 实机（部分通过，2026-12-26；arm64 / HyperOS OS4.0 / Android 17，R8 release 的 debug 签名测试副本）**：PRE-FLIGHT 7 项（含真实 GNSS 定位）就绪；真实 IMU ONNX 推理 6ms（STATIONARY 0.9986）；人工接管 WALKING → effective/manual=1、target=10；本地强度包络只向下调制（target 10，applied 6–8，t=3 出现负增量）；STOP 下发 A/B 归零与 clear；E-STOP 锁存命令 ACK、`DEVICE UNVERIFIED`；RESET → 恢复检查 8/8 → OPERATION STANDBY（不自动 START，PID/tid 保持）；ENGINEERING 四页、120 行日志环与锁屏就绪面板正常；R8 release ONNX/WS/JSON/通知在实机运行正常。**真实 DG-LAB APP 已用于连接诊断（用户导出报告）与真实控制/E-STOP 日志；自动断连/保活验证用 Fake APP + `adb forward`；真实 BLE 物理停止确认仍未验证**。
- **真机锁屏普通通知控制（仍不可达）**：HyperOS 默认锁屏隐藏通知渠道，手动允许后只读卡片（长按/下拉不出按钮）；解锁后通知栏长按可操作。替代路径：**真实硬件音量上键双击**已验证可在锁屏触发 E-STOP 锁存；`adb input keyevent` 在锁屏被 SystemUI 拦截，不能作为验证手段。
- **实机动画消失排查（已恢复）**：本轮自动化开始时把系统 `window/transition/animator_animation_scale` 设为 0，触发应用 `rememberReduceMotion()`（设计上跳过 E-STOP 展开/跑马灯与复位转场）。已恢复为 1、重启应用并实测 E-STOP 跑马灯、自检进度、E-STOP RELEASED、SYSTEM REINITIALIZING 转场均恢复；**不是应用回归**。后续自动化勿长期保持动画缩放为 0。

**未验证 / NOT MEASURED**
- 真实 **HyperOS 锁屏上的普通通知按钮/Tile 操作**（当前不可达；只读卡片可见前提是用户在系统通知类别里手动允许锁屏显示）；QS 磁贴在锁屏的可达性、PIN/指纹、真实触摸；锁屏下音量下键取消（HyperOS 会把部分锁屏音量下键交给 SystemUI，未送达应用）。
- 真实 **DG-LAB APP + 真实 Coyote/BLE** 在「无限制」策略下的长时稳定性/断连重连、物理停止确认（连接修复的真机验证用 Fake APP + `adb forward`）；双机真机联调；`t=0 PulseTask`、生产签名/keystore/CI。
- 3 s 失效预测看门狗、600 ms 控制租约的运行时故障注入（JVM 覆盖租约；真机仅验证 APP 断连锁存）；仅设备丢失、进程被杀/断电后的物理停止行为；真实震动反馈手感。
- 全量 lint、instrumented UI 测试、TalkBack 全量走查、真实设备性能/GC/重组计数。

**模型与数据限制（不得省略）**
- 单次固定留出 acc 99.47% / macro-F1 0.9853（单种子、选 epoch）不是泛化保证；单种子 3 折 OOF acc 92.68% / macro-F1 0.8104，折间 80.2–99.7% 波动大；REST 被误判 WALKING/CYCLING 占 4.22%。
- **未证明新模型超过旧模型**：旧五类 ONNX 在新 5,991 窗口按组概率并入后 99.97%（2 错）；本次主要收益是语义/契约统一与数据多样性。
- 数据：26 可用会话 / 25,991 窗口（REST 22,536 / WALKING 1,631 / CYCLING 1,824），类别仍不均衡；新数据未补 CYCLING/STATIONARY/TRAIN；12.1s 的 `CAR_20261217_164437` 自评 PASS 但训练 QA 拒训。完整指标/回滚见 [model-update-2026-12-26.md](docs/model-update-2026-12-26.md)。

## 核心文档

- [docs/phase7-release-hardening.md](docs/phase7-release-hardening.md) — Phase 7：R8/ProGuard、arm64/16KB、ABI、清理、VM 锁屏验证、下一轮实机清单（**本轮必读**）
- [docs/phase8-volume-key-failsafe.md](docs/phase8-volume-key-failsafe.md) — Phase 8：实体音量键 E-STOP、首次安全说明、失效锁存/租约、模拟器与真机验证、HyperOS 锁屏路由注意点（**当前版本必读**）
- [docs/connection-reliability-hyperos-2026-12-26.md](docs/connection-reliability-hyperos-2026-12-26.md) — 真机偶发「无法连接」诊断：HyperOS 后台冻结证据、省电策略无限制、进程停顿/`devices.get` 重试/服务自动重启修复与验证
- [docs/phase9-ui-transition-and-stillness-guard.md](docs/phase9-ui-transition-and-stillness-guard.md) — Phase 9 / 1.8.1：页面过渡动画、Reduce Motion、E-STOP 零时长、START/STOP 指示过渡、静止证据门与真机验证
- [docs/phase10-ui-copy-and-layout.md](docs/phase10-ui-copy-and-layout.md) — Phase 10：PRE-FLIGHT/OPERATION 精简、人体状态语义、连接详情保留与 2026-12-27 文案语气整理
- [docs/app-icon-v1.10.2.md](docs/app-icon-v1.10.2.md) — 1.10.2：blue.png 自适应/legacy 图标生成、构建校验与真机验证
- [docs/flux-branding-estop-recovery-2026-12-27.md](docs/flux-branding-estop-recovery-2026-12-27.md) — Flux 命名、急停恢复转场与检查项逐项变绿、屏幕急停双震动、退出保持急停页与右上角黑底红齿轮手动强制解除（含安全边界与真机验证）
- [docs/lockscreen-quick-control.md](docs/lockscreen-quick-control.md) — 锁屏通知/Tile 语义、安全边界与验证缺口
- [docs/model-update-2026-12-26.md](docs/model-update-2026-12-26.md) — 三分类模型、数据审计、对比实验、限制与回滚
- [docs/phase6-runtime-performance.md](docs/phase6-runtime-performance.md) — 日志环、去抖、状态切片、历史 160 与模拟器性能口径
- [docs/estop-recovery-transition.md](docs/estop-recovery-transition.md) — E-STOP 恢复/会话保持/失败语义
- [docs/data-contract.md](docs/data-contract.md) — 采集/标注/QA 契约（§5/§6 的旧五类计划仅历史参考）
- [docs/phase4-device-waveform-plan.md](docs/phase4-device-waveform-plan.md) — 为什么不做设备脉冲波形与 `t=0` 准入条件
- 内部开发记忆 `AGENTS.md`（本地维护，不随仓库发布）— 长期记忆/完整契约/构建坑/历史细节；历史 UI、清理、截图归档见 `docs/`（历史截图不代表当前三分类/最新 UI）

## 已知限制

1. V4 只有强度指令（`t=3` 相对增量、`t=7` 仅 `v=0`、`device.op.clear`），**不能切换 DG-LAB APP 的脉冲波形**；本项目“波形”是本地强度包络（只向下、不放大）；`t=0` 默认关闭。
2. E-STOP 设备端无 BLE 回执 → `DEVICE UNVERIFIED` 永远显示；APP ACK ≠ 物理停止。**常规复位**仍需 APP/设备在线与回执；极端失联时可在急停页右上角齿轮**手动强制解除本机锁存**（需二次确认，仅用于确认设备已停止；跳过回执/自检，仍 DISARMED、不自动启动，不代表设备物理停止）；否则只能物理断电或等恢复。
3. 模型/数据限制见上文“验证状态”；真机实时 IMU/ONNX 推理与三分类输出已验证，但 STATIONARY 训练会话仍少，静止证据门只是保守纠错；不保证泛化，也不证明新模型优于旧模型。
4. release 未签名、无 CI/正式分发；`app-release-unsigned.apk` 不可直接发布；测试签名副本/模拟器结果不外推 OEM 真机。
5. 双机 `0.0.0.0` 仅可信局域网，真实双机未联调；无 instrumented UI 测试/TalkBack 全量走查；`t=0` 未验证。
6. 锁存持久化已隔离云备份/迁移，但清数据/卸载仍可绕过；硬件急停/断电是最终保障。
7. **HyperOS 必须把本应用省电策略设为「无限制」**（应用内 PRE-FLIGHT/OPERATION 会检测并给一键入口）；否则后台/息屏可能冻结进程，导致 `APP 断开 / Connection reset by peer` 及偶发无法连接。应用无法替用户写入该 OEM 设置；卸载重装/手动改回智能限制后需重新设置。DG-LAB APP 在 socket 1006 后不会自动重连，仍需手动「连接服务器」。
8. 锁屏控制：普通通知按钮在 HyperOS 锁屏不可达；实体音量上键双击 E-STOP 需在目标真机验证，且 adb 锁屏注入音量键会被 SystemUI 拦截（仅实体按键可验证）；锁屏下音量下键取消在 HyperOS 可能不送达应用。
7. 旧五类配置/资产不可只替换 ONNX；需同时回滚代码与 ONNX/scaler；`MotionRecorder 1.7.0` 是另一工程版本，不是本 App 版本。

## 安全声明

- 本项目仅供个人学习、研究与实验，**不是医疗器械、安全设备或生命支持系统**，不用于疾病诊断/治疗或任何生命安全场景。
- 软件 `safetyMax`、slew、看门狗、E-STOP 锁存只能降低风险，**不能替代硬件断电、物理急停开关与现场人工监护**；异常时优先物理断开设备电源。
- 急停页右上角齿轮的「手动强制解除」只清除本机软件锁存，不验证 APP/BLE 或设备是否停止，也不会自动开始输出；仅在确认设备已停止时使用，同样不能替代物理断电与硬件急停。
- 请确认自身健康状况、遵守设备厂商说明与当地法规，并对使用后果自负；不得用于驾驶中操作或任何需要保持注意力的危险场景。
- 锁屏快捷控制仅提供状态展示与停止类操作；任何复位/启动/参数修改必须在解锁后的完整界面显式完成。

## 许可与引用

- 协议参考 [dglab-kit](https://github.com/dungeonlab-open/dglab-kit) 与本仓 `dglab-websocket-server/`（GPL-3.0；仅按协议重写，未复制实现）；ONNX Runtime Android / XNNPACK 链接按其许可执行；其余依赖许可见 Gradle 依赖记录。
