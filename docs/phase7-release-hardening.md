# Phase 7 — 版本基线、R8/ProGuard 硬化、原生库完整性与锁屏控制模拟器验证

> 状态：**Phase 7 模拟器验证通过；2026-12-26 追加 Redmi K90 PM 实机首轮测试：全量控制/推理/复位通过，真机 HyperOS 锁屏操作未通过（OEM 限制，见 §11）。**
> 不自动 commit/push；保留工作区已有 Phase 5.1 + Phase 6 + 三分类模型更新改动。
> 版本基线：**versionName `1.7.0` / versionCode `261226`（YYMMDD 日期码）**，后续未明确说明沿用该版本号。
> 本文件所有"实测"均来自当前工作区真实构建/运行；未测项明确标为 NOT MEASURED。

---

## 1. 本轮目标与完成摘要

用户 Phase 7 要求：
1. 版本号改为 `1.7.0` / `261226`，之后未说明沿用；
2. **R8 / ProGuard 检查**；
3. **arm64 原生库完整性**，并为后续不同版本手机**预留扩展**；
4. **清掉旧版本的无用接口、测试项和版本升级，以当前新版本为基线**；
5. **更新并精简 README**；
6. **先在虚拟机中测试锁屏控制**，确认没问题后下一轮再做实机最终测试。

完成摘要：
- 版本号已统一：Gradle `versionCode=261226`、`versionName="1.7.0"`；运行期 `MainActivity.readAppVersion()` 回退也改 `1.7.0`；最终两个 APK 的 aapt badging 均为 `versionCode='261226' versionName='1.7.0'`。
- **R8 从"实验性 packageScope 渐进优化"升级为完整 R8**：移除 `packageScope`，新增 `app/src/main/keepRules/ort.keep`（`-keep class ai.onnxruntime.** { *; }`）与 `app.keep`（清单组件构造器 + 应用枚举成员名）；release 构建 0 警告/0 错误；应用/三方代码现已实际被 shrink/optimize/obfuscate；release 体积 39,091,395 → **37,566,951 bytes（-1.52 MB，-3.90%）**。
- **R8 产物已在模拟器实际运行验证**：用 debug keystore 仅签测试副本（不改生产签名配置），在 x86_64 模拟器实测 ONNX 加载/推理、V4 WS/JSON、二维码生成、通知、锁屏 STOP/E-STOP、Tile、E-STOP 复位恢复、后台息屏保活全部通过。
- **arm64 原生库完整性**：当前 3 个 arm64 `.so` 全部 ELF64 AArch64、`PT_LOAD p_align=0x4000`、ZIP data offset 16KB 对齐、`zipalign -c -P 16` 通过；JNI 依赖闭合（`libonnxruntime4j_jni.so` → `libonnxruntime.so`，无缺失 `libc++_shared`）；release 与 debug 的 arm64 三个库逐字节相同；新增 `tools/verify_apk.py` 自动化门禁。
- **机型/ABI 预留**：`app/build.gradle.kts` 默认仍只打 `arm64-v8a`；新增 `-P"mc.extraAbis=x86_64"`（白名单 `arm64-v8a/armeabi-v7a/x86/x86_64`，自动保留 arm64 再追加）用于模拟器/其它架构验证；正式包门禁 `verify_apk.py` 默认拒绝任何额外 ABI。16KB ELF/ZIP 对齐已满足，可覆盖未来 16KB page 的 Android 新机。
- **旧版清理**：删除旧 `logLines` 兼容接口与 V4 内部重复 200 行日志环、旧 5 类 `motionCar/motionTrain`、20 个零引用旧 i18n 键（×3 语言文件）、`UiState.smoothedProbs` 硬编码 5 项、`MotionPipeline.reset()/bufferedRawFrames/clearModelCaches`、`DglabLinkApi.resetIntensity()/clearAllOperate()` 裸接口；更新 3 类诊断文案。保留升级迁移/安全关键逻辑（见 §4）。测试更新到新基线 **323 tests / 48 suites，0 失败**（不删关键覆盖）。
- **README 已按当前 3 类模型 + Phase 7 事实重写并大幅精简**（272 行 / 25,261 B → **65 行 / 15.4 KB**；详细历史移到 docs 与 AGENTS）。
- **虚拟机锁屏控制验证通过**：Pixel_10_Pro_XL（x86_64 / Android 17 / API 37）启用 **PIN 安全锁屏**，在 **R8 release 测试签名包**上验证锁屏通知展示、锁屏 STOP、锁屏 E-STOP、锁屏 Tile、解锁 Tile、E-STOP 复位恢复、息屏后台 45s 保活。**真实 Redmi K90 PM 仍 NOT MEASURED，留待下一轮实机最终测试。**
- **2026-12-26 追加实机首轮（Redmi K90 PM / HyperOS 4 / Android 17 / arm64，R8 release 测试签名包）**：全量控制路径通过（真实 IMU/GNSS、ONNX 6ms、人工接管、包络、STOP、E-STOP、复位恢复、ENGINEERING/诊断）；**真机锁屏 STOP/E-STOP 未通过**：HyperOS 新渠道锁屏默认隐藏、需用户手动改为显示；显示后为只读卡片，长按/下拉均不出按钮（解锁通知栏长按可见按钮）。**动画消失是测试时把系统动画缩放设为 0 导致 `rememberReduceMotion()` 生效，已恢复为 1 并实测动画恢复（§11.4）**。

---

## 2. 版本升级

| 位置 | 变更 |
|---|---|
| `app/build.gradle.kts` | `versionCode = 261226`；`versionName = "1.7.0"`（原 1 / "1.0"） |
| `MainActivity.kt` | `appVersion` 默认值、`readAppVersion()` 读取失败回退值：`"1.0"` → `"1.7.0"`；运行期仍优先读 `PackageManager.versionName` |
| 最终产物校验 | debug / release 均 `aapt2 dump badging`: `versionCode='261226' versionName='1.7.0'`；设备 `dumpsys package` 同；PRE-FLIGHT 显示 `VERSION 1.7.0` |

说明：`versionCode` 必须是整数，故用户给定两值映射为 `versionName=1.7.0`、`versionCode=261226`（日期码 2026-12-26）。`versionCode` 之后每次发布必须递增；`MotionRecorder 1.7.0` 是另一工程的独立版本号，不与本 App 混淆。

---

## 3. R8 / ProGuard 硬化

### 3.1 改前：实验性 packageScope，仅优化 androidx/kotlin/kotlinx

改前 `app/build.gradle.kts`：
```kotlin
release {
    optimization {
        enable = true
        packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
    }
}
```
- 构建日志/产物确认：`minifyReleaseWithR8` 确实运行（R8 9.5.29，`proguard-android-optimize.txt`），资源已压缩（`resources.arsc` 96,848B）；但 `mapping.txt` 仅 3,364 个类、全部属于 `androidx`/`kotlin`/`kotlinx`/android 合成类。
- release DEX 中 `com.motioncontroller` 559 个类、`ai.onnxruntime` 93、`org.java_websocket` 87、`org.slf4j` 55、`com.google.zxing` 289 **全部原名完整存在**；即应用与三方协议/推理代码实际未被 shrink/obfuscate/optimize。
- 结论：这不是完整 R8，只是 AGP 9.5 的实验性渐进优化；**不能**认为已覆盖 R8 风险，也不能据此验证 release 运行时。

