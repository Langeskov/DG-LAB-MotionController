# Phase 9 — 页面过渡与静止证据修正

## 页面过渡
- PRE-FLIGHT、OPERATION、ENGINEERING 使用淡入与小幅水平位移；前进/返回方向一致，遵循 Reduce Motion。
- START/STOP 指示灯颜色和状态文字做短过渡，视觉动画只跟随 Service 的真实状态。
- 进入或离开 E-STOP 页面使用零时长切换；E-STOP 锁存时系统栏背景立即变为警报色。

## 静止证据门
端上模型仍为 STATIONARY（包括原始 CAR/TRAIN 标签）、WALKING、CYCLING 三分类。原始 ONNX 预测保留供工程诊断；稳定/生效类别才是控制界面与强度映射实际使用的结果。

连续两个推理窗口同时满足以下条件时，WALKING 或 CYCLING 的稳定类别被修正为 STATIONARY：
- 窗口陀螺仪模长均值 < 0.02 rad/s；
- 窗口加速度模长标准差 < 0.06 m/s²。

两项必须同时成立。陀螺仪或加速度计缺失时，不提供静止证据。规则不使用 GNSS 低速钳制，避免把慢速步行/骑行直接压成静止。配置迁移只把旧默认集合 `{CYCLING}` 扩展为 `{WALKING, CYCLING}`；显式空集合和其它自定义集合保持不变。

## 边界
- 此修正不重训 ONNX，也不改变原始模型概率；它纠正下游稳定类别。工程页将原始输出明确标记为 ONNX 原始输出。
- 当前三分类模型没有 CAR/TRAIN 两个端上输出类。旧 APK 若仍显示这两个类别，需要安装基于当前 main 的新构建。
- 真实 STATIONARY 训练会话仍少；端侧规则是保守纠错，不等于解决数据覆盖。仍需对照桌面/手持静止、车内/列车座位、真实步行与骑行做真机验证。

## 4. 版本与真机验证（2026-12-26，1.8.1 / 261227）

> 远端提交 `6c31bf3` 的功能改动本身未升级版本号；本轮按要求把 `versionCode` 升为 `261227`、`versionName` 升为 `1.8.1`（`app/build.gradle.kts`、`MainActivity` fallback、`tools/verify_apk.py` 示例同步），并更新 README 的产物与校验基线。
> 设备：Redmi K90 PM（`25102RKBEC`）/ HyperOS OS4.0 / Android 17 / arm64；安装包：R8 release arm64-only 的 **debug-keystore 测试签名副本**（`build/perf/phase9-release-arm64-test-signed.apk`，**非生产签名**）；Fake DG-LAB APP + `adb forward`（无真实 BLE 输出）。屏幕动画测试期间临时调整系统 `animator_duration_scale`（1 → 5 抓中间帧 → 0 验证 Reduce Motion），结束后已恢复为 1 并重启应用。真机原始截图/抓帧保留在忽略目录 `build/perf/phase9-anim/`（不入库）。

### 4.1 页面过渡（实机）

- **正常速度（animator=1）**：设备侧 raw `screencap` 以约 7 fps 抓帧；OPERATION → ENGINEERING 抓到 2 个过渡帧（随后稳定为工程页），与 Compose `AnimatedContent` 的淡入淡出 + 小幅水平位移一致；正常速度下转场短（~180–210 ms），肉眼/逐帧都可见但不拖沓。
- **放慢定位/方向复核（animator=5，重启应用后生效）**：
  - ENGINEERING → OPERATION（返回）：中间帧可见 Operation 淡入在 Engineering 之上、Engineering 淡出，位置带反向小幅位移；
  - OPERATION → ENGINEERING（前进）：中间帧可见 Engineering 淡入、Operation 残影淡出，位移方向与返回相反；
  - 说明应用确实按 `AnimatedContent` 方向参数区分前进/返回，而不是硬切或一致方向。
- **Reduce Motion（`animator_duration_scale=0`，重启应用后 `rememberReduceMotion()` 为 true）**：OPERATION → ENGINEERING 抓帧从 Operation 直接跳到 Engineering（仅一帧大差异，无任何重叠/中间帧），BootSequence 也直接完成；证明页面过渡在减少动态效果下为 0 时长。
- **E-STOP 进出**：在 animator=5（普通转场约 1 s）下点急停，抓帧中首个变化帧已是**纯紧急页**（无 Operation 残影/交叉淡化），系统栏与页面底色立即为警报黑/红；证明 E-STOP 进入不走淡入/位移（零时长）；复位后仍按既有 RELEASED→CHECKING→OPERATION 恢复流程回到待机。
- **START/STOP 指示过渡**：animator=5 下点开始控制，抓到一个中间帧：按钮已切换为「停止控制」/armed，而「控制引擎」仍显示中间过渡中的旧「待机」指示灯/文字（Crossfade + animateColorAsState 进行中），随后稳定为「运行中」绿色；停止后回到待机。视觉过渡跟随真实 Service 阶段变化，不改变安全状态。

