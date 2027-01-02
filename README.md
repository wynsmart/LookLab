# LookLab

面向 Xiaomi 14 Ultra 的 Android 影像调色工作台。当前 v0.4.0 支持 **D-Log / D-Log2 视频批量套 LUT、白平衡调整并导出 SDR / 真 HDR**，并保留应用内自动更新。

![LookLab 自动更新界面](docs/screenshot.png)

- 包名：`com.wynsmart.looklab`
- 最低系统：Android 8.0（API 26）
- 目标系统：Android 15（API 35）
- GitHub：<https://github.com/wynsmart/LookLab>

## 当前功能（v0.4.0）

### 调色与导出

- **LUT 库**：从系统文件选择器导入外部 `.cube` 文件，支持 D-Log / D-Log2 → Rec.709 SDR、33³ 与 65³ 的 3D LUT；可查看、选择和删除。输入类型按文件名识别并显示，D-Log M 等类型继续拒绝并说明。
- **白平衡**：工作台和预览对话框提供色温、色调和重置。源素材带有可信且一致的 Kelvin 元数据时使用绝对目标 K（2000–10000K，50K 步进），否则使用相对调整（色温 -100～+100、色调 -100～+100，0 为原片）。一个批次使用同一组白平衡；批次模式或源色温变化时重置并提示。调整在线性光中执行，预览、SDR 与 HDR 导出使用同一组参数。
- **D-Log / D-Log2 视频**：一次添加多个同一 Log 类型的视频，读取并显示分辨率、帧率、码率、编码、时长、音频、拍摄时间和 Log 类型。同一批次只允许一种 Log 类型，混入另一种时被拒绝并说明；其他 Log 或未识别素材不会进入批次。
- **预览**：SDR 预览使用输入类型与批次匹配的 LUT；HDR 预览按素材类型使用内置 D-Log → HLG 或 D-Log2 → HLG 管线。支持拖动时间定位到不同帧，不支持实时播放。
- **SDR 导出**：使用匹配的 LUT，输出 Rec.709 SDR、HEVC/H.264 硬件编码。LUT 输入类型与批次不一致时会明确警告并阻止预览/导出。每个视频保留自己的分辨率、帧率、时长、视频流平均码率和音频；码率优先使用 CBR，设备不支持时回退 VBR。
- **真 HDR 导出**：使用内置 D-Log 或 D-Log2 → HLG 管线，不使用 SDR LUT；输出 10-bit HEVC Main10、BT.2020、HLG。D-Log2 使用 DJI DCTL 的 D-Log2 / D-Gamut2 变换和参考 HLG 管线。设备没有 HEVC Main10 HDR 编码器时，HDR 选项会在导出前禁用并说明原因。
- **批量任务**：逐项显示进度、状态和失败原因；支持取消、失败重试；单项失败不影响其他视频；完成后显示编码、码率模式、目标码率和实际码率。
- **源参数只读**：导出确认界面只能确认源参数，不提供分辨率、帧率、比特率、编码器或质量选项。
- **输出安全**：不修改源文件；不覆盖已有成片；失败或取消不留下半成品。
- **竖屏方向**：带旋转标记的竖屏视频导出后方向正确，画面内容不会侧翻（v0.3.1 修复）。
- **元数据保留**：成片保留源视频的拍摄时间（写入 movie/track/media header）、旋转矩阵、DJI 相机元数据和 `udta` 中的封面/缩略图等内容；`com.dji.camera.ColorGammaSxS` 会更新为 `Rec.709` 或 `Rec.2100 HLG`。白平衡绝对模式会同步更新成片的白平衡标签，相对模式有调整时移除旧标签；原视频不变。音频原样复制。
- **输出位置**：`DCIM/LookLab`（Android 10+ 通过 MediaStore 写入，并保留 MediaStore 的拍摄时间字段）。此前版本写入 `Movies/LookLab` 的旧文件不会自动迁移。
- **设置页**：显示当前输出目录，可通过系统文件夹选择器自定义，或一键恢复默认；自定义目录的访问权限会持久化，只影响之后的导出。

命名规则：

- SDR：`<原名>_<LUT名>_SDR.mp4`
- HDR：`<原名>_HDR.mp4`
- 同名时自动追加 ` (2)` 等序号，不覆盖已有文件。

### 自动更新

- 启动时自动检查 GitHub 上的最新 Release，也可以手动检查。
- 有新版本时显示版本号，下载 APK 并显示进度。
- 下载完成后用 Release 里的 `.sha256` 文件校验 APK。
- 校验通过后交给 Android 系统安装器；首次更新需要允许 LookLab 安装未知应用。
- 深色 / 浅色主题。