### 3.2 改后：完整 R8 + 新 keepRules（AGP 9.5 约定）

`app/build.gradle.kts`：
```kotlin
release {
    optimization {
        enable = true
        // 不设置 packageScope：默认 "**" 即完整 R8；资源优化仍随 enable 开启
    }
}
```
- AGP 9.5 的 `optimization.enable=true` 同时启用 code shrinking + resource optimization；无需再写 `minifyEnabled` / `shrinkResources` / `proguardFiles`。
- 自有规则按 AGP 9.5 新约定放 `app/src/main/keepRules/*.keep`（`.pro` 不会被读取）。
- 新增 `app/src/main/keepRules/ort.keep`（**必须**）：
  ```proguard
  -keep class ai.onnxruntime.** { *; }
  ```
  依据：ONNX Runtime 1.31.1 AAR consumer rules 只保留 telemetry 5 个类；`libonnxruntime4j_jni.so` 导出 180 个 `Java_ai_onnxruntime_*` 绑定，且 native 侧用字面类名/构造器描述符创建 `OrtException`/`NodeInfo`/`OnnxModelMetadata`/`OnnxSequence`/`OnnxMap` 等对象；AGP 默认 native 规则只保留声明 native 方法的类名/方法名，不够保护仅由 native 调用的构造器/普通类。必须整包 keep。
- 新增 `app/src/main/keepRules/app.keep`（自描述 + 低风险加固）：
  ```proguard
  -keep class com.motioncontroller.MainActivity { <init>(); }
  -keep class com.motioncontroller.service.ControllerService { <init>(); }
  -keep class com.motioncontroller.service.QuickControlTileService { <init>(); }
  -keepclassmembers enum com.motioncontroller.** { *; }
  ```
  组件构造器 AAPT2 本已自动生成 keep，此处显式声明；枚举成员名保留用于 `LanguageMode.name` 持久化及诊断/日志可读性。
- 未添加 `-dontwarn`、`-ignorewarnings`、`-dontobfuscate`、`-dontoptimize` 或整体 `-keep class com.motioncontroller.**`；Java-WebSocket 1.6.0（直接调用、无反射/JNI，仅 SLF4J API）与 zxing（直接调用）由 R8 正常裁剪/混淆，实测运行正常；kotlinx-serialization 仅用 `JsonElement` runtime API，默认 consumer rules 足够（未新增 `@Serializable`）。

### 3.3 完整 R8 结果（最终 arm64 release）

| 项 | 改前（packageScope） | 改后（完整 R8） |
|---|---|---|
| 构建结果 | SUCCESS；仅 `Unabled to strip...` 提示 | **SUCCESS，0 R8 警告/0 错误**；仅同一 native strip 提示（见下） |
| release APK 大小 | 39,091,395 bytes | **37,566,951 bytes（-1,524,444 B，-3.90%）** |
| release APK SHA-256 | `160449c4…aca5914`（旧 1.0/1 构建） | 首轮完整 R8：`e72c6b9e…7390a89e`；**最终（实机文案/渠道回退后）：`96c66c408699aa633e8b3d3644e9546072f23cbd33f0297be886e89502d226b0`** |
| mapping 类数 | 3,364（仅 androidx/kotlin/kotlinx） | **3,421**：androidx 2418 / kotlinx 335 / **com 294** / kotlin 229 / **ai 88** / **org 48** / android 5 / _COROUTINE 4 |
| usage 移除项（顶层组） | 仅 androidx/kotlin/kotlinx | androidx 11322 / kotlinx 1323 / kotlin 1075 / **com 697** / **org 240** / android 16 / _COROUTINE 7 |
| release DEX | classes.dex 4,027,576B（应用/三方原名完整） | **classes.dex 2,499,248B**（SHA `5438dbf2…`）；应用/三方类被重命名/裁剪（mapping/usage 可见） |
| 配置包含 keep | 仅模板注释 | `app.keep` L822-832、`ort.keep` L833-841；`-keep class ai.onnxruntime.** { *; }` L839；无 ignorewarnings |
| `lintVitalRelease` | 通过 | **通过（No issues found）** |
| 签名 | 未签名 | **仍未签名**（`app-release-unsigned.apk`，无生产 signingConfig） |
| 版本 | 1 / 1.0 | **261226 / 1.7.0** |

说明：构建唯一 native 提示为 `Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so, libonnxruntime.so, libonnxruntime4j_jni.so` —— 这些第三方 `.so` 不含可供 AGP 自动 strip 的调试符号表，按原样打包；哈希与依赖 AAR 一致，见 §4。R8 不改写 `.so`。
归档：`build/perf/phase7-r8-mapping/{mapping.txt,usage.txt,configuration.txt,seeds.txt}`（gitignored；用于 retrace/审计）。

### 3.4 R8 运行时验证（release 测试副本，非交付包）

为验证 R8 后真实行为（仅看构建成功不够），执行：
1. `:app:assembleRelease -P"mc.extraAbis=x86_64"`（同时含 arm64+x86_64 的验证 release）；
2. 用标准 Android **debug keystore**（`~/.android/debug.keystore`，alias `androiddebugkey`）给副本签名；
   `apksigner verify` 通过（v3 scheme）；**不修改生产 signingConfig、不提交密钥/测试 APK**；
3. 在 Pixel_10_Pro_XL x86_64 / Android 17 模拟器上**先卸载旧 debug 包再安装** release 测试副本（与 debug 签名不同，不能覆盖安装）。

实测通过项：
- 启动、PRE-FLIGHT 7 项全 PASS（`VERSION 1.7.0`），`run-as` 因 release 非 debuggable 按预期不可用；
- **ONNX Runtime JNI 正常**：`ML` 日志持续 `inference 2–3ms class=STATIONARY conf≈0.987`，`Map` 日志 `pred=STATIONARY stable=0 ...`，无 `UnsatisfiedLinkError`/`JNI DETECTED ERROR`；证明 `-keep class ai.onnxruntime.**` 规则有效；
- **zxing 二维码**：点击 SHOW QR 出现 `DG-LAB V4 pairing QR code` 图像与 `SCAN WITH DG-LAB APP`，无崩溃；
- **V4 WebSocket + JSON**：Fake APP 连接 `ws://127.0.0.1:9998/?tid=ab99cab5`，握手/`devices.get`/snapshot/`device.op` 响应、`slots.patch` 事件处理正常，通知显示 `APP CONNECTED · DEVICE READY`；
- 通知 STOP/E-STOP、Tile、E-STOP RESET/RECOVERY、后台保活均通过（见 §6）；
- 检查 `AndroidRuntime:E` 无崩溃；PID 6247 全程存活。
测试副本：`build/perf/phase7-release-x86_64-test-signed.apk`（SHA-256 `8ecb29023048ebfa84807a8749e7e63740b6f4eab95c7880b6bc5544cd347cd4`，仅测试、含双 ABI、debug 签名，**不是交付物**）。
> 限制：使用的是 debug keystore 测试签名 + 模拟器 Fake APP；**生产发布签名/真实 BLE 设备/Redmi 真机未验证**。R8 映射需归档供发布后 retrace。

