## LookLab v0.2.0

第一个调色功能版本：支持 D-Log 视频批量套 LUT 导出 SDR，以及内置的 D-Log → HLG 真 HDR 导出。

### 本次内容

- **LUT 库**：从系统文件选择器导入外部 `.cube`，第一版支持 D-Log → Rec.709 SDR、33×33×33 的 3D LUT；可查看、选择和删除。
- **D-Log 视频**：一次添加多个视频，显示分辨率、帧率、码率、编码、时长、音频、拍摄时间和 Log 类型；D-Log2 等不支持的素材会显示原因并被拒绝。
- **预览**：SDR 预览套用所选 LUT；HDR 预览使用内置 D-Log → HLG 管线；支持拖动时间定位到不同帧。
- **SDR 导出**：使用所选 LUT，输出 Rec.709 SDR；优先沿用源视频编码、分辨率、帧率、时长、视频流平均码率和音频。
- **真 HDR 导出**：使用内置 D-Log → HLG 管线，不使用 SDR LUT；输出 10-bit HEVC Main10、BT.2020、HLG。设备没有 HEVC Main10 HDR 编码器时，HDR 选项会在导出前禁用并说明。
- **批量任务**：逐项进度、取消、失败重试；单项失败不影响其他视频。
- **导出界面只读**：只展示并确认源视频参数，不提供分辨率、帧率、比特率、编码器或质量选项。
- **元数据保留**：成片保留拍摄时间、旋转矩阵、DJI 相机标签和 `udta` 中的封面/缩略图等内容；`com.dji.camera.ColorGammaSxS` 会更新为 `Rec.709` 或 `Rec.2100 HLG`；音频原样复制。
- **图标优化**：缩小启动图标中 3×3 色块的内边距，避免被系统圆角 / 圆形遮罩裁切。
- 成片保存到 `Movies/LookLab`，同名自动加序号，不覆盖已有文件。

### 技术说明

- 使用 `MediaCodec` 硬件解码/编码，OpenGL ES 3.0 GPU 着色器完成 3D LUT 或 D-Log → HLG 调色。
- D-Log → HLG 管线依据 DJI 公开的 D-Log / D-Gamut 资料，10-bit HEVC Main10 输出。
- 导出后重写 MP4 容器元数据；如 moov 位于 mdat 之前，会同步修正 chunk offsets。

### 当前范围与已知限制

- 第一版只支持 D-Log（第一代）；D-Log2、D-Log M 及其他 Log 类型后续加入。
- 仅支持 33³ 的 3D `.cube`，并按 D-Log → Rec.709 SDR 使用；65³ 和 D-Log2 LUT 后续加入。
- HDR 第一版采用 HLG；HDR10 后续评估。HDR 输出不套用 Rec.709 LUT。
- 导出期间需保持 LookLab 在前台；后台持续任务和通知栏进度还未实现。
- 8-bit D-Log 可以导出 HDR，但高光层次和渐变会受源素材限制，界面会提示；建议使用 10-bit D-Log。
- 预览为静帧拖动，不是实时播放；HDR 预览是 SDR 显示近似。
- 基础调色和 RAW 照片不在本版本范围。

### 验证说明

- 已在 Android 15 arm64 模拟器验证 SDR 批量导出、预览、音频、拍摄时间、DJI 元数据保留与 `ColorGammaSxS` 更新、输出解码检查。
- 模拟器没有 HEVC Main10 编码器，因此真机 HDR HLG 编码、HDR 标识/播放识别以及 4K 10-bit 素材的实际性能需要在 Xiaomi 14 Ultra 上验证。

### 安装与更新

- 支持 Android 8.0（API 26）及以上，目标版本 Android 15。
- 启动时会自动检查 GitHub 上的新版本，也可以手动点击“检查更新”。
- 首次更新时，系统会提示允许 LookLab 安装未知应用。
- 更新包由 GitHub Releases 分发，下载完成后校验 SHA-256 再安装。
