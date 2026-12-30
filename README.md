# LookLab

面向 Xiaomi 14 Ultra 的 Android 影像调色工作台。当前 v0.1.0 只实现了第一个基础能力：**应用内自动更新**。

![LookLab 自动更新界面](docs/screenshot.png)

- 包名：`com.wynsmart.looklab`
- 最低系统：Android 8.0（API 26）
- 目标系统：Android 15（API 35）
- GitHub：<https://github.com/wynsmart/LookLab>

## 当前功能

- 启动时自动检查 GitHub 上最新的 Release，也可以手动检查。
- 有新版本时显示版本号，下载 APK 并显示进度。
- 下载完成后用 Release 里的 `.sha256` 文件校验 APK。
- 校验通过后交给 Android 系统安装器；首次更新需要允许 LookLab 安装未知应用。
- 深色 / 浅色主题。

> Android 不允许普通应用静默更新自己，所以更新流程中的最后一步始终需要用户在系统弹窗里确认。

## 更新流程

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

## 构建

```bash
source scripts/env.sh
./gradlew assembleDebug
```

Debug APK：`app/build/outputs/apk/debug/app-debug.apk`

## 发布

首次需要生成发布签名：

```bash
./scripts/setup-signing.sh
```

然后发布版本：

```bash
./scripts/publish.sh 0.1.1
```

脚本会更新 `version.properties`、生成 Release Notes 模板（除非已有 `docs/RELEASE_NOTES_v<version>.md`）、提交并推送代码、构建签名 APK、推送 tag，最后用 `gh` 创建 GitHub Release 并上传：

- `dist/LookLab_<version>.apk`
- `dist/LookLab_<version>.apk.sha256`

非交互模式：

```bash
ASSUME_YES=1 ./scripts/publish.sh 0.1.1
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
  MainActivity.kt                Compose 入口与启动检查
  LookLabApplication.kt          持有 UpdateManager
  InstallResultReceiver.kt       接收系统安装结果
  update/UpdateManager.kt        GitHub Release、下载、校验、安装
  ui/UpdateScreen.kt             更新界面
  ui/LookLabTheme.kt             配色
  ui/LookLabMark.kt              三乘三色块标识
scripts/
  env.sh                         JDK / Android SDK 定位
  setup-signing.sh               生成发布签名
  build-release.sh               构建签名 APK + SHA256
  publish.sh                     版本号、tag、GitHub Release
docs/
  RELEASE_NOTES_TEMPLATE.md      Release Notes 模板
version.properties               版本号唯一来源
```

## 下一步

当前只有自更新基建。后续可以继续加入：

- LUT / 调色预设的导入、管理与预览
- 面向 Xiaomi 14 Ultra 的拍摄与色彩工作流
- 预设分享、云同步或导出
