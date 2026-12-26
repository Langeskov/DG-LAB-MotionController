# 运动模型更新记录（2026-12-26）— 新录制数据 + 三分类语义

> 范围：`Motion-ml/` 数据审计/训练/导出 + Android 端类别契约/映射 + 模型资产。
> 结论先行：**新数据没有带来可证明的精度跃升；本次更新的主要收益是把模型/App 契约改成控制真正需要的
> 三分类：`STATIONARY(人静止，含 CAR/TRAIN，载具可行驶) / WALKING / CYCLING`，并用全部合规数据重训、导出。**

---

## 1. 数据审计：这次到底新增了什么

`python tools/data_qa.py`（32 个 raw 会话 + 2 个 quarantine）。旧文档（2026-11-06）口径是 27 个候选、
22 个可用、20,000 个 50Hz 窗口；现在 raw 有 32 个候选，新增 5 个会话：

| 新会话 | QA | 50Hz 窗口 | 关键指标 | 是否进训练 |
|---|---|---:|---|---|
| `WALKING_20261031_150840` | PASS | 534 | 27,133 IMU 行；中位 4.54 km/h；真正的新增步行 | 是 |
| `CAR_20261106_084455` | WARN | 1,221 | 中位 27.58 km/h；CAR 站停帧 29%>20%；无定位 0.14% | 是（WARN 保留） |
| `CAR_20261106_113244` | PASS | 1,093 | 中位 33.01 km/h；无定位 0.15% | 是 |
| `CAR_20261217_164558` | PASS | 3,143 | 中位 43.16 km/h；无定位 0.06%；新增长途汽车 | 是 |
| `CAR_20261217_164437` | FAIL | 10（不计） | 仅 613 行 / 12.1s；停车且 `gps speed=0`，CAR 站停 100% | **否，QA 拒训** |

- 新增可用：**4 个会话 / 5,991 窗口（+30.0%）**；其中 **5,457 个是 CAR，只有 534 个 WALKING**，
  **没有新增 CYCLING、STATIONARY、TRAIN**。
- `CAR_20261217_164437_meta.json` 的录制器自评 `qaVerdict="PASS"`，但训练侧契约审计给出 FAIL：
  `ROWS_TOO_FEW 602<3000`、`DURATION_TOO_SHORT 12.0s<60`、`CAR_STANDING 100%>20%`。两套 QA 口径不同，
  **以训练侧 `session_qa.evaluate_aligned` 为准**；该会话保留在 raw 未删除，门禁自动跳过。
- 新 4 个可用会话 `raw_duplicate_ratio=0`，是修复后录制器的干净数据；其余旧会话有 10–54% 修复前重复时间戳
  （旧数据走 `repair_duplicate_timestamps` 展开，仅报告不作门禁）。

当前 QA 可用全集（PASS+WARN）**26 个会话 / 25,991 窗口**（PASS 12 / WARN 14 / FAIL 6；quarantine 2 个不计）：

| 原始标签 | 可用会话 | 可用窗口 | 三分类目标 |
|---|---:|---:|---|
| CAR | 11 | 19,457 | 0 STATIONARY（人静止/载具） |
| STATIONARY | 2 | 885 | 0 STATIONARY |
| TRAIN | 2 | 2,194 | 0 STATIONARY |
| WALKING | 5 | 1,631 | 1 WALKING |
| CYCLING | 6 | 1,824 | 2 CYCLING |
| **合计** | **26** | **25,991** | 0: 22,536 / 1: 1,631 / 2: 1,824 |

---

## 2. 旧文档记录的问题 → 这次怎么处理

