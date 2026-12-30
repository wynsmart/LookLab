# 002 — D-Log2 支持

- 状态：Implemented（已发布；D-Log2 HDR 真机验收待补）
- 日期：2026-12-30
- 相关：[001 LUT 调色与批量导出](001-lut-batch-export.md)、[ROADMAP](ROADMAP.md)

## 1. 背景

v0.2.x 只支持 DJI D-Log 视频。Osmo Pocket 4P 支持 D-Log 与 D-Log2 两种 Log，D-Log2 使用新的 D-Log2 曲线和 D-Gamut2 色域，官方提供 D-Log2 → Rec.709 的 33³ 和 65³ LUT。v0.3.0 要把 D-Log2 纳入与 D-Log 相同的批量调色/导出工作流。

2026-12-30 已确认：v0.3.0 只做 D-Log2；HDR10 延后；继续使用 HLG 作为真 HDR 交付格式。默认输出目录 `DCIM/LookLab` 与设置页自定义输出目录已在 v0.3.0 开发期间完成，随本版本发布。

## 2. 目标

1. 导入、识别并显示 D-Log2 视频，SDR 和真 HDR 都能导出。
2. D-Log2 SDR 使用匹配的官方 D-Log2 → Rec.709 LUT，支持 33³ 和 65³。
3. D-Log2 HDR 使用内置 D-Log2 → HLG 管线，不使用 SDR LUT。
4. 同一批次只允许一种 Log 类型；SDR 时 LUT 输入类型必须与批次 Log 类型匹配。
5. D-Log 的已有识别、SDR、HDR、批量、取消/重试、码率、元数据、输出目录行为不回归。

## 3. 非目标

- HDR10 / PQ 输出、HDR 静态元数据（延后，不进入 v0.3.0）。
- D-Log M、HLG 源、其他厂商 Log 的支持。
- 同一批次混合 D-Log 与 D-Log2 并自动切换多个 LUT。
- LUT 强度、曝光、白平衡、曲线等基础调色（v0.4.0）。
- RAW 照片（v0.5.0）。
- 通过 LUT 内部注释或用户手工编辑来判定输入/输出空间；v0.3.0 按文件名推断。
- 新的输出格式、编码参数或质量选项。

## 4. 需求

### 4.1 视频识别与导入

- 优先读取 DJI 元数据 `com.dji.camera.ColorGammaSxS`：包含 `D-Log2` / `DLog2` 判为 D-Log2；文件名含 `D-Log2` / `DLog2` 可作为 fallback。
- D-Log2 视频进入批次，界面显示 `D-Log2`；D-Log 继续显示 `D-Log`。
- 其他 Log（包括 D-Log M）、未识别 Log 的逻辑不变：拒绝并说明原因。
- 视频卡片继续显示分辨率、帧率、码率、编码、时长、音频、拍摄时间；不因 D-Log2 改变源参数继承规则。
- 一段 D-Log2 视频和一段 D-Log 视频出现在同一批次时，后加入的一种被拒绝并说明当前批次 Log 类型，已加入的视频不受影响。
- 只有空批次时才能切换批次 Log 类型；移除全部视频后可以重新开始。

### 4.2 LUT 库

- 允许导入 D-Log 与 D-Log2 → Rec.709 SDR 的 `.cube`，尺寸支持 33³ 与 65³；其他尺寸继续拒绝并说明。
- 输入类型按文件名推断：含 `D-Log2` / `DLog2` 为 D-Log2；含 `D-Log` / `DLog` 且不是 D-Log M 为 D-Log；由其他名称导入的 LUT 按 D-Log 兼容使用，界面标注“D-Log（未标注）”。
- 文件名含 D-Log M 的 LUT 继续拒绝，提示 D-Log M 暂不支持。
- 列表显示名称、输入类型、尺寸；导入/选择后不改写 `.cube` 内容。
- 导入成功提示包含输入类型和尺寸；同名文件不覆盖。
- 导入后自动选中该 LUT，但当当前批次已有 Log 类型且不匹配时不自动选中，并明确说明原因。
- 文件大小上限保持 16 MiB；官方 65³ LUT 可以正常导入和解析。

### 4.3 预览

- SDR 预览必须使用输入类型与批次 Log 类型匹配的 LUT；不匹配或未选择 LUT 时提示并阻止预览。
- HDR 预览按视频的实际 Log 类型使用内置 D-Log → HLG 或 D-Log2 → HLG 管线；不使用 LUT。
- 预览仍为屏幕近似，不代表 HDR 成片最终观感；拖动定位不修改源文件。
- 空批次或 HDR 模式不要求 LUT 输入类型匹配。

