# Specs

LookLab 采用 spec 先行的方式：先把要解决的问题、范围和验收标准写清楚，再进入实现。

## 目录约定

- 文件名：`NNN-kebab-case.md`，编号递增，不复用（例如 `001-lut-import.md`）。
- `000-overview.md` 保留给产品整体方向和版本路线（需要时再写）。
- 每个 spec 只描述一个可独立交付的能力；大型能力拆成多个小 spec。
- 模板见 [TEMPLATE.md](TEMPLATE.md)。

## 索引

| Spec | 标题 | 状态 |
| --- | --- | --- |
| [000](000-overview.md) | 产品概览 | Draft |
| [001](001-lut-batch-export.md) | LUT 调色与批量导出 | In Review |
| [002](002-dlog2-support.md) | D-Log2 支持 | Implemented（已发布；D-Log2 HDR 待真机） |
| [003](003-white-balance.md) | 白平衡调整 | Implemented（随 v0.4.0 发布；真机 HDR / DJI 4K 样片待补） |

版本路线见 [ROADMAP.md](ROADMAP.md)。

## 相关笔记

- [照片套 LUT 的可行性](notes/photo-lut-feasibility.md)：讨论记录，照片能力不在当前阶段范围。
- [HDR 输出与现有 Rec.709 LUT](notes/hdr-lut-output.md)：讨论记录；已确认真 HDR，第一版用内置 D-Log→HLG 管线。
- [v0.2.0 实现与验证记录](notes/v0.2.0-validation.md)：实现范围、模拟器验证结果和待真机验证项。
- [v0.2.1 码率控制修复与验证记录](notes/v0.2.1-validation.md)：CBR/VBR 码率控制修复和实际码率展示的验证。
- [LUT 强度](notes/lut-strength.md)：LUT 混合比例的含义、D-Log 混合的注意事项；规划进基础调色。
- [v0.3.0 实现与验证记录](notes/v0.3.0-validation.md)：D-Log2 支持、模拟器验证结果、发布构建与待真机验证项。
- [白平衡调整](003-white-balance.md)：v0.4.0 首版基础调色；绝对 K 与相对值的选择、批次统一、SDR/HDR 一致性。
- [竖屏旋转导出 bug 修复记录](notes/portrait-rotation-fix.md)：旋转标记被应用两次导致成片内容侧翻的原因、修复与模拟器验证。
- [v0.4.0 白平衡实现与验证记录](notes/v0.4.0-validation.md)：实现范围、自动化测试与模拟器验证结果、待真机项。

## 状态

| 状态 | 含义 |
| --- | --- |
| Draft | 正在写，允许大幅修改 |
| In Review | 待评审，重点确认范围和验收标准 |
| Approved | 已确认，可以开始实现 |
| Implemented | 已按 spec 实现，偏差记录在文末 |
| Dropped | 决定不做，保留原因 |

## 流程

1. 复制模板，填写背景、目标和验收标准，状态设为 `Draft`。
2. 评审时直接修改文档，直到确认范围与验收标准；确认后改为 `Approved`。
3. 实现阶段以 Approved 的 spec 为准；发现需求需要变化时先更新 spec，再改代码。
4. 完成后把状态改为 `Implemented`，在文末记录实现偏差和遗留问题。

## 原则

- **验收标准可验证**：每条都能用操作、数据或测试判断是否满足。
- **明确非目标**：写清楚本次不做什么，避免范围蔓延。
- **聚焦需求**：实现方案留到开发阶段；会影响体验或边界的约束要写明。
- **不设默认期限**：先确认范围，再单独讨论排期。