| 旧文档问题（位置） | 这次的处理 |
|---|---|
| `README.md` / `experiments.md`：瓶颈是数据覆盖；STATIONARY 仅 2 会话、TRAIN 仅 2 会话，F1 方差大 | 新数据仍没有补这些类。按用户语义把 STATIONARY/CAR/TRAIN 合并为 0 后，原短板变为占 86.7% 的 REST 类；剩余短板是 WALKING(6.3%)/CYCLING(7.0%) |
| `Motion-ml/README.md`：主错误块 CAR→CYCLING、WALKING→CAR、TRAIN→STATIONARY | 三分类下前两者中跨 REST 内部的混淆（CAR/TRAIN/STATIONARY 互错）不再影响输出；旧模型把 5 类概率按组求和后，新数据上 556 个 CAR→STATIONARY/TRAIN 错误全部消失 |
| 数据契约：CAR/TRAIN 站停必须切 STATIONARY，否则 `CAR_STANDING/TRAIN_STANDING` WARN | 三分类目标下 CAR/TRAIN 的任意帧都映射到 REST=0，站停未切标签不再改变训练目标；原始帧标签、QA 与审计保持原口径不变（只影响 5 类诊断/未来重标注）。旧的 `--label_scheme 5class` 仍保留 |
| QA FAIL：无 GNSS/时长不足/采样率低/重复时间戳 | 不手工改数据；训练前仍按 `session_qa` 门禁自动拒训 6 个 FAIL（含新的 12 秒 CAR） |
| 训练侧技巧（dropout/L2/增强/EMA/warmup/hidden128）已系统排查无效 | 不重复堆技巧；只做语义合并这一项结构性调整，并对照未加权/类别加权，不加增强/EMA |
| 映射层旧 REST 规则只否定 CAR/CYCLING（TRAIN 车厢安静不能否定） | 三分类无 CAR/TRAIN 输出；默认 `classBase=[0,10,20]`，REST 不再给强度；保留 `CYCLING→STATIONARY`（安静却判骑行）矛盾消除，`restOverrideClasses={CYCLING}`。未把 WALKING 纳入强制覆盖（无充分离线证据） |
| 自动偏好旧 5 类 `classBase` 持久化在 `mapping_json` | `MappingJson` 校验 `classBase.size==MotionClass.entries.size`：旧 5 项配置自动回退三分类默认值 `[0,10,20]`，不会越界；旧 `restOverrideClasses` 中 CAR=3 被过滤 |

---

## 3. 新契约

- **原始标签不变**：`STATIONARY/WALKING/CYCLING/CAR/TRAIN` 仍是录制/QA 的合法帧标签；`LABEL_MAP` 仍是原 5 个 ID。
- **训练目标方案** `dataset.session_dataset.LABEL_SCHEMES`：
  - `3class`（`train.py`/`cv.py` 默认）：`STATIONARY=0, CAR→0, TRAIN→0, WALKING=1, CYCLING=2`，类别名
    `["STATIONARY","WALKING","CYCLING"]`；**顺序保留旧 0/1/2**。
  - `5class`：原五类，向后兼容（旧 checkpoint 仍可按此加载/评估）。
- **新 ONNX 契约**：输入 `input: float32 [batch,150,24]`（特征顺序/公式/golden 完全未改，仍已标准化）；
  输出 `output: float32 [batch,3]` logits（端上 softmax）。
  旧模型 `[batch,5]` 不能直接喂给新 App：`MotionClassifier` 会检查输出类别数必须为 3，不匹配则报错而不是把 3 个 logits 错配到 5 类。
- **强度映射默认**：`STATIONARY(含静止/汽车/火车/地铁)=0`、`WALKING=10`、`CYCLING=20`；`manualOffset`/EMA/去抖/slew/安全上限均未改。

---

## 4. 对比实验与结果

### 4.1 实验口径

- 数据：`tools/data_qa.py` 相同口径，50Hz 重采样、>200ms 断段不跨窗、150 帧窗 / stride 50、丢弃 `yaw,pitch,roll`；
  仅在训练折上拟合 StandardScaler。软硬件：RTX 3060 Laptop 6GB / PyTorch 2.13.0+cu130。
- 模型：`motion_encoder`，hidden=64，2 层，dropout 0.3，**103,876 参数**（5 类头是 104,006）；
  Adam lr 1e-3，cosine warmup，batch 64，最多 60 epoch，按验证 macro-F1 选最优，早停 patience10 / 最少15 轮。
- 旧模型：仓库随 App 发布的 `exported/motion_motion_encoder.onnx` + `scaler.json`（2026-10-29），权重/
  资产已备份到 `Motion-ml/checkpoints/legacy_5class_20261029/`。它是 5 类输出，做三分类比较时把属于同组的
  原始类概率**求和**（概率边缘化）后再 argmax；不是简单把 argmax 后的 5 类标签查表。

### 4.2 旧 5 类 ONNX 在新增数据上的回放（旧模型没见过这些会话）