### 4.2 静止证据门（真机 + JVM）

- **JVM（347 tests / 53 suites 全绿）**：`MotionIntensityMapperTest` 新增/更新覆盖：
  - 连续两个安静窗口（gyro=0.001、accStd=0.03）的 WALKING → 稳定类别 STATIONARY、`restOverrideActive=true`、目标 0；
  - 高能量真实步行（gyro=1.9、accStd=0.2）连续两窗 → 保持 WALKING、`restOverrideActive=false`（不被误拦截）；
  - 默认 `restOverrideClasses={WALKING,CYCLING}`；`MappingJsonTest` 覆盖旧默认 `{CYCLING}` 自动迁移为 `{WALKING,CYCLING}`，显式空集合保持为空。
  - `MotionPipeline.motionEnergy`：缺少陀螺仪或加速度计时返回高能量哨兵 `(1f,1f)`，不提供静止证据（代码审查/编译；未单独构造缺失传感器真机场景）。
- **真机静止 20s**：`ML inference 2–3 ms class=STATIONARY conf=0.998–0.999`；`Map pred=STATIONARY stable=0 effective=0 target=0 rest=false gyro≈0.0005 rad/s accStd≈0.0017–0.0021`。静止期间无 WALKING/CYCLING 误判，也无静止修正触发（模型本身已为 STATIONARY）。
- **真机真实走动（用户手持自然行走约 8–10 s 后放回静止；Fake APP，无真实电刺激）**：
  - 走动中 `pred` 出现 CYCLING（2 窗）→ WALKING（2 窗）；gyro 升至 0.66–1.13 rad/s、accStd 0.44–0.83；
  - `23:16:51.629 Map: pred=WALKING stable=1 effective=1 target=10 rest=false`；通知 `控制运行中 · 输出指令 6→7`，真实输出跟随到 target 10；**高能量真实步行没有被静止证据门误压成静止**；
  - 放回静止后 `pred=STATIONARY`，稳定类别约 4 s 后回到 `stable=0 target=0 rest=false`，输出归零（通知 `控制运行中 · 输出指令 0`、`自动 · 静止`）。
  - 本次真实走动未出现「模型低能量却判 WALKING/CYCLING」的窗口，因此真机日志中 `rest=true` 未触发；该静默误判修正分支由上述 JVM 规则/迁移测试覆盖（代码路径与端上一致）。
- **工程页标签**：真机 MOTION 页确认显示 `ONNX 原始输出` / `原始预测类别`，三分类 `STATIONARY / 静止`；不再使用旧 CAR/TRAIN 端上标签。

### 4.3 产物与验证边界

- JVM：**347 tests / 53 suites / 0 failures / 0 errors / 0 skipped**；`lintVitalRelease` 通过，R8 0 警告。
- arm64-only 最终产物（versionName 1.8.1 / versionCode 261227）：
  - debug `66,221,266 B`，SHA-256 `1f843b32c01c24ff448074926281893922bf1eb0b04d98715a9ca1c0cd856dd0`
  - release 未签名 `37,632,567 B`，SHA-256 `ac07f4705d3da0da9d14bf24ce862a05ab860a2d1fadfa91c93b646f21ea018b`
  - 实机测试副本 `37,647,606 B`，SHA-256 `515ef094ee23cbb16a35dc23f94590111451dfc21d1cf57cb98a33006633f7fe`
- `verify_apk.py --expect-version-name 1.8.1 --expect-version-code 261227` 对 debug/release/test-signed 均通过；`zipalign -c -P 16` 通过。
- 未验证/边界：真实 DG-LAB APP + 真实 Coyote BLE 输出（本轮用 Fake APP 验证界面/规则）；慢速/逐帧证据来自临时 animator=5（真实动画实现受系统缩放控制，非伪造）；未重新做 Phase 8 全部锁屏/安全回归（本次聚焦页面动画与静止规则，真实走动时 APP 断连锁存因用户拔线被再次观测到：ARMED 时电缆断开→`control link lost ... → E-STOP latch`，正常）。
- 真机测试结束：动画三 scale 恢复 1、`screen_off_timeout=120000`、`mStayOn=false`、`adb forward` 移除、Fake APP 停止；`省电策略=无限制` 保留。
