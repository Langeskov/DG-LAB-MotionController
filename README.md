# Flux — DG-LAB Motion Companion

Android 本地运动识别与控制终端：`IMU/GNSS → ONNX 运动分类 → 强度映射 → 本地 V4 中继 → DG-LAB 4 APP → 郊狼主机`。

- 桌面/应用内名称：**Flux**；副标题：`DG-LAB MOTION COMPANION`。
- GitHub 仓库、包名/namespace 与 Gradle 模块暂时保留原名（`DG-LAB-MotionController`、`com.motioncontroller`、`app`），以兼容既有配置、备份与安全锁存。
- 识别与控制默认在手机本地完成，不上传传感器数据；单机监听 `127.0.0.1`，双机/局域网模式监听 `0.0.0.0`（仅限可信局域网）。

## 版本与产物（2026-12-27）

- `versionName = 1.10.2`，`versionCode = 261227`；应用名 `Flux`，默认仅 `arm64-v8a`。
- **已签名 release**：`app/release/app-release.apk`，`37,907,403 B`，SHA-256 `14d56f2e5b5e81eba116dbd40c7127960234d283b2be2ed42d708f3e865abd16`。
  - 签名：APK Signature Scheme v2，RSA 2048；证书 `CN=AdamJesen`，证书 SHA-256 `b9c612a15e03f9a940cc53bee851b2b05fecece6dd429a1209f4f5c18283ff42`。
  - 已检查：`apksigner verify`、`tools/verify_apk.py`（版本/仅 arm64/加固校验）、`zipalign -c -P 16` 全部通过；`application-label=Flux`，`versionName=1.10.2`，`versionCode=261227`。
- **三分类模型**：`0 STATIONARY`（人静止，含原始 CAR/TRAIN 静止载具）/ `1 WALKING` / `2 CYCLING`；ONNX 输入 `[batch,150,24]`、输出 `[batch,3]` logits（端上 softmax 并校验类别数=3）；`scaler.json` 为 `labelScheme=3class`。
  - 资产：`assets/motion_encoder.onnx` 611,688 B（SHA-256 `8dcd86976097313ecbd2f2ec68a802813f854481553ac5876984f98504d0553e`）；`assets/scaler.json` 1,972 B（SHA-256 `ca4d63b7c5a0946743e5f12ef801036fa96ddaa03dd10de73d0e45ae94bc3305`）。

## 功能

- **PRE-FLIGHT**：单机/双机、连接地址/二维码、7 项真实自检；APP 未连接或模型/scaler 无效时阻止进入控制；首次使用需确认安全说明。
- **OPERATION**：人体状态与 GNSS 地面速度（过期/无定位如实显示）；自动/人工接管；`target = clamp(classBase + manualOffset, 0, safetyMax)`，默认基准 `[0,10,20]`、安全上限 60、斜率限制；连续 2 个低能量窗口的步行/骑行修正为静止；本地**强度包络**只向下调制，不是设备脉冲波形。
- **ENGINEERING**：连接/识别/输出/诊断；ONNX 原始输出与稳定/生效类别分开；120 行日志环、诊断导出、语言切换、锁屏/后台保活面板。
- **急停 E-STOP**：跨进程锁存；A/B 归零 + clear；断连、3 秒无新预测或控制租约失效均锁存急停。屏幕急停按钮有**两下连续短振**；实体音量上键双击为实验性入口（依赖机型转发按键）。恢复检查项逐项变绿后以淡入/上浮转场回到控制页；退出/强杀重开仍停留急停页。
  - **手动强制解除**：急停页右上角黑底红齿轮 → 二次确认；只清本机锁存，跳过 APP 回执/自检，保持 DISARMED、不自动启动，`DEVICE UNVERIFIED` 不变。仅用于确认设备已停止时；常规复位仍需 APP 在线并收到回执。
- **锁屏/后台**：通知与快速设置磁贴只做状态与停止类操作；HyperOS 需把省电策略设为「无限制」，应用内会检测并给出一键入口。

## 构建与测试

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest                  # 351 tests / 54 suites
.\gradlew.bat :app:assembleDebug                      # app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:assembleRelease                    # 未签名 app-release-unsigned.apk（完整 R8 + lintVitalRelease）
# 使用自己的发布 keystore 对 unsigned APK 签名，产出 app/release/app-release.apk（密钥不入库）
.\gradlew.bat :app:assembleDebug "-Pmc.extraAbis=x86_64"   # 仅模拟器/其它 ABI 验证，正式构建不要带
```

- **校验**：`apksigner verify --verbose --print-certs app/release/app-release.apk`；`tools\verify_apk.py app/release/app-release.apk --aapt2 <build-tools>\aapt2.exe --expect-version-name 1.10.2 --expect-version-code 261227`；`zipalign -c -P 16 -v 4 app/release/app-release.apk`。
- **环境**：Android 12+（`minSdk=32`，`target/compileSdk=37`）；Kotlin 2.2.10、AGP 9.5.3、Compose、ONNX Runtime 1.31.1、Java-WebSocket 1.6.0、zxing 3.5.4。
- **ABI**：默认仅 `arm64-v8a`；`-P"mc.extraAbis=..."` 可追加白名单 ABI（不用于正式交付）。3 个 arm64 `.so` 与 APK 均满足 16KB 对齐。
- **R8**：`release.optimization.enable=true`（完整 shrink/optimize/obfuscate + 资源优化），`keepRules` 保留 ORT JNI 与应用枚举；release 构建 0 警告，映射文件仅本地保留（`app/release/mapping.txt`，不上传）。
- 开发文档、设计/测试记录与截图只保留在本地 `docs/`，不随本仓库上传；`AGENTS.md` 同样仅本地维护。

## 已知限制

1. V4 只提供强度指令（`t=3` 相对增量、`t=7` 仅 `v=0`、`device.op.clear`），**不能切换 DG-LAB APP 的脉冲波形**；本项目“波形”是本地强度包络（只向下）；`t=0` 默认关闭。
2. 设备端无 BLE 停止回执，`DEVICE UNVERIFIED` 永远显示；常规复位需 APP/设备在线；强制解除只清本机软件锁存、不代表设备已停止；最终保障仍是硬件断电/急停。
3. HyperOS 必须将应用省电策略设为「无限制」，否则后台/息屏可能被冻结而断连；DG-LAB APP 在 socket 1006 后不会自动重连。锁屏通知按钮在 HyperOS 锁屏不可达；音量键急停可用性取决于机型，需先在目标手机验证。
4. 模型/数据：STATIONARY 训练会话仍少，静止修正只保守纠错

## 安全声明

- 软件 `safetyMax`、斜率、看门狗、控制租约与 E-STOP 锁存只能降低风险，**不能替代硬件断电、物理急停开关与现场人工监护**；异常时优先物理断开设备电源。
- 手动强制解除只清本机锁存、不验证 APP/BLE 或设备是否停止，也不会自动开始输出；仅在确认设备已停止时使用。
- 请确认自身健康状况、遵守设备厂商说明与当地法规，并对使用后果自负；不得用于驾驶或任何需要保持注意力的危险场景。

## 许可证

本项目以 **GNU General Public License v3.0（GPL-3.0）** 发布，完整条款见 [LICENSE](LICENSE)。

协议参考 dglab-kit 与 DG-LAB 公开 V4 协议（仅按协议重写，未复制实现）；ONNX Runtime、XNNPACK、Java-WebSocket、zxing、AndroidX 等第三方组件按各自许可证执行。