---

## 4. arm64 原生库完整性与扩展预留

### 4.1 最终 arm64-only release 实测（`tools/verify_apk.py` + `zipalign`）

| 库（`lib/arm64-v8a/`） | 大小 bytes | SHA-256 | ELF / ABI | PT_LOAD align | ZIP data offset（mod 16KB） |
|---|---:|---|---|---|---|
| `libandroidx.graphics.path.so` | 10,096 | `41e9a793c43a0f4fddb19e33f346bace464f30f888ba7b9eaf96294ea115bfb6` | ELF64 LSB ET_DYN, `e_machine=183` AArch64 | 全部 `0x4000` | `0x268000`（0） |
| `libonnxruntime.so` | 34,208,680 | `46e0c16cd515c62a1dd6c5994448b5413705478354bc20a756a5a82634c3ca03` | ELF64 LSB ET_DYN, AArch64 | 全部 `0x4000` | `0x26c000`（0） |
| `libonnxruntime4j_jni.so` | 122,576 | `c80ab74a6ff66f04943e509a7824742ea2dfe8c6aa1d9dfdaf86c31f8cebdcfc` | ELF64 LSB ET_DYN, AArch64 | 全部 `0x4000` | `0x230c000`（0） |

- 三个 arm64 库均 **ZIP_STORED 未压缩**；**全部 PT_LOAD 16KB 对齐**（`0x4000`）；`zipalign -c -P 16 -v 4 app-release-unsigned.apk` → **Verification successful**；debug 同样通过（ZIP offsets 不同，ELF/哈希相同）。
- **JNI/依赖闭合**：`libonnxruntime4j_jni.so` 的 `DT_NEEDED` 含 `libonnxruntime.so`、`libm/libdl/libc`（同 ABI 目录可满足）；`libonnxruntime.so` 仅依赖 `libdl/liblog/libandroid/libm/libc`（及 `$ORIGIN` RUNPATH），无缺失 `libc++_shared.so`；`libandroidx.graphics.path.so` 仅 `libm/libdl/libc`；JNI 库导出 `JNI_OnLoad` + 180 个 `Java_ai_onnxruntime_*`。
- 资源完整性：`assets/motion_encoder.onnx` 611,688 B / SHA `8dcd86976097313ecbd2f2ec68a802813f854481553ac5876984f98504d0553e`；`assets/scaler.json` 1,972 B / SHA `ca4d63b7c5a0946743e5f12ef801036fa96ddaa03dd10de73d0e45ae94bc3305`，`valid=true`、`labelScheme=3class`、`labelMap={STATIONARY:0,WALKING:1,CYCLING:2}`（脚本校验）。
- debug 与 release 的三个 arm64 `.so` 逐字节相同；`aapt2` 显示两份最终包 native-code 均为 `'arm64-v8a'`。

### 4.2 新增自动校验工具 `tools/verify_apk.py`

纯 Python（zipfile + struct，不安装/不执行 APK），检查：
- 默认交付包**仅 arm64-v8a**（发现其它 ABI 直接失败；`--allow-extra-abis` 仅用于模拟器/验证包）；
- 必需 arm64 库集合齐全、`.so` 为有效 ELF 且 `ELF class/e_machine` 与 ABI 匹配；arm64 每个 PT_LOAD `p_align >= 16384`、`p_offset % p_align == p_vaddr % p_align`；
- arm64 `.so` 未压缩且 ZIP data offset 16KB 对齐；
- `classes*.dex`、`resources.arsc`、`AndroidManifest.xml` 存在；模型 611,688B + 基线 SHA-256、scaler valid/3class 校验；
- 可选 `--aapt2 ... --expect-version-name 1.7.0 --expect-version-code 261226` 核对版本/包名。

已实测：
- 最终 debug/release `verify_apk.py` 均 **exit 0 / ok=true**（JSON 存 `build/perf/phase7_{debug,release}_verify.json`）；
- 多 ABI 验证包默认运行被拒绝（`delivery APK must be arm64-v8a only; found extra ABIs: ['x86_64']`），`--allow-extra-abis` 通过；
- 旧 1.0/1 包在更新脚本前也能通过结构检查（之后加入版本断言）。`verify_apk.py` 不替代 `zipalign -c -P 16`（已在构建检查中实际运行）。

### 4.3 其他机型/ABI 预留

`app/build.gradle.kts` 顶层：
```kotlin
val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
val extraAbis = (providers.gradleProperty("mc.extraAbis").orNull ?: "")
    .split(',').map { it.trim() }.filter { it.isNotEmpty() }
require(extraAbis.all { it in supportedAbis }) { ... }
val buildAbis = (listOf("arm64-v8a") + extraAbis).distinct()
...
ndk { abiFilters += buildAbis }
```
- **默认不传属性 → 仅 arm64-v8a**（正式构建保持单 ABI；正确写法 `.\gradlew.bat :app:assembleDebug "-Pmc.extraAbis=x86_64"` —— PowerShell 中 `-P...` 建议加引号；`--project-prop mc.extraAbis=x86_64` 也可用）。
- 允许额外 ABI：`x86_64`、`x86`、`armeabi-v7a`（ORT AAR 四 ABI 均有提供；白名单拒绝拼写错误）。`x86_64` 已实际构建并运行通过；其它 ABI 仅预留、**未实测**。
- **防误带门禁**：正式发布前必跑 `tools/verify_apk.py <正式APK> --aapt2 ... --expect-version-name 1.7.0 --expect-version-code 261226`（不传 `--allow-extra-abis`）并确认 `zipalign -c -P 16`；不要把 `mc.extraAbis` 写入 `gradle.properties`/CI 环境。测试包放 `build/perf/` 独立命名，不覆盖交付物。
- 其他机型适配：`minSdk 32 / target / compile 37`（Android 12+ 手机）；Compose 响应式布局 + 资源多密度已适配，不新增 flavor/设备分支；加速度计必需、陀螺仪/旋转矢量/GNSS 可缺省；未来 16KB page 新机已由当前 ELF/ZIP 对齐检查覆盖。若未来要支持 32 位旧机/新 ABI，需单独做真机性能/内存与安全验证，不默认随包发布。

---

## 5. 旧版本无用接口/字段/文案清理（以当前 3 类新版本为基线）

原则：只删当前新版本下零调用/旧五类遗留/旧兼容副本；**保留升级迁移与安全关键路径**；不删仍有安全/协议覆盖的测试。

### 5.1 已清理

