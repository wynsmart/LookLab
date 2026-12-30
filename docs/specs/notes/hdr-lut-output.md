# HDR 输出与现有 Rec.709 LUT（讨论笔记）

- 日期：2026-12-29
- 状态：讨论记录；已确认真 HDR，第一版用内置 D-Log→HLG 管线
- 相关：[001 LUT 调色与批量导出](../001-lut-batch-export.md)

## 问题

现有 8 个 LUT 全部是 D-Log / D-Log2 → Rec.709 SDR。它们能否用于 HDR 输出？是否需要另一套 LUT？

## 已确认

- 2026-12-29：HDR 输出必须是**真 HDR**，要利用源 Log 素材的动态范围、保留超出 SDR 的高光层次；路径 B 的 SDR 扩展不满足要求，已排除。
- 2026-12-29：HDR 颜色转换来源定为**应用内置 D-Log→HDR 管线**，HDR 模式不套用现有 Rec.709 SDR LUT；SDR 模式仍使用 LUT。
- 2026-12-29：第一版只支持 D-Log；D-Log2 及其 LUT 后面再说。

## 结论

- 直接用这些 LUT 得到的是 SDR 调色结果（Rec.709 色域、SDR 传递函数、0–1）。要做 HDR 文件，还要在 LUT 后增加一步 SDR → HDR 的输出变换。
- 不需要新 LUT 也能生成合法的 HDR10 / HLG 文件，但这只是把 SDR 结果放进 HDR 容器，不会增加真实动态范围；高光细节已经在 Rec.709 LUT 中被压缩掉。这不满足已确认的要求。
- 要真正的 HDR（利用 D-Log 素材的高光/暗部余量），需要 HDR 输出型 LUT（例如 D-Log → Rec.2100 PQ/HLG）或额外实现 log → HDR 色调映射管线。
- 不能把 PQ/HLG 编码的数据直接送给这些 LUT：它们期望 D-Log 输入，并输出 SDR。

## 三条路径

### A. SDR 输出（现有资产直接可用）

```text
D-Log / D-Log2 → LUT → Rec.709 SDR
```

### B. 现有 SDR LUT + SDR→HDR 输出变换（不满足当前要求）

```text
D-Log → Rec.709 LUT → Rec.709 SDR → 转 BT.2020 色域 → SDR→PQ/HLG 映射 → 10-bit 编码 + HDR 元数据
```

可以产出 HDR10 或 HLG 文件，但内容仍是 SDR 动态范围。需要定义 HDR 标准、参考白、峰值亮度和扩展算法；界面和说明中不应把它描述成"真 HDR"。

### C. 真 HDR（当前目标：内置 log→HDR 或 HDR-aware 管线）

```text
D-Log → log→HDR 色调映射（保留高光）→ 创作 look → HDR 编码
```

需要 HDR 输出型 LUT，或者自己实现 log→HDR 的色调映射。现有 Rec.709 LUT 不能直接充当 HDR LUT；把旧 LUT 当作 look 复用时需要专门的 HDR 管线设计。

## 参考线索

- DJI 公开了 D-Log 曲线与 D-Gamut 资料：[D-Log / D-Gamut 白皮书（Zenmuse X7）](https://dl.djicdn.com/downloads/zenmuse+x7/20171010/D-Log_D-Gamut_Whitepaper.pdf)、[X9 D-Log / D-Gamut 白皮书](https://dl.djicdn.com/downloads/DJI_Ronin_4D/X9_D_Log_D_Gamut_Whitepaper_I.pdf)。第一版 D-Log→HDR 可以按这些资料实现，但仍需验证。
- [OpenColorIO ACES 配置](https://opencolorio.readthedocs.io/projects/config-aces/en/main/_modules/opencolorio_config_aces/clf/transforms/dji/generate.html)中包含 D-Log / D-Gamut 变换，可作为实现参考；使用前需核对许可证。

- [cnstark/dlog-grader](https://github.com/cnstark/dlog-grader)（MIT）用 D-Log2 的分段反曲线、相机色域到 BT.2020 的矩阵和 HLG OETF，直接生成 HLG HDR，不使用 HDR LUT；它只对 D-Log2 提供 HDR。这说明"内置 log→HDR 管线"在技术上可行，但它不套用 Rec.709 LUT，且曲线系数来自对官方曲线的逆向拟合，需要自行验证。
- 第一版做的是 D-Log，不是 D-Log2；上面这个工具不能直接拿来处理 D-Log，只能作为路线参考。

## 技术原因

- 3D LUT 只描述"输入 RGB → 输出 RGB"的映射；输出是 Rec.709 色域、SDR 传递、0–1 范围，高光被压缩进 SDR 动态范围。
- HDR10 通常是 BT.2020 色域 + PQ 传递 + 10-bit + 静态元数据；HLG 是 BT.2020 + HLG。
- Rec.709 → BT.2020 只是改变色域编码，不会增加颜色；SDR → PQ/HLG 如果不做有意义的扩展，也只是改变信号编码，不会增加细节。
- 现有 `.cube` 文件头里只有 `LUT_3D_SIZE`，没有输入/输出色彩空间声明；“to Rec.709”只在文件名里。应用需要自己记录或让用户标注每个 LUT 的输入空间和输出空间。

## 对产品的含义

- 目标已定为 C（真 HDR）；B 已排除。
- 颜色转换来源已定为应用内置 D-Log→HDR 管线，HDR 模式不使用现有 Rec.709 SDR LUT；SDR 仍使用 LUT。
- 第一版只做 D-Log；D-Log2 后续。D-Log 的曲线/色域已有官方资料，但仍需实现和验证。
- v0.2.0 已采用 HLG 和固定亮度映射；HDR10 与参数微调后续评估。
- HDR 与 SDR 的 look 不同是已接受的取舍；如果以后还要求 HDR 也保留 LUT look，需要另外设计 HDR-aware 管线。
- 每个 LUT 的输入和输出空间都应能被识别或记录，否则 HDR 模式下容易把 LUT 用在错误的色彩空间上。