### 4.4 SDR 导出

- 使用用户选择的 LUT；批次 Log 类型与 LUT 输入类型不匹配时必须阻止导出并说明双方类型。
- D-Log2 视频直接以 D-Log2 编码 RGB 作为官方 LUT 输入；不先做内置反曲线。
- 输出命名、分辨率、帧率、时长、码率、编码、音频和元数据规则与 v0.2.1 相同；`ColorGammaSxS` 更新为 `Rec.709`。
- 33³ 与 65³ 的结果都可能与 DaVinci Resolve 等工具存在极小的插值差异，以本应用的三线性插值实现为准。

### 4.5 HDR 导出

- HDR 模式不使用所选 LUT，因此不做 LUT 类型匹配。
- D-Log2 HDR 的内置管线：
  1. 按 DJI DCTL 的分段公式把 D-Log2 编码值解码为线性光；
  2. 用 D-Gamut2 → BT.2020 矩阵转换到 BT.2020；
  3. 乘以 0.265 的参考曝光增益；
  4. 以 BT.2020 亮度做从 0.8 开始的软拐点，并做亮度导向的色度压缩；
  5. 对 RGB 应用 BT.2100 HLG OETF，输出 10-bit、BT.2020、HLG、HEVC Main10。
- D-Log HDR 继续使用原有 D-Log 公式与矩阵，不应用 0.265 增益。
- 8-bit 源、没有 HEVC Main10 编码器的设备、编码器回退等行为沿用 v0.2.1。
- HDR 成片元数据 `ColorGammaSxS` 更新为 `Rec.2100 HLG`。

### 4.6 界面

- LUT 卡片、LUT 库、空状态、视频卡片、导出确认、预览说明和任务页不再写死“只支持 D-Log / 33³”。
- 当前批次 Log 类型与所选 LUT 输入类型不匹配时，在 LUT 卡片和导出区域明确显示警告，并禁用 SDR 导出按钮。
- 导出确认页显示实际使用的 LUT 输入类型（SDR）或内置 Log 类型（HDR）。

## 5. 测试素材

素材只保存在本机，不提交到仓库。

### 5.1 D-Log2 视频