| 项 | 变更 | 依据/验证 |
|---|---|---|
| 旧 `logLines` 兼容接口 | `DglabLinkApi` 删除 `val logLines`；`V4Link` 删除 override；`V4Controller` 删除 `_logLines/logLines/logLock/logBuffer` 与 200 行快照分支，`logSink: (String) -> Unit = {}` 默认 no-op，仅逐行 `runCatching` 回调 + `RelayLog.i`；`RelayProtocol.MAX_LOG_LINES` 删除 | Phase 6 起生产只走 `ControllerService` 的唯一 120 行环；旧 flow 仅测试读取。测试改为 `CopyOnWriteArrayList` 注入 sink（`V4ControllerEstopPhaseTest` / `V4ControllerHardeningTest` / `V4ControllerPulseTaskTest` / `V4LinkTest`），日志断言全部保留；`V4LogSinkTest` 去掉冗余的 "logLines 不填充" 断言，保留协议/停止阶段 sink 断言 |
| 旧 5 类标签 | `UiStrings/EnUiStrings/ZhUiStrings` 删除 `motionCar`、`motionTrain`（`motionClassLabel` 已按 3 类） | 全仓零引用；`UiStringsTest` 反射一致性通过 |
| 20 个旧 i18n 死键 ×3 文件（60 行） | 删除：`showDetails, hideDetails, screenOperation, screenEngineering, tagEstop, lampApp, lampDev, estopPhaseCommand/Frames/AppAck/Device, estopValueQueued/NotQueued/Acked/Pending/Unverified, resetEstopDisabledSubtitle, resetEstopDialogTitle, resetEstopDialogBody, emergencyExitReinitBody` | 全 main/test 零引用（旧 UI V1 / E-STOP V1 遗留）；`UiStringsTest` 10 项通过 |
| 旧 5 类默认概率长度 | `UiState.smoothedProbs = List(5){0f}` → `List(MotionClass.entries.size){0f}` | 全仓最后一处硬编码 5；与 3 类契约一致；UI 仍 `getOrElse` 安全 |
| 旧只读/复位接口 | `MotionPipelineApi.reset()`、`MotionPipeline.reset()`、`MotionPipeline.bufferedRawFrames`、`MotionPipeline.clearModelCaches()` 删除 | 全仓零调用（测试读的是 `WindowBuffer/Feeder.bufferedRawFrames`，保留）；`ProcessModelCacheTest` 仍覆盖缓存 close |
| 旧协议裸接口 | `DglabLinkApi.resetIntensity` / `clearAllOperate` 与 `V4Link` override 删除；`resetAllIntensities()` 改抽象（V4Link 唯一实现，一次优先入队）；`V4Controller.resetIntensity` 删除；`V4Controller.clearAllOperate` 改 private，仅由 `clearPulseTasks` 内部使用 | 全仓无外部调用；STOP/E-STOP 的 `resetAllIntensities`、急停 `emergencyStop` 及 Phase4A `clearPulseTasks` 全部保留；V4 全量测试通过 |
| 旧 5 类 UI/提示 | `EngineeringMotionTab` 注释“5 个真实类别”→“当前 3 个真实类别”；`gnssWarningBody` 中/英文案由 “CAR/TRAIN accuracy drops / 汽车 / 火车” 改为 “STATIONARY (including vehicle travel) / 静止（含载具行驶）准确率可能下降” | 3 类模型没有 CAR/TRAIN 输出；文案仍真实说明无 GNSS 影响 |
| 版本/文档旧数字 | README 重写（3 类、323 单测、1.7.0/261226、新 APK 哈希、R8/ABI/锁屏验证）；AGENTS 同步；`docs/model-update`、`docs/phase6-runtime-performance.md`、`docs/lockscreen-quick-control.md` 增加后续状态说明 | 以当前版本为基线；历史文档保留当时点数据并标注 |

### 5.2 明确保留（不是旧版无用项）

- **升级迁移/安全**：旧 `motion_controller/estop_latched` → 独立安全 prefs 的迁移；旧通知 channel 清理；`mapping_json` 旧 5 项 `classBase` 自动回退三类默认（`MappingJsonTest` 保留）；E-STOP 命令链/恢复/看门狗/所有安全拒绝逻辑。
- **Phase 4A t=0 `PulseTask`**：默认关闭、生产不启用、不接 UI 的实验协议层，属有意的未来准入能力而非旧版残留；保留 `PulseTask.kt`、`startPulseTask/clearPulseTasks`、`pulseTasksEnabled=false` 与 8 个测试；若产品决定放弃需另开变更并同步 AGENTS §3.13/docs。
- **诊断/测试辅助**：`V4Link.isRelayIdle`（idle 验证测试用）、`DglabState.estopCommandResults`、内部 pending 计数、`WindowBuffer.bufferedRawFrames`、`MotionIntensityMapper` 稳定类索引等仍被测试/诊断引用，且不属于旧版兼容分支。
- **测试基线**：未删除任何旧测试套件；`HistoryCapacityDifferentialTest` 内部显式构造 250 帧参考是 Phase 6.4 的 0 ULP 差分基线，不是遗留；`MappingJsonTest` 旧五类回退是升级迁移覆盖；`SoftmaxTest` 的 5 元数组测通用 softmax，非旧模型专用。仅 `V4LogSinkTest` 去掉一条随旧接口删除而失效的断言，其余关键断言保留/改造后仍通过。

---

## 6. 虚拟机锁屏控制验证（R8 release 测试签名包，x86_64 模拟器）

### 6.1 环境与前置

- 设备：`Pixel_10_Pro_XL` emulator（`sdk_gphone64_x86_64`），Android 17 / API 37，x86_64，headless，软件 GPU；`mScreenState=ON`，animation scales=0，screen_off_timeout=1,800,000ms，`svc power stayon true`（测试中仍注意屏幕状态，避免超时息屏干扰）。
- 安装包：**完整 R8 release x86_64 测试副本**，debug keystore 签名（§3.4），`versionName=1.7.0/versionCode=261226`，`signatures version:3`。先 `adb uninstall com.motioncontroller` 再安装（与之前 debug 包签名不同）。PID **6247**；`run-as` 不可用（release 非 debuggable，预期）。
- App 数据全新；系统 **PIN = 1234**（`locksettings set-pin 1234`）；Fake DG-LAB APP 经 `adb forward tcp:9998` 连接新 tid `ab99cab5`（`build/perf/phase7-fake-release.log`）；**非真实 BLE/真实 DG-LAB APP/真实设备**。
- 证据目录：`docs/screenshots/phase7-lockscreen-2026-12-26/`（01–06）；raw 日志在 `build/perf/phase7-*.log` 与本文引用。

### 6.2 结果矩阵