| 评估集 | 窗口 | 旧模型原始 5 类 acc | 按用户语义合并 3 组后 acc |
|---|---:|---:|---:|
| **新录制 4 个可用会话** | 5,991 | **90.69%** | **99.97%**（仅 2 个 WALKING→REST） |
| 旧 22 个可用会话（回放，多数是旧模型训练数据，仅参考） | 20,000 | 92.63% | 94.74% |
| 当前全部可用（含新旧，非严格 OOF） | 25,991 | 92.18% | 95.94% |

- 新数据上旧模型的原始错误：CAR 5,457 个中 197→STATIONARY、359→TRAIN，WALKING 534 个中 2→CAR。
  这 556 个 CAR 错分在合并后全部属于正确的 REST；只剩 2 个 WALKING 漏判。
- **结论：用户提出的「非 WALKING/CYCLING 都视为人静止/载具」对旧模型 already 非常有效**；新录制容易，
  旧模型经输出分组后在新数据上几乎满分，不能用它来证明新训练更好。

### 4.3 「只用旧数据训练」对新增会话的严格留出

3 类模型只训练旧 22 个可用会话（实际选内部验证 4 个后 18 个训练会话/19,272 窗口），新 4 会话从未参与训练/选 epoch：

| 指标 | 旧 ONNX 分组 | 新 3 类（仅旧数据训练） |
|---|---:|---:|
| 新 5,991 窗口 acc | **99.97%**（2 错） | 99.78%（13 错） |
| CAR 3 个新会话 | 100% | 100% |
| `WALKING_20261031_150840` | 99.63% recall | 97.57%（13 个判 REST） |

**结论：仅靠新数据从旧数据重训，没有超过旧模型；新数据上的提升不可证明，更不能宣称。**
新数据的价值目前主要是增加 CAR 多样性（和一条新步行会话），而非提升新数据准确率。

### 4.4 当前三分类训练（全部 QA 可用数据）的 session 级 3 折 OOF

折分按目标类别分层、以会话为不可拆分单位（同一会话绝不跨训练/验证）。单种子 `seed=42`：

| 方案 | OOF acc | OOF macro-F1 | REST recall | WALKING recall | CYCLING recall |
|---|---:|---:|---:|---:|---:|
| **3 类、普通交叉熵（选中）** | **92.68%** | **0.8104** | **95.13%** | 77.74% | 75.82% |
| 3 类、逆频率 class weight | 92.40% | 0.8141 | 93.43% | **89.09%** | **82.57%** |

未加权逐类：REST P0.966/R0.951/F1 0.9586（support 22,536）；WALKING P0.7935/R0.7774/F1 0.7854（1,631）；
CYCLING P0.6284/R0.7582/F1 0.6872（1,824）。OOF 混淆矩阵行真/列预测：

```
                pred REST  WALKING  CYCLING
true REST            21438      313      785
true WALKING           330     1268       33
true CYCLING           424       17     1383
```

- **未加权被选为部署方案**：acc 更高、REST 召回更高、静止场景被误判为要输出的 WALKING/CYCLING 的次数更少
  （1098 vs 加权 1480）；代价是少数类召回较低。加权把 WALKING/CYCLING 召回提高 11.4/6.8pt，但把 1,150 个 REST
  判成 CYCLING（未加权 785），对「人静止却输出强度」风险更大；且各折逆频率权重波动极大（小样本折 CYCLING 权重 25.5），
  没有稳定收益，因此不部署加权权重。
- **OOF 波动很大**：未加权三折 acc = 80.22% / 99.66% / 93.24%，macro-F1 = 0.766 / 0.950 / 0.503。
  折 0 含难例 `CAR_20260916_143959` 与新/老骑行大段；折 2 最优 epoch=1，模型对未见过的
  `WALKING_20260809_182248` 只召回 37.8%、两个小 CYCLING 会话召回 0%。这再次验证旧文档「单次留出波动大、
  小会话/类别不均衡上限」以及「早期 macro-F1 峰值会冻结欠训练模型」。**OOF 的 92.68% 是配方在未见会话上的
  诚实预期，不是最终权重的成绩；不能把最终模型的留出 val 当 OOF。**