来自 Google Drive 文件夹 [AVPFILMS DJI OSMO POCKET 4P FOR DOWNLOAD](https://drive.google.com/drive/folders/1XxMzVMV1K3NHclGUVsyV0Z4IpoL8dr5g)，均为 Osmo Pocket 4P 原始样片：

| 文件 | 大小 | 时长 | 规格 | Log |
| --- | --- | --- | --- | --- |
| `DJI_20260819063435_0156_D.MP4` | 115,412,233 B | 11.011 s | 3840×2160, 23.976 fps, HEVC Main10, ~80.17 Mbps | D-Log2 |
| `DJI_20260819115420_0279_D.MP4` | 84,944,912 B | 8.049708 s | 同上，~80.66 Mbps | D-Log2 |
| `DJI_20260820064654_0388_D.MP4` | 119,905,726 B | 11.302958 s | 同上，~81.10 Mbps | D-Log2 |

另有 5 段同文件夹的 D-Log 样片用于回归。

### 5.2 官方 LUT

来自 DJI 官方 Osmo Pocket 4P LUT 包（支持页 [What models support D-Log mode?](https://support.dji.com/help/content?customId=01700007105&lang=en&paperDocType=ARTICLE&re=CA&spaceId=17) 列出 D-Log 与 D-Log2），本地归档在 `~/Downloads/LookLab-samples/`：

| 文件 | 大小 | SHA-256 |
| --- | --- | --- |
| `DJI OSMO Pocket 4P D-Log2 to Rec.709 V1.0 size33.cube` | 838 KB | `ca19fb2d…d71eb1a1` |
| `DJI OSMO Pocket 4P D-Log2 to Rec.709 V1.0 size65.cube` | 6.3 MB | `fa6537da…57caa9c` |
| `DJI OSMO Pocket 4P D-Log2 to Rec.709 vivid V1.0 size33.cube` | 1.3 MB | `7d66f59d…5bdda830c` |
| `DJI OSMO Pocket 4P D-Log2 to Rec.709 vivid V1.0 size65.cube` | 10 MB | `32b9b49d…006734e` |

65³ 普通版的哈希前缀 `fa6537da3235c281` 与公开记录一致。

### 5.3 模拟器可用测试片

现有模拟器的 `c2.android.hevc.decoder` 不能解码 4K HEVC Main10，也没有 HEVC Main10 HDR 编码器。用 ffmpeg 生成 720p 8-bit AVC、文件名含 `D-Log2` 的小样验证 LUT 加载、65³、输入类型匹配和批次规则；这些样片只用于功能测试，不用于画质验收。

## 6. HDR 标准

- v0.3.0 的真 HDR 交付标准仍是 **HLG**：BT.2020 色域、BT.2100 HLG 传递函数、10-bit、HEVC Main10。
- D-Log2 → HLG 使用内置管线，不依赖 HDR LUT。
- HDR10（PQ、静态元数据）不在本版本，保留在未排期候选。
- HLG 成片是否被 Xiaomi 14 Ultra 相册和其他播放器正确识别为 HDR，必须在真机验证。

## 7. 验收标准

- [x] D-Log2 原片（元数据 `ColorGammaSxS=D-Log2`）被识别并显示分辨率、帧率、码率、编码、时长、音频和 `D-Log2`。
- [x] D-Log 原片继续被识别，原有 SDR 不回归（HDR 真机项仍待验证）。
- [x] 官方 D-Log2 33³ 与 65³ LUT 可导入；列表显示输入类型与尺寸。
- [x] D-Log2 SDR 导出使用 D-Log2 LUT 成功；D-Log SDR 导出不回归（模拟器 720p AVC）。
- [x] 同一批次混入 D-Log 与 D-Log2 时后加入者被拒绝并说明；已加入者保留。
- [x] 当前批次 D-Log2 时选择 D-Log LUT，预览和 SDR 导出被阻止并提示；切换到匹配 LUT 后可继续。HDR 模式不受 LUT 类型影响（代码路径与单测）。
- [ ] D-Log2 HDR 在 Xiaomi 14 Ultra 上可导出为 HLG，被系统和播放器识别为 HDR，播放正常，高光层次优于 SDR 成片。
- [x] 颜色数学单测覆盖 D-Log2 反曲线已知点、D-Gamut2 → BT.2020 行和、D-Log2 HLG 预览范围。
- [x] testDebugUnitTest 与 lintDebug 通过。
- [x] README、验证记录与 release notes 同步；模拟器无法覆盖的项明确列为待真机验证。

## 8. 开放问题与风险

- D-Log2 的 0.265 增益、软拐点和色度压缩来自公开的官方 DCTL 及开源参考实现，需要真机对比确认观感是否合理。
- 模拟器无法验证 4K HEVC Main10 解码与 HDR 编码，D-Log2 HDR 的最终验收依赖 Xiaomi 14 Ultra。
- 65³ LUT 的 GPU 上传为 RGBA16F 3D 纹理（65³×4×2 B ≈ 2.2 MB），需真机确认导出性能和稳定性。
- 未标注输入类型的旧 LUT 继续按 D-Log 使用，可能对 D-Log2 用户产生误导；v0.3.0 通过“未标注”标签和导出不匹配提示降低风险。
- LUT 输入类型只按文件名推断；用户重命名后可能识别错误，后续版本可考虑在 LUT 内记录或手工标注。

## 9. 实现记录

- 已按本 spec 实现；未发现需要改变产品范围的偏差。
- `LutMeta` 增加 `inputLogType` 与 `inputExplicit`；旧 LUT 按文件名推断，未标注的继续按 D-Log 使用。
- D-Log2 HDR 着色器使用 `D-GAMUT2_TO_BT2020`、`DLOG2_HDR_GAIN=0.265`、与 D-Log 相同的软拐点/色度压缩和 HLG OETF；D-Log 路径不应用该增益。
- D-Log2 颜色数学与 GPU 着色器参数均来自 [ACES issue #36](https://github.com/aces-aswf/aces-input-and-colorspaces/issues/36) 引用的 DJI DCTL 和 [cnstark/dlog-grader](https://github.com/cnstark/dlog-grader) 的 MIT 参考实现；属于公开资料推导，不是 DJI 官方白皮书，需真机对比。
- 单元测试共 20 项通过；Lint 通过；Android 15 模拟器验证见 [v0.3.0 验证记录](notes/v0.3.0-validation.md)。
- 发布：用户于 2026-12-30 决定先行发布 v0.3.0，GitHub Release 已创建；原计划的发布前 D-Log2 HDR 真机验收转为发布后待办，尚待补验。模拟器无 HEVC Main10 解码器/编码器，4K D-Log2 的 SDR、HDR 真机导出、HLG 识别与性能尚未验证。
- 遗留：模拟器 720p AVC 上 D-Log2 测试片 CBR 目标 9.2 Mbps、实际 8.0 Mbps；D-Log 测试片达到 9.2 Mbps。33³ 与 65³ LUT 均是 8.0 Mbps，未发现与 LUT 尺寸相关；需真机确认高码率下的表现。