| # | 测试项 | 实测结果（日志/截图证据） |
|---|---|---|
| 1 | R8 release 启动 / 预检 | PRE-FLIGHT 7 项全 PASS，`VERSION 1.7.0`；Fake APP 连接、`devices.get`/snapshot 正常 |
| 2 | R8 release ONNX 推理 | `10:29:24–10:29:29 ML: inference 2–3ms class=STATIONARY conf≈0.987`，`Map: pred=STATIONARY stable=0 ...` 持续 1Hz；无 JNI 错误、无崩溃 |
| 3 | R8 release QR | SHOW QR → `DG-LAB V4 pairing QR code` + `SCAN WITH DG-LAB APP` 正常渲染；无 zxing 缺失类 |
| 4 | **安全锁屏通知可见** | 运行中按电源键息屏→唤醒；锁屏（`mDreamingLockscreen=true`）显示 `RUNNING · OUTPUT CMD 0` / `APP CONNECTED · DEVICE READY`；`dumpsys notification`: `vis=PUBLIC`, `actions=2`, STOP/E-STOP PendingIntent；截图 **01-lockscreen-running-notification.png** |
| 5 | 锁屏展开动作 | 点通知图标展开 QS/通知：`STOP`、`E-STOP` 按钮可见；通知标题 `RUNNING · OUTPUT CMD 0`，展开详情连接行/自动·静止；截图 **03-lockscreen-running-actions.png** |
| 6 | **锁屏通知 STOP** | 锁屏展开后点 STOP：`Svc: quick action: STOP (disarm)` → `DISARMED` → `notification posted: STOPPING…` → `STANDBY…`；标题变 `STANDBY`；屏幕保持锁屏（未解锁）；截图 **02-lockscreen-stop-result.png** |
| 7 | **锁屏通知 E-STOP** | 解锁重新 START → 锁屏展开 → 点 E-STOP：`Svc: quick action: E-STOP` → `EMERGENCY STOP（latch persisted; output zero + clear; device confirmation unavailable）` → `notification posted: E-STOP LATCHED…`；dumpsys 标题 `E-STOP LATCHED`；保持锁屏；截图 **04-lockscreen-estop-latched.png** |
| 8 | E-STOP 复位/恢复 | 解锁后进入全屏紧急页（E-STOP LATCHED、RESET E-STOP 可用）；点 RESET → 二次确认 RESET → 约 1.1s：`E-STOP RESET REQUESTED` → `E-STOP RESETTING` → `E-STOP RESET COMPLETE…` → `STANDBY…INACTIVE`；回到 OPERATION 并显示 `E-STOP RECOVERY` 警告，`STANDBY`/`START CONTROL`，未自动启动；通知标题 STANDBY |
| 9 | QS Tile 添加/状态 | `adb shell cmd statusbar add-tile com.motioncontroller/.service.QuickControlTileService` 成功（`sysui_qs_tiles` 首位出现 custom component）；QS 中显示蓝底脉冲图标（ACTIVE/运行或锁存）；截图 **05-qs-tile-estop-active.png**（锁存）、**06-qs-tile-running-active.png**（运行中）；锁屏 QS 可见 |
| 10 | **Tile 锁屏 + 运行中** | 锁屏 QS 直接点 tile：`QsTile: click: locked=true action=QUICK_STOP armed=true estop=false` → `Svc: quick action: STOP (disarm)` → `DISARMED` → 通知 `STOPPING→STANDBY…INACTIVE`；保持锁屏 |
| 11 | Tile 锁屏 + E-STOP 锁存 | 锁屏 QS 点 tile：`click: locked=true action=NONE armed=false estop=true`；无 Svc 动作；通知仍 `E-STOP LATCHED`（不锁屏复位） |
| 12 | Tile 锁屏 + 待机 | 锁屏 QS 点 tile：`click: locked=true action=NONE armed=false estop=false`；无 Svc 动作；通知仍 `STANDBY`（不锁屏启动） |
| 13 | **Tile 解锁点击** | 解锁展开 QS 点 tile（`cmd statusbar click-tile`）：`QsTile: click: locked=false action=OPEN_OPERATION armed=false estop=true`；主界面 `MainActivity` 成为焦点（紧急锁存时进入紧急页；解锁正常进入完整 OPERATION 由既有门禁保护） |
| 14 | 锁屏通知内容/动作 | 通知 `STOP`/`E-STOP` 均真实触发 `ControllerService` 的 `ACTION_QUICK_STOP`/`ACTION_QUICK_ESTOP` 同一路径；`notification posted` 仅 logcat，不进诊断环（沿用 Phase6） |
| 15 | **息屏 + 后台 45s 保活** | RUNNING 时按电源键熄屏（`mScreenState=OFF`），等 45s：PID 仍 6247；`ML` 45 行 / `Map` 45 行（≈1Hz），服务存活；通知仍 `RUNNING · OUTPUT CMD 0`；唤醒后仍 RUNNING；无 ANR/crash |
| 16 | 屏幕行为注意 | 自动化中若长时间不操作，锁屏可能进入黑屏/息屏；已通过延长 timeout、`svc power stayon true` 并在操作前确认/唤醒 `mScreenState=ON` 避免把"息屏"误判为点击无效。最终所有动作均在屏幕 ON + 锁屏 shade 展开时采集。 |

### 6.3 本轮未覆盖的锁屏/Phase 5.1 项目（留待实机）

- 真实 **Redmi K90 PM / HyperOS 锁屏** 的 OEM 通知折叠/隐藏策略、PIN/指纹、锁屏 QS 磁贴布局、通知按钮点击可达性、系统省电/后台限制、触控误触风险——**必须在下一轮实机最终测试确认**；Pixel AOSP 模拟器结果不外推 OEM。
- 真实 DG-LAB APP + 真实 Coyote 3.0 的 BLE 停止确认（本工程无 BLE 回执，`DEVICE UNVERIFIED` 仍真实）；真实 APP 断连/重连、后台 45s+ 长时保活（模拟器已 45s）。
- 语言切换后的锁屏通知/Tile 文案、通知点击内容进入 OPERATION、快捷 Intent 一次性/旋转恢复、Tile 无障碍 TalkBack、备份/设备迁移排除的真实系统流程：Phase 5.1 的 JVM 测试仍全过；本轮 VM 未逐项复测（优先覆盖锁屏控制核心与 R8 运行时）；实机轮建议按 `docs/lockscreen-quick-control.md` 全表回归。
- 生产 release keystore/正式分发签名、Play/商店要求、真实设备性能/GC：NOT DONE / NOT MEASURED。

---

## 7. 测试与最终产物

### 7.1 JVM 测试
- 命令：`.\gradlew.bat :app:testDebugUnitTest`（JAVA_HOME=Android Studio JBR）。
- **最终：323 tests / 48 suites / 0 failures / 0 errors / 0 skipped**（`app/build/test-results/testDebugUnitTest/*.xml` 真实统计）。
- 对比当前基线（三分类模型更新后）323 → 清理/兼容改造后仍 **323**（未损失有效测试；`V4LogSinkTest` 改造保留 sink 验证，V4 日志断言迁到注入 sink 后全部保留；无删测试方法）。
- 原有 Phase5.1/Phase6/模型/映射/安全测试全部继续通过；新增 `tools/verify_apk.py` 为独立离线检查（非 JUnit）。

### 7.2 最终构建产物（arm64-only，1.7.0 / 261226）

| 产物 | 大小 | SHA-256 | 说明 |
|---|---:|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | **66,727,162 bytes（63.64 MiB）** | **`b6e7cfb175ea69cd77924e9be207ad40ecbebbaac795deb01407a2f1ea78a15f`** | arm64-v8a only；debug 签名；`verify_apk.py` ok；`zipalign -c -P 16` 通过；version 1.7.0/261226；含实机文案修复 |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | **37,566,951 bytes（35.83 MiB）** | **`96c66c408699aa633e8b3d3644e9546072f23cbd33f0297be886e89502d226b0`** | arm64-v8a only；**完整 R8**；**未签名**（无生产 signingConfig，不可直接发布）；`verify_apk.py` ok；`zipalign -c -P 16` 通过；version 1.7.0/261226 |
| `build/perf/phase7-release-x86_64-test-signed.apk` | 78,546,405 bytes | `8ecb29023048ebfa84807a8749e7e63740b6f4eab95c7880b6bc5544cd347cd4` | **仅测试**：arm64+x86_64 验证 release，debug keystore 签名；不是交付物，不进 Git |