- 旧模型文档的 86.7%±1.8 / macro 0.785±0.033 是**旧数据、5 类原始标签、多种子 3 折**的成绩；与本次 3 类
  OOF 不同任务/不同数据/单种子，**不能直接当同一把尺子比较**。在两边都真正留出的 3 个旧会话
  （`CAR_20260916_143959`、`CYCLING_20260807_083227`、`WALKING_20260809_180043`，3,706 窗口）上：
  旧模型原始 5 类 acc 73.56%，按组边缘化 75.77%；新 3 类候选在这些会话的 OOF acc 约 71.37%。**旧模型在难例上仍更好，
  本次没有证据说新模型整体超过旧模型。**

### 4.5 实际部署的 checkpoint（一次固定 session 留出，不是 OOF）

生产命令用新 `train.py --label_scheme 3class` 重训，`seed=42`；`session_level_split`（按类别/会话数）自动留出：

- 训练 **21 会话 / 20,740 窗口**（含新 `CAR_20261106_084455`、`WALKING_20261031_150840` 等）；
- 验证 **5 会话 / 5,251 窗口**（整段未参与训练，且 scaler 只在训练会话拟合）：
  `CAR_20261106_113244`、`CAR_20261217_164558`（两条新 CAR 整段留出）、`TRAIN_20260926_085528`、`WALKING_20260809_180043`、`CYCLING_20260807_083227`。
- 按 macro-F1 选中最优 **epoch 2**（实际跑到 epoch15 早停；best val acc **99.47%**，macro-F1 **0.9853**）：

| 真实＼预测 | REST(STATIONARY) | WALKING | CYCLING | 召回 |
|---|---:|---:|---:|---:|
| REST（含 CAR/TRAIN，4,502） | 4,502 | 0 | 0 | 100.0% |
| WALKING（407） | 5 | 402 | 0 | 98.8% |
| CYCLING（342） | 23 | 0 | 319 | 93.3% |

  这是固定留出集的点估计，只有 1 个种子；折 0/2 的 OOF 提醒不要把它外推成 99% 级泛化保证。部署权重取的是
  `best_motion_encoder.pth`（epoch 2，val_acc=0.99467）；`final_*` 是同参数但训练脚本记录的最后一轮 val_acc=0.96972，
  不能拿它当 best 指标。

### 4.6 新 App 资产端到端口径回放（非泛化指标）

`tools/validate_e2e.py --onnx app/src/main/assets/motion_encoder.onnx --scaler app/src/main/assets/scaler.json`
（50Hz + 24 维特征 + 新 scaler + 新 ONNX，仅前向）：

- 新 4 可用会话 5,991 窗口：acc **99.93%**，混淆 `[[5455,0,2],[2,532,0]]`（真 REST 中 2→CYCLING，真 WALKING 2→REST）；
  注意这三个 CAR 与那条新 WALKING 中不少窗口属于最终模型的**训练集**，这个 99.93% 只能证明端侧预处理/scaler/ONNX
  集成一致，**不是未见数据准确率**；旧模型未见过这 5,991 窗口的分组 acc 99.97% 仍略高。
- 默认每原始类取首个可用会话（`validate_e2e.py` 无 `--sessions`）：1,807 窗口 acc 98.06%，
  REST recall 99.3% / WALKING 98.8% / CYCLING 93.3%（样本仅取前几个会话，仅作冒烟）。
- `verify_onnx.py`：opset18；输入 `['batch_size',150,24]`、输出 `['batch_size',3]`；PyTorch vs ORT 在 batch
  1/2/3/8/32 最大绝对误差 <1e-4（日志 `runs/update_20261226/verify_onnx.log`）；全部 25,991 QA 可用窗口（含训练会话）
  PyTorch/ONNX 预测一致率 **100.000000%**，训练集回放 acc 99.00%。

---

## 5. 产生的文件（最终资产）

