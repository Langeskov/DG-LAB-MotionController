# 应用图标更新与 1.10.2 真机验证（2026-12-27）

## 版本与来源

- 版本：`versionName = 1.10.2`，`versionCode = 261227`（沿用 2026-12-27 日期码，与 1.8.1 的 261227 相同；Gradle、`MainActivity` fallback、`tools/verify_apk.py` 示例同步更新）。
- 图标来源：`C:\Users\Tesla\Downloads\blue.png`（1254×1254 RGB PNG；SHA-256 `da5c30ffed92b66c14828881feb70e376d861b994145c61228e38d64696f584d`）。画面为深海军蓝圆角方底、蓝色轨道与纸飞机；四角背景色约 `#050F20`。

## 图标实现

- **自适应图标**（`mipmap-anydpi/ic_launcher.xml`、`ic_launcher_round.xml`）：
  - `<background>` = `@color/ic_launcher_background` `#FF050F20`（与源图外圈 Navy 一致）；
  - `<foreground>` = `@mipmap/ic_launcher_foreground`，每个密度一张透明 PNG：108dp 画布，源图等比缩放到 90dp 居中（上下左右各 9dp 透明）；启动器按 72dp 视口裁切后，圆角方块、轨道与纸飞机完整落在圆形/squircle 遮罩内（预览见 `build/perf/icon-options/`，本地忽略）。
  - 移除了 `<monochrome>`（原有旧单色矢量不再匹配新图标；系统开启主题图标时回退正常图标，不做错误着色）。
- **Legacy 图标**（Android 12+ 实际使用自适应图标；保留各密度 raster 作为回退/工具读取）：
  - `mipmap-{mdpi..xxxhdpi}/ic_launcher.webp`：48/72/96/144/192 px，RGBA；裁掉源图外圈 10% 深色留白，使蓝色圆角块填满图标，再套 22% 圆角 Alpha 遮罩；
  - `ic_launcher_round.webp`：同尺寸圆形 Alpha 遮罩；
  - 全部 WebP lossless 保存，保持透明圆角与清晰边缘。
- 删除不再使用的旧模板矢量 `drawable/ic_launcher_background.xml`、`drawable/ic_launcher_foreground.xml`；通知小图标仍为独立 `drawable/ic_status_pulse`，未改动。
- 生成脚本临时放在 `build/perf/generate_icons.py`（已忽略、未入库）；生成预览 `build/perf/icon-options/generated_preview.png`：方形 legacy、圆形 legacy、模拟自适应圆形裁切三者均正确显示新图标。
- 说明：源文件没有提交进仓库；若之后需要重新生成，使用上面的源图 SHA-256 与尺寸（1254×1254、裁边 125px、前景 90/108dp）即可复现。

## 构建与校验

- JVM：**347 tests / 53 suites / 0 failures / 0 errors / 0 skipped**；`lintVitalRelease` 通过、R8 0 警告。
- `aapt2 dump badging` 确认 `versionCode='261227' versionName='1.10.2'`；`verify_apk.py --expect-version-name 1.10.2 --expect-version-code 261227` 对 debug / release / test-signed 均通过；`zipalign -c -P 16` 通过。
- 最终 arm64-only 产物（2026-12-27）：
  - debug `app-debug.apk`：`66,471,748 B`，SHA-256 `6b6399680144603dc79b8f1d618e649af71dc24383aae15fb8b0d04aeef1e0ec`
  - release 未签名 `app-release-unsigned.apk`：`37,882,839 B`，SHA-256 `15556db1cdbbc42477cd9c58842880747ec6c04133e53dab50c0fc20de572177`
  - 实机测试副本 `build/perf/v1.10.2-release-arm64-test-signed.apk`（debug keystore 测试签名，非生产签名）：`37,897,574 B`，SHA-256 `2342bf202be0c255e1de820bc44c7820226539ca9bca63c784993472855a3d70`
- 说明：release 体积较 1.8.1 增加约 270KB，来自各密度透明前景 PNG 与高质量 legacy 图标；无新依赖/无原生库变化。
- 后续 Flux 品牌/急停恢复构建沿用同一套图标并更新了产物；最新哈希以 README「构建与校验」与 [flux-branding-estop-recovery-2026-12-27.md](flux-branding-estop-recovery-2026-12-27.md) 为准。

## 真机验证（Redmi K90 PM / HyperOS OS4.0 / Android 17 / arm64）

安装 `build/perf/v1.10.2-release-arm64-test-signed.apk`（`adb install -r` 覆盖升级，保留原安全确认与配置；`省电策略=无限制` 保留），Fake DG-LAB APP + `adb forward`，无真实 BLE 输出。截图保存在忽略目录 `build/perf/v1.10.2-real/`（个人桌面截图，不入库）：

- **图标**：更新后 HyperOS 桌面立即显示新蓝色纸飞机/轨道图标，无旧绿色模板残留；从桌面点击新图标正常启动应用（`10-home-icon-crop.png`）。系统启动器使用自适应图标遮罩，边缘/圆角正常。
- **版本**：PRE-FLIGHT 标题显示「版本 1.10.2」；`dumpsys package com.motioncontroller` 为 `versionName=1.10.2 versionCode=261227`。
- **文案与新布局**：PRE-FLIGHT 紧凑布局显示正常（连接模式两卡、安全说明单行、7 项自检无需初始滚动）；「查看说明」弹出重写后的六条安全说明，正文完整显示且可读；OPERATION 显示「人体状态」、运行后显示精简后的音量键急停面板；工程 OUTPUT/MOTION 页的新文案（「设备波形由 DG-LAB APP 控制」「三种读数的区别」「ONNX 原始输出」等）正常显示，无截断/溢出。
- **控制链路**：Fake APP 接入后预检就绪 → 进入 OPERATION → 开始控制（`ARMED · V4 control lease active`、通知「控制运行中 · 输出指令 0」）→ 停止控制（通知回「待机」）；运行状态/按钮/指示灯切换正常。
- **E-STOP / 复位**：点击屏幕急停按钮 → 日志 `EMERGENCY STOP（latch persisted; ...）`、通知「急停锁存」；紧急页显示新文案「控制已暂停 / 无法确认设备已停止 / 调整已锁定 / 复位只解除急停，不会自动开始输出」；点「解除急停」弹出重写后的复位确认框 → 确认复位 → `E-STOP RESET COMPLETE`、`待机`、恢复 OPERATION 并显示「急停恢复」提示；未自动 START。
- **收尾**：停止 Fake APP、移除 `adb forward`、恢复 `screen_off_timeout=120000`、`mStayOn=false`、三条动画缩放均为 1；`省电策略=无限制` 保留；应用 PID 28270，最终停在后台待机。

## 边界

- 未用生产 keystore 签名；未测真实 DG-LAB APP + 真实 BLE 物理停止（本轮仍为 Fake APP；`DEVICE UNVERIFIED` 不变）。
- 不同厂商启动器对自适应图标遮罩/缓存行为可能不同；本机 HyperOS 4.0 已实测更新生效。主题图标（monochrome）未提供，开启后使用普通图标。
- 本轮未重测锁屏音量键硬件触发、动画抓帧与静止规则（这些在 Phase 8/9 已验证，本轮仅图标/版本文案与控制/急停回归）。