- 最终构建命令：`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`（**不带** `mc.extraAbis`）→ BUILD SUCCESSFUL。
- 最终 `app/build.gradle.kts` 默认 `buildAbis=["arm64-v8a"]`；无临时 ABI、无临时探针、无临时 Compose 报告配置。
- 产物校验：`build/perf/phase7_debug_verify.json`、`build/perf/phase7_release_verify.json`（`tools/verify_apk.py` UTF-8 输出；含每个 `.so`/DEX/资产哈希与版本）；R8 映射归档 `build/perf/phase7-r8-mapping/`。
- 未做 release 正式签名、未生成 AAB、未配置 CI；未提交 commit/push。

---

## 8. 修改文件清单（Phase 7 部分；不含 Phase5.1/Phase6 既有改动）

**生产/构建**
- `app/build.gradle.kts`：versionName/versionCode；`mc.extraAbis` ABI 预留；release 完整 R8（移除 packageScope）。
- `app/src/main/keepRules/ort.keep`（新增）、`app/src/main/keepRules/app.keep`（新增）。
- `MainActivity.kt`：版本 fallback 1.7.0。
- `dglab/DglabLinkApi.kt`、`dglab/V4Link.kt`、`dglab/V4Controller.kt`、`relay/RelayProtocol.kt`：删旧 logLines/200 行环/MAX_LOG_LINES；logSink 必选默认 no-op；删 resetIntensity/clearAllOperate 公开接口，clearAllOperate 私有化。
- `service/UiState.kt`：smoothedProbs 默认长度跟随 MotionClass。
- `ml/MotionPipelineApi.kt`、`ml/MotionPipeline.kt`：删零调用 reset()/bufferedRawFrames/clearModelCaches。
- `ui/i18n/UiStrings.kt`、`EnUiStrings.kt`、`ZhUiStrings.kt`：删 motionCar/motionTrain + 20 个死键；3 类 GNSS 文案。
- `ui/engineering/EngineeringMotionTab.kt`：3 类注释。

**测试**
- `dglab/V4ControllerEstopPhaseTest.kt`、`V4ControllerHardeningTest.kt`、`V4ControllerPulseTaskTest.kt`、`V4LinkTest.kt`、`V4LogSinkTest.kt`：日志采集迁移到注入 `logSink`；保留全部日志/安全断言；删除失效的旧 logLines 断言。

**工具/文档**
- `tools/verify_apk.py`（新增）：APK 完整性/ABI/ELF/16KB/资产/版本离线检查。
- `docs/phase7-release-hardening.md`（本文，新增）。
- `docs/screenshots/phase7-lockscreen-2026-12-26/01…06.png`（锁屏/QS 验证证据，新增）。
- `README.md`：按当前 3 类模型 + Phase 7 重写/精简。
- `docs/lockscreen-quick-control.md`、`docs/model-update-2026-12-26.md`、`docs/phase6-runtime-performance.md`、`AGENTS.md`：顶部/关键状态补充当前基线（历史时点数字保留并标注）。
- 工作区仍保留 Phase5.1、Phase6、三分类模型更新的既有未提交改动；**未 commit/push**。

---

## 9. 未完成 / 风险 / 下一轮实机最终测试建议

### 9.1 明确 NOT MEASURED / 未做
- **Redmi K90 PM 实机最终测试（下一轮）**：真实 HyperOS 锁屏/PIN/通知折叠/QS 磁贴/省电后台/BLE 真实设备；arm64 真机运行 R8 release（本轮只验证了 x86_64 模拟器 R8 release 测试签名包，不能替代 arm64 真机运行时验证）；真实触摸密度/性能/GC。
- **生产签名**：release 仍未签名；无正式 keystore/CI/分发；下一轮实机安装需决定用 debug 包还是提供测试签名/正式签名策略；本轮测试用 debug keystore 仅签副本，不能用于发布。
- 其它 ABI（`armeabi-v7a`/`x86`）仅预留，未构建/验证；未来若需 32 位/新 ABI 单独验证。
- `t=0 PulseTask` 默认关闭未验证、不接 UI；真实 BLE 停止确认不可得（`DEVICE UNVERIFIED` 永久保留）。
- 全量 `lintDebug` 未运行（仅 `assembleRelease` 触发的 `lintVitalRelease` 通过、无 issues）；无 instrumented UI 测试/TalkBack 全量走查。
- R8 后错误文本中的异常 `simpleName` 可能变为混淆名（非功能性）；发布后如需可读堆栈，需保留 mapping 并用 retrace。
- 旧 5 类模型回滚需同时回滚 App 代码 + ONNX/scaler（旧备份 `Motion-ml/checkpoints/legacy_5class_20261029/`），不可只替换 ONNX。

### 9.2 下一轮实机最终测试清单（建议）
1. 产出/确认签名方案（至少测试签名规则；正式发布另行补 keystore/CI），构建/安装 **arm64 release** 到 Redmi K90 PM；确认 `versionName 1.7.0 / versionCode 261226`、仅 arm64。
2. 按 `docs/lockscreen-quick-control.md` §4 全表 + 本文 §6.2 在真实锁屏/PIN/指纹上复测：通知可见性/展开 STOP/E-STOP、Tile 添加/锁屏点击矩阵/解锁进入、E-STOP RESET/RECOVERY、息屏后台 45s+ 保活、语言切换、通知内容点击、快捷 Intent 一次性/旋转、安全 prefs 备份排除。
3. 真实 DG-LAB APP + Coyote 3.0（虚拟输出/合规负载）验证 V4/E-STOP ACK 与 R8 release arm64 的 ONNX 推理；真实 BLE 断连/重连、物理停止确认仍按各自限制记录。
4. 记录真实设备内存/CPU/帧/GC 与 R8 后 `mapping` 可能需要的 retrace；确认无 OEM 锁屏隐藏/Tile 不可达问题。
5. 实机通过后再决定进入下一阶段/版本发布；不自动继续。

---

## 10. 最终结论

Phase 7 已完成到 **"版本 1.7.0 / 261226、完整 R8 + ProGuard 规则、arm64 原生库/16KB 对齐校验、ABI 预留、旧版接口/死文案清理、README 精简、323 测试全绿、R8 release 在 x86_64 模拟器完成锁屏控制/推理/二维码/复位/保活验证"**。2026-12-26 追加的 **Redmi K90 PM 实机首轮测试**（§11）确认全量控制/推理/复位通过，但 **HyperOS 锁屏控制未通过（OEM 通知折叠/默认隐藏 + 无锁屏可操作按钮）**；生产签名、真实 DG-LAB APP/BLE、更多 OEM 行为仍未验证。

---

## 11. 2026-12-26 实机追加测试（Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64）

