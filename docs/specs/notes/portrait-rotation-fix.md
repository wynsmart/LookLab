# 竖屏旋转导出 bug 修复记录

- 日期：2027-01-01
- 状态：已在 v0.3.1 修复并发布（v0.3.0 的 APK 仍包含该问题）

## 现象

竖屏视频（编码尺寸为横屏、通过旋转矩阵标记方向）导出后，成片仍显示为竖屏，但内容被旋转了 90°。

## 原因

Android `MediaCodec` 在 Surface 输出模式下会自动应用 `MediaFormat.KEY_ROTATION`（API 23+），因此解码到 `SurfaceTexture` 的画面已经被转正；但导出代码用编码尺寸创建编码器，同时 `Mp4MetadataPatcher` 又会把源文件的旋转矩阵复制到成片轨道。旋转被应用了两次：一次在解码后的像素中，一次在成片元数据中。

编码尺寸本身就是竖屏（没有旋转标记）的视频不会触发该问题，所以表现为“有时候”。

## 修复

`VideoExportEngine` 在配置解码器前把 `decoderFormat` 的 `KEY_ROTATION` 设为 0，让解码器输出未旋转的编码画面；成片方向继续由复制到输出轨道的旋转矩阵表示。这样旋转只被应用一次。

## 验证

- 用 ffmpeg 生成 1280×720、24 fps、H.264 的 D-Log2 命名测试片，并写入 90° 旋转标记（显示为 720×1280 竖屏）。
- 模拟器 `looklab_test`（Android 15 arm64，debug 构建）导入并导出 SDR 成片，任务完成。
- 导出成片为 1280×720、旋转标记 90°，与源文件一致；用 `-noautorotate` 取出的未旋转帧与源片同方向（灰度相关系数 0.998），播放器自动旋转后的画面方向正确。
- `./gradlew --no-daemon testDebugUnitTest lintDebug` 与 `assembleDebug` 通过。

## 发布记录

- 2027-01-01 已发布为 GitHub Release：[v0.3.1](https://github.com/wynsmart/LookLab/releases/tag/v0.3.1)，为当前 Latest。
- 版本：`versionName=0.3.1`、`versionCode=5`，tag 指向 `acb9b19`。
- 签名 APK：`dist/LookLab_0.3.1.apk`（9,512,379 字节），SHA-256：`c26671455786ff750f8707b465f108e8a6bb8717bbf7aa284bd59eaf58795a50`。
- GitHub Release 已上传 `LookLab_0.3.1.apk` 与 `LookLab_0.3.1.apk.sha256`。