> Android 不允许普通应用静默更新自己，所以更新流程中的最后一步始终需要在系统弹窗里确认。

## 当前版本范围与限制

- 视频支持 **D-Log 与 D-Log2**；D-Log M 及其他 Log 类型暂不支持。同一批次只允许一种 Log 类型，并使用一个匹配的 LUT。
- LUT 支持 **D-Log / D-Log2 → Rec.709 SDR** 的 **33³ 与 65³** `.cube`。输入类型按文件名识别；文件名未标注类型的旧 LUT 继续按 D-Log 使用，界面标记为“D-Log（未标注）”。
- HDR 采用 **HLG**；HDR10 不在 v0.4.0 中，保留为未排期候选。HDR 输出不使用 Rec.709 LUT。
- D-Log2 HDR 的最终观感与 4K HEVC Main10 真机导出需要在 Xiaomi 14 Ultra 上验证；模拟器只验证了识别、队列规则和 SDR 链路。
- 白平衡已通过单元测试和模拟器 SDR 导出验证；真实 DJI 4K 样片与真 HDR 导出中的白平衡观感仍需在 Xiaomi 14 Ultra 上验证。
- **批量导出目前需要保持应用在前台**；后台持续任务和通知栏进度还未实现。
- 8-bit D-Log / D-Log2 源视频可以选择 HDR，但界面会提示高光层次和渐变受源素材限制；真 HDR 建议使用 10-bit Log。
- 其余基础调色（曝光、对比度、饱和度、LUT 强度、曲线等）和 RAW 照片不在 v0.4.0 范围内。
- 厂商私有 data 轨道不保留；`udta` 中的封面图和缩略图会保留。
- 音频当前只做原样复制（目标素材为 DJI 常见的 AAC）；未实现其他音频编码的转码回退。

## 技术实现

- 硬件视频解码与编码：`MediaCodec`（优先 HEVC，必要时回退 H.264；HDR 固定 HEVC Main10）。
- 码率控制：目标为源视频流平均码率，优先 CBR，CBR 不可用时回退 VBR；任务卡片显示目标与实际码率。
- 调色：OpenGL ES 3.0 零拷贝管线：解码到 `SurfaceTexture`，GPU 着色器做 3D LUT 或按实际 Log 类型做 D-Log / D-Log2 → HLG 变换，再写入编码器输入 Surface。
- 白平衡：在 Log 解码后的线性光中应用色温 / 色调增益，SDR 回写 Log 后走 LUT，HDR 再走 D-Gamut / D-Gamut2 → BT.2020 → HLG；CPU 预览与 GPU 着色器共用同一组增益。
- LUT：33³ 与 65³ 3D 纹理，线性采样；D-Log → HLG 使用 DJI 公开的 D-Log / D-Gamut 资料，D-Log2 → HLG 使用 DJI DCTL 的曲线与 D-Gamut2 矩阵，以及公开参考实现中的 HLG 增益/色调映射参数。
- 元数据：导出完成后重写 MP4 容器，保留源时间、旋转、`udta` 与 DJI mdta 标签；必要时同步修正 `stco`/`co64` chunk offset。
- 单元测试覆盖 `.cube` 解析（含 65³）、D-Log / D-Log2 反曲线与正向曲线、D-Gamut2 矩阵、HLG OETF、基础色彩数学、白平衡方向与亮度归一化、批次白平衡模式与导出标签规则；LUT 输入类型推断、批次单一 Log 与 SDR/HDR 的 LUT 匹配规则也有单测。

## 自动更新流程

1. 应用请求 `https://api.github.com/repos/wynsmart/LookLab/releases/latest`。
2. 比较 Release tag（去掉前缀 `v`）与 `BuildConfig.VERSION_NAME`。
3. 发现新版本后，下载 Release 中的 `LookLab_<version>.apk` 和 `LookLab_<version>.apk.sha256`。
4. 校验 SHA-256，通过后创建 `PackageInstaller` session。
5. 系统弹出安装确认，安装完成后覆盖旧版本。

更新依赖公开仓库的 Release 资产，因此仓库必须保持公开，且每个 Release 需要同时上传 APK 与 `.sha256` 文件。

## 开发环境

这台机器使用：

- JDK 17：`/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`
- Android SDK：`/opt/homebrew/share/android-commandlinetools`
  - `platforms;android-35`
  - `build-tools;35.0.0`
  - `platform-tools`