> 设备：`Xiaomi 25102RKBEC`（Redmi K90 PM），`ro.mi.os.version.name=OS4.0`，`OS4.0.8.0.XPMCNXM`，Android 17 / API 37，arm64-v8a。
> 安装包：最终 R8 release 的 **debug keystore 签名 arm64 测试副本**（`build/perf/phase7-release-arm64-test-signed.apk`；不是生产签名/交付物）；Fake DG-LAB APP 通过 `adb forward tcp:9998 tcp:9998` 连接设备本地中继；**非真实 DG-LAB APP/BLE**。
> 证据截图：`docs/screenshots/phase7-real-2026-12-26/`（01–12，**含个人锁屏/通知画面，仅本地保留并已加入 `.gitignore`，不随仓库发布**）；下文提到的实机截图文件名均为本地证据。设备设置已恢复原始值（动画缩放 1、screen_off_timeout 120000、mStayOn=false、sysui_qs_tiles 原始列表），应用保留安装为最终测试构建。

### 11.1 实机通过项（全量主流程）

| 项 | 实测结果 |
|---|---|
| 启动/预检 | 启动正常，`版本 1.7.0`；本地服务/中继/模型/scaler/GNSS（真实定位）/APP（Fake）/郊狼（Fake）全部通过，READY；真机真实 GNSS 速度可用。 |
| 真机 IMU + ONNX（R8 release arm64） | `ML: inference 6ms class=STATIONARY conf=0.9986 gyro=0.0004 accStd=0.0022`（真实传感器值，非模拟器常量）；`Map: pred=STATIONARY stable=0 effective=0 target=0` 持续；无 JNI/崩溃。 |
| 人工接管 | 接管 → 人工；右箭头切到 WALKING；`Map: pred=STATIONARY stable=0 effective=1 manual=1 target=10`；UI 映射 WALKING/基准 10；模型仍推理但不参与控制。 |
| 强度包络 | 开启正弦包络（0.50Hz/60%）：UI 目标 10、实际下发 6–8，通知 `输出指令 5/6/7/8/10` 变化；Fake APP `device.op` t=3 出现负增量（如 -3/-1/-5/-4）与回升；只向下调制，未超 10。 |
| START/STOP | START → `ARMED`/RUNNING，通知「控制运行中 · 输出指令 N」，`device.op` t=3 至 A/B；STOP → `DISARMED`，`V4: → APP device.op 双通道归零 reqIds=83,84`，两个 resp reason=-；通知 STOPPING→STANDBY；Map manual/effective 重置、target=0。 |
| E-STOP | 运行中（实际下发约 5–10）点急停 → UI 全屏紧急页（急停锁存/命令链/`DEVICE UNVERIFIED`）；`V4: 急停下发 A/B 归零 + clear（targets=1，queued=3）`；reqId 116/117/118 均 resp；通知「急停锁存」；锁存持久化。 |
| RESET / 恢复 | 解除急停→确认复位：`E-STOP RESET REQUESTED` → 约 1.1s → `RESET COMPLETE`（锁存清除、未启动控制、DEVICE STOP UNVERIFIED）；恢复检查 8/8 通过 → OPERATION，`急停恢复` banner、STANDBY、START CONTROL；PID 16158 与 tid `a606a91f` 保持，未自动 START。 |
| ENGINEERING | CONNECTION（链路/端点/APP/设备状态）、MOTION（模型/稳定类别/EMA 概率/推理耗时）、OUTPUT（只读诊断/指令说明）、DIAGNOSTICS（语言、锁屏快捷控制就绪面板「已就绪」—通知权限/渠道/磁贴提示、应用版本 1.7.0、日志缓冲 120 行、报告就绪 127 行、连接诊断/性能、倒序日志缓冲）；日志含 E-STOP 三条响应、RESET 阶段且无重复错位。 |
| 通知（解锁通知栏 + 实机） | 解锁下拉通知栏顶部显示 MotionController 通知；长按（经典样式）弹出模态卡片，可见「停止」「急停」按钮与完整三行（`控制运行中 · 输出指令 N` / APP 连接 / 人工接管·步行）；该模态动作按钮在解锁通知栏是真实可用的 UI 入口。 |

### 11.2 实机发现并修复的问题

1. **预检 GNSS 降级文案仍写旧五类 `准确率约 −6.9pt`**：`detailNoFix`（En/Zh）残留旧五类口径。已改 3 类真实说明：「未获得定位 — 速度特征按 0 输入（静止/载具识别可能降级）」；重建并实机安装验证（当前有真实定位时显示实时/通过）。
2. **ENGINEERING · OUTPUT 旧文案「本版本未实现波形 / 频率下发」**：易与 OPERATION 已存在的本地强度包络混淆。已改为「不支持向设备下发波形 / 频率」，明确本应用只发强度指令、本地强度包络只向下调制强度、不是设备波形；`notSentBody` 指引到 OPERATION 调整本地包络。
3. 最终 arm64-only 产物在以上修复后重建：debug **66,727,162 B（63.64 MiB）** SHA-256 `b6e7cfb1…78a15f`；release 未签名 **37,566,951 B（35.83 MiB）** SHA-256 `96c66c40…d226b0`；`verify_apk` 与 `zipalign -c -P 16` 通过，R8 0 警告；JVM **323/48 全绿**。
   > 构建中曾出现一次 `V4ConnectionDiagnosticsTest.rejectReasonRecordsMissingTid` 连接超时（并发真机/adb 压力下的抖动）；单独重跑该类与随后全量均通过；未改该测试。后续如反复出现应加超时/隔离排查。

### 11.3 真机锁屏控制：当前问题（未通过 / BLOCKED）

1. **HyperOS 新通知渠道默认「在锁定屏幕上 = 完全不显示通知」。**
   - 应用级「锁屏通知」为开（截图 11 `11-real-app-notification-settings.png`）；通知 `vis=PUBLIC`、`actions=2`、`ONGOING`；但首次锁屏只显示系统 USB 调试通知，MotionController 通知不可见（截图 05 `05-real-lockscreen-running.png`）。
   - 进入 系统设置 → MotionController → 通知类别「运动控制服务」→「在锁定屏幕上」实测为 **完全不显示通知**（截图 10）。手动改为「显示通知及其内容」后，锁屏才出现 MotionController 卡片（截图 12 `12-real-lockscreen-after-channel-manual-allow.png`、06 `06-real-lockscreen-running-after-fix.png`）。
   - 我们尝试把 `CHANNEL_ID` 改为 v3 并在创建渠道时显式 `lockscreenVisibility = Notification.VISIBILITY_PUBLIC`；新渠道 v3 在 HyperOS 上默认仍显示「完全不显示通知」（`mLockscreenVisibility` 仍为 -1000），**应用侧设置未能改变 HyperOS 的默认锁屏显示**；为避免无收益地强制旧 v2 用户重设渠道权限，已回退 `CHANNEL_ID` 为 `controller_channel_v2`（保留构建者 `VISIBILITY_PUBLIC`；不再声称渠道参数可绕过 HyperOS 默认）。
   - 结论：当前 HyperOS 用户必须手动在系统通知类别/渠道设置中开启「在锁定屏幕上 = 显示通知及其内容」（以及应用级锁屏通知/通知权限）；否则锁屏只显示其他系统通知。