| 文件 | 说明 |
|---|---|
| `app/src/main/assets/motion_encoder.onnx` | 新三分类 ONNX，611,688 bytes，SHA-256 `8DCD86976097313ECBD2F2EC68A802813F854481553AC5876984F98504D0553E` |
| `app/src/main/assets/scaler.json` | 新训练会话拟合的 24 维 scaler（mean/scale 已变；`labelScheme="3class"`，`labelMap={STATIONARY:0,WALKING:1,CYCLING:2}`），来源 `motion_motion_encoder.pth` |
| `motion_encoder.onnx`（仓库根） | 同一新 ONNX 副本（旧工具默认路径），同一 SHA-256；不再保留 5 类旧资产于此 |
| `Motion-ml/checkpoints/best_motion_encoder.pth` | 新部署权重，1,416,529 bytes，SHA-256 `FF7D1051DDFFF073F76ED3F1F098ED855FD13AB73B0BA402F9587F1D4D9360F0`；带 `output_size=3,label_scheme="3class",class_names,label_map` |
| `Motion-ml/checkpoints/final_motion_encoder.pth`、`metrics_motion_encoder.json` | 同次生产运行产物；metrics 是 epoch2 best 的验证报告 |
| `Motion-ml/exported/motion_motion_encoder.pth` | 纯权重+scaler+新 label 元数据，557,666 bytes，SHA-256 `DDFBBDCD2CF3F9DC07B401ADDDEC1C0EE98246DE8E5E4893BD08BF4CE5A2F34A` |
| `Motion-ml/exported/motion_motion_encoder.onnx` | 与新 App 资产逐字节一致 |
| `Motion-ml/checkpoints/legacy_5class_20261029/` | 旧 5 类 checkpoint/exported onnx/pth/scaler/指标完整备份，可回滚 |
| `app/build/outputs/apk/debug/app-debug.apk` | 模型更新时点构建：66,139,262 bytes，SHA-256 `C3EE5A46A569F6462B6E9328B97E100312DE222EFA5BD0960BD1772221DAB1E4`（当时 version 1.0/1）。**Phase 7 已重建 1.7.0/261226：最终 debug 66,122,882 bytes，SHA-256 `a3593fc63cf83994a9a09df3a1e00d33aef72ff05d507fb18c368cd2ee67f69a`；完整 R8 release 37,566,951 bytes，SHA-256 `e72c6b9e1318e8ef7cd1ce9b6f08edf574380370a693a4efc37ed9147390a89e`；见 `docs/phase7-release-hardening.md`。** |

临时实验证据（`Motion-ml/runs/update_20261226/`，被 `.gitignore` 忽略，不是运行时依赖）：
`cv3_unweighted_s42.json`、`cv3_weighted_s42.json`、`holdout3_unweighted_s42.json`、`old_onnx_eval.json`、
`train_final_80/`、各训练/验证日志、`baseline_20261226/`。

---

## 6. 代码改动

- `Motion-ml/dataset/session_dataset.py`：`LABEL_SCHEMES`/`resolve_label_scheme`；`MotionWindowDataset`、
  `build_session_dataset`、`build_per_session_windows` 支持 `label_scheme="5class"|"3class"`；原始 QA/帧标签不变。
- `train.py`/`cv.py`：新增 `--label_scheme`（默认 `3class`），动态类别数/名称/报告；checkpoint 写入
  `output_size/label_scheme/class_names/label_map`；`cv.py` 按目标类别分层。
- `export.py`/`evaluate.py`/`models/__init__.py`/`verify_onnx.py`：按 checkpoint 元数据构建 3 类头并导出/评估；
  导出保持 opset18、`dynamo=False` 动态 batch；`verify_onnx.py` 用 checkpoint scaler 做真实数据一致性核对。
- `tools/extract_scaler.py`：导出新 scaler 的 `labelScheme/labelMap`；`tools/validate_e2e.py`：从 scaler.labelMap
  读取输出类别数，三分类时把原始 CAR/TRAIN 窗口真值并入 REST 后计算混淆矩阵/召回。
- Android：
  - `MotionPipelineApi.kt` `MotionClass` → `STATIONARY/WALKING/CYCLING`；`MotionClassifier.CLASS_COUNT=3`，
    输出类别数严格校验=3，输出缓冲复用仍无额外分配；
  - `MotionIntensityMapper.kt` 默认 `classBase=[0,10,20]`、`restOverrideClasses={CYCLING}`、注释/文案同步；
  - `MappingJson.kt` 旧 5 项 classBase 自动回退三分类默认；i18n 中/英 rest 规则说明同步；
  - 更新/改写对应 JVM 测试（映射、人工接管、JSON 迁移、QuickControl、OperationSlices 等）以三分类为契约。