- Gradle Wrapper 8.11.1、Android Gradle Plugin 8.7.3、Kotlin 2.0.21
- UI：Jetpack Compose + Material 3

`scripts/env.sh` 会自动定位 JDK 与 Android SDK。

## 构建与测试

```bash
source scripts/env.sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Debug APK：`app/build/outputs/apk/debug/app-debug.apk`

模拟器可以验证 SDR 链路、批量队列、预览和元数据；HEVC Main10 HDR 真机编码需要在 Xiaomi 14 Ultra 等设备上验证。

## 发布

首次需要生成发布签名：

```bash
./scripts/setup-signing.sh
```

然后发布版本：

```bash
./scripts/publish.sh 0.4.0
```

脚本会更新 `version.properties`、生成 Release Notes 模板（除非已有 `docs/RELEASE_NOTES_v<version>.md`）、提交并推送代码、构建签名 APK、推送 tag，最后用 `gh` 创建 GitHub Release 并上传：

- `dist/LookLab_<version>.apk`
- `dist/LookLab_<version>.apk.sha256`

非交互模式：

```bash
ASSUME_YES=1 ./scripts/publish.sh 0.4.0
```

### 签名注意

- 发布密钥：`~/.android/keystores/looklab_release.jks`
- 凭据：项目根目录的 `keystore.properties`（已被 `.gitignore` 忽略）
- 这两个文件不会提交到 GitHub，请立即备份。
- 用户安装过的版本必须用同一把密钥签名，否则 Android 会拒绝覆盖安装，应用内更新也就无法继续。
- Debug 构建使用 debug 签名，无法覆盖安装 release 包，只能用于开发验证。

## 目录结构

```text
app/src/main/java/com/wynsmart/looklab/
  MainActivity.kt                 Compose 入口
  LookLabApplication.kt           持有 UpdateManager
  InstallResultReceiver.kt        接收系统安装结果
  update/UpdateManager.kt         GitHub Release、下载、校验、安装
  lut/                            .cube 解析、LUT 模型与存储
  media/                          视频参数探测、MP4 元数据读取与回写
  color/                          D-Log / D-Log2 / HLG 色彩数学
  export/                         MediaCodec + OpenGL 导出引擎、预览、输出发布
  settings/                       应用设置（输出目录与持久化权限）
  workbench/                      调色工作台状态与任务队列
  ui/                             Compose 界面
    LookLabApp.kt                 导航、文件选择、对话框
    WorkbenchScreen.kt            工作台、LUT 库、预览、任务页
    SettingsScreen.kt             设置页与输出目录
    UpdateScreen.kt               更新界面
    LookLabTheme.kt               配色
    LookLabMark.kt                三乘三色块标识
scripts/
  env.sh                         JDK / Android SDK 定位
  setup-signing.sh               生成发布签名
  build-release.sh               构建签名 APK + SHA256
  publish.sh                     版本号、tag、GitHub Release
docs/
  RELEASE_NOTES_TEMPLATE.md      Release Notes 模板
  RELEASE_NOTES_v0.2.1.md        v0.2.1 发布说明
  RELEASE_NOTES_v0.3.0.md        v0.3.0 发布说明
  RELEASE_NOTES_v0.3.1.md        v0.3.1 发布说明
  RELEASE_NOTES_v0.4.0.md        v0.4.0 发布说明
  specs/                         spec、路线图和实现验证记录
version.properties               版本号唯一来源
```

## 规划

功能规划以 spec 形式维护在 [docs/specs](docs/specs/README.md)，先确认需求和验收标准，再进入实现。当前文档：

- [000 产品概览](docs/specs/000-overview.md)
- [001 LUT 调色与批量导出](docs/specs/001-lut-batch-export.md)
- [002 D-Log2 支持](docs/specs/002-dlog2-support.md)
- [003 白平衡调整](docs/specs/003-white-balance.md)
- [版本路线](docs/specs/ROADMAP.md)
- [v0.2.0 实现与验证记录](docs/specs/notes/v0.2.0-validation.md)
- [v0.2.1 码率控制修复与验证记录](docs/specs/notes/v0.2.1-validation.md)
- [v0.3.0 D-Log2 实现与验证记录](docs/specs/notes/v0.3.0-validation.md)
- [v0.4.0 白平衡实现与验证记录](docs/specs/notes/v0.4.0-validation.md)
- [竖屏旋转导出 bug 修复记录](docs/specs/notes/portrait-rotation-fix.md)

后续可以继续加入：其余基础调色、HDR10、D-Log M、面向 Xiaomi 14 Ultra 的拍摄与色彩工作流、预设分享与云同步。