2. **即使锁屏卡片可见，HyperOS 锁屏不提供可用的操作按钮。**
   - 锁屏上卡片为只读紧凑样式（标题 + 连接行，无「停止/急停」按钮）；**用户手动长按通知无任何操作按钮**；手动下拉通知栏/尝试下拉也无可操作入口（用户两次反馈；截图 06 为运行中锁屏只读卡片）。
   - 在**解锁通知栏**长按同一通知可弹出模态卡片并显示「停止」「急停」（实机截图 09 `09-real-unlocked-shade-longpress-actions.png`），说明动作按钮/PendingIntent 本身存在且可显示；但 HyperOS 锁屏形态不暴露它们。AOSP/Pixel 模拟器可直接展开/点击的结论**不适用于 HyperOS 锁屏**。
   - adb 的模拟触摸/滑动在小米锁屏上被限制/忽略（解锁状态可正常点击；锁屏时点击相机快捷方式、卡片、上滑均无响应），所以自动化无法替代用户完成锁屏点击；用户实际手动尝试也未获得按钮。
   - QS Tile 本轮实机只验证了添加/系统设置（`cmd statusbar add-tile` 成功，通知就绪面板显示提示）；`cmd statusbar click-tile` 在锁屏状态无日志/无动作（Tile 未处于锁屏可交互面板），**真机锁屏 Tile 手动点击未验证/未通过**。测试结束后已恢复原始 `sysui_qs_tiles`（移除测试添加的 Tile）。
3. **当前结论**：真机锁屏 **状态显示**在手动允许渠道锁屏权限后可用；**锁屏 STOP/E-STOP 快捷操作在 HyperOS OS4.0 上不可用/未通过**。媒体播放器式内联控件方案由用户提出，但按用户要求**先暂停**，未实施。后续需产品决策（例如：引导用户手动开启 OEM 锁屏通知与下拉权限；探索媒体式/自定义通知的 OEM 兼容与风险；或明确 HyperOS 仅解锁后操作）。

### 11.4 急停页面动效 / 解除急停动效消失：根因与恢复（已解决）

- **现象**：真机上急停页红黑边框跑马灯、展开动画，以及解除急停后的 E-STOP RELEASED / SYSTEM REINITIALIZING 转场动画全部“消失”，界面仅静态切换。
- **根因**：本轮实机自动化开始时为便于 adb 截图/点击，把系统的全局动画缩放设为 0：
  `window_animation_scale=0`、`transition_animation_scale=0`、`animator_duration_scale=0`（原始值均为 1）。应用 `rememberReduceMotion()`（`ui/components/Inputs.kt:141-157`）读取 `ANIMATOR_DURATION_SCALE` / `TRANSITION_ANIMATION_SCALE`，任一为 0 即返回 true；按既有设计（`EmergencyBorder`、`MainActivity` reduceMotion 分支）此时**不创建无限跑马灯、展开立即完成、E-STOP 复位直接静态切页**。因此不是 Phase 7 代码回归，而是测试环境把系统“减少动态效果”打开了。
- **处理**：已立即把实机 `window/transition/animator_animation_scale` 恢复为 `1`；`am force-stop` + 重启应用以重新读取设置（`rememberReduceMotion` 为 `remember(context)` 缓存，进程存活时不会自行刷新）；同时恢复原始 `screen_off_timeout=120000`、`svc power stayon false`、原始 QS Tile 列表。
- **恢复验证（实机，恢复后截图）**：
  - 连续抓帧 `07-estop-animation-1..3.png`：顶部/底部跑马灯条带内容在相邻帧间像素变化（`ImageChops` 差异 bbox 覆盖整条带；content 亦变化），证明无限滚动动画恢复；首帧捕获到完整红黑警戒边框与完整内容；
  - `08-reset-animation-2.png`：复位自检中，底部红色进度条与跑马灯在动；
  - `08-reset-animation-4.png`：`E-STOP RELEASED / 急停锁存已解除` 转场页（黑底红字，不再瞬间跳回）；
  - `08-reset-animation-5.png`：`SYSTEM REINITIALIZING / 系统重新检查中`（8/8 通过）；
  - 最终回到 OPERATION（`急停恢复` banner + STANDBY）与 `Svc` 日志 `RESET REQUESTED → RESET COMPLETE` 一致。
- **教训/约束**：之后实机自动化**不要**长期把三条动画缩放设为 0；需要无动画截图时仅临时设置并在测试后恢复，且须 `force-stop`/重启 Activity 让 `rememberReduceMotion()` 重新求值。模拟器/Phase 6 的 `animator_duration_scale=0` 同样会禁用这些动效，不应据此判断应用动画缺失。


## 12. UI 状态反馈与触觉反馈（2026-12-26 后续修订）

### 12.1 动效节奏

| 场景 | 调整后节奏 | 状态语义 |
|---|---:|---|
| PRE-FLIGHT → OPERATION 入口 | 原三段式 3 × 500ms（总计 1.5s）保持不变；仍可点按跳过 | 仅为入口过渡，不伪造控制启动成功 |
| E-STOP 进入 | 警戒边框展开 420ms；急停命令与锁存不等待动画 | 状态先变更，动画只负责呈现 |
| E-STOP RELEASED | 边框收缩 520ms；解除确认页总停留 620ms | Service 已报告复位成功后才进入该阶段 |
| RECOVERY CHECK | 至少展示 1.0s，最多等待 3.2s | 显示现有会话真实检查结果；超时失败回 PRE-FLIGHT |
| CONTROL SESSION RESTORED | 恢复提示停留 1.2s | 仅表示回到控制页；输出仍 DISARMED，不自动 START |

“减少动态效果”只关闭边框/颜色等插值与跑马灯，不再跳过 RELEASED、RECOVERY CHECK、RESTORED 的状态呈现。复位失败仍留在急停流程；恢复检查失败不显示成功提示。

### 12.2 按钮触觉

自定义按钮、分段选择、小按钮、复位确认对话框和入口动效跳过采用 Android `View.performHapticFeedback(VIRTUAL_KEY)` 的系统标准轻触反馈。它不直接调用 `Vibrator`、不请求振动权限，并遵从用户的系统触觉设置；滑杆连续拖动不逐帧振动，避免噪声式反馈。

### 12.3 HyperOS 锁屏结论

见 `docs/lockscreen-quick-control.md` §7。应用侧通知权限/渠道配置正常不代表厂商锁屏一定暴露通知操作按钮；Redmi K90 / HyperOS 4.0 实测锁屏只显示只读卡片。没有新增绕过 Keyguard 的手段，也未把 Tile 描述为已在该机型锁屏通过。

### 12.4 验证状态

本修订通过 GitHub 远端源码提交；当前执行环境无法连接仓库进行本地 Gradle 构建，故本节不声称新增代码已编译或测试通过。合并后需运行 `testDebugUnitTest`、`assembleDebug`，并在 Redmi K90 / HyperOS 真机回归按钮触觉、动效时长、锁屏通知展示与 Tile 实际点击。真实 DG-LAB APP/BLE 急停回执仍需独立验证。