- `dataset/test_label_scheme.py`：新增标签方案契约测试（原 `test_session_qa.py` 32 个仍全绿）。

---

## 7. 验证与限制

- **Android**：`:app:testDebugUnitTest` → 48 suites / **323 tests / 0 failures / 0 errors / 0 skipped**；
  `:app:assembleDebug` 成功（新 APK 66,139,262 bytes）。APK 未安装到真机/模拟器，**未做真实传感器/实时 UI/设备联调**；
  本轮只验证离线数据、ONNX 数值/一致性、Kotlin 单测与 APK 打包。
- **原 `.venv` 在本机不可用**（`pyvenv.cfg` 指向不存在的 `C:\Users\EDY\...\cpython-3.11`，uv trampoline 报错）。
  本次用 uv 0.14.0 管理的 Python 3.11.18 + 原 `.venv/Lib/site-packages` 的 CPU torch 2.13.0 起步，再把
  PyTorch 2.13.0+cu130、onnx 1.24.0、onnxruntime 1.32.0 装到临时目录运行；未改项目 requirements。复核时需保证
  `PYTHONPATH` 中 CUDA torch 在 CPU torch 之前，且 onnx/onnxruntime extra site 可达。
- **无手机端性能数据**：新模型输出3类、参数量103,876（比旧少130），单次推理耗时未测；ONNX 动态 batch 已验证。
- **不要过度解读**：最终 held-out val 99.47% 是单一划分且模型选 epoch；3 折 OOF 92.68% 且折间波动大；
  新数据没有新增 CYCLING，未加权 OOF CYCLING F1 0.687、WALKING 0.785 仍是短板；REST 被误判成 CYCLING/WALKING
  的 false positive 在 OOF 仍有 1,098/25,991（4.22%）。若要继续提高，优先补 **不同手机放置/速度/路况的 WALKING、
  CYCLING** 以及难例 `CAR_20260916_143959` 类似场景，而不是继续堆 CAR；并考虑多种子配对 CV / 早期峰值问题的
  训练策略（本轮单种子，未做显著性结论）。
- **回滚**：把 `Motion-ml/checkpoints/legacy_5class_20261029/` 的 5 类 onnx/pth/scaler 复制回 `app/src/main/assets/`
  （旧资产需配套旧 App 代码/5 类契约），本次 App 代码已迁到 3 类，不能只换回 ONNX 不改代码。

---

## 8. 复现命令（在已就绪的 Python 3.11 + torch 环境；本机实际用了下面的等价参数）

```powershell
# 0) 审计（任意带 numpy/pandas/sklearn 的 Python；FAIL 返回码1属预期）
& 'C:\ProgramData\anaconda3\python.exe' tools\data_qa.py --json build\qa_report_20261226.json

# 1) 三分类重训（核心默认已改为 3class；生产用 RTX3060 + torch2.13.0+cu130，约230s）
cd Motion-ml
python train.py --model motion_encoder --label_scheme 3class --data_dir data/raw `
  --epochs 60 --batch_size 64 --split_mode session --select_metric macro_f1 `
  --target_hz 50 --min_source_hz 20 --drop_features yaw,pitch,roll --seed 42 --no_tensorboard
# 复现对比实验（可选）：python cv.py --label_scheme 3class --model motion_encoder --folds 3 --seed 42 --target_hz 50 --drop_features yaw,pitch,roll --out cv_result.json

# 2) 导出 + scaler + 验证
python export.py --checkpoint checkpoints\best_motion_encoder.pth --output_dir exported --onnx
python verify_onnx.py
cd ..
python tools\extract_scaler.py --checkpoint Motion-ml\exported\motion_motion_encoder.pth --out app\src\main\assets\scaler.json
Copy-Item Motion-ml\exported\motion_motion_encoder.onnx app\src\main\assets\motion_encoder.onnx -Force
Copy-Item Motion-ml\exported\motion_motion_encoder.onnx motion_encoder.onnx -Force
python tools\validate_e2e.py --sessions WALKING_20261031_150840,CAR_20261106_084455,CAR_20261106_113244,CAR_20261217_164558
# 3) App：.\gradlew.bat :app:testDebugUnitTest --offline --no-daemon --no-configuration-cache ; .\gradlew.bat :app:assembleDebug ...
```
