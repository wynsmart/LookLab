## LookLab v0.1.0

LookLab 的第一个版本。当前版本只包含自更新能力，后续再逐步加入调色相关的功能。

### 本次内容

- 启动时自动检查 GitHub 上的最新 Release，也可以手动检查。
- 展示当前版本、新版本和检查状态。
- 下载更新 APK，并校验 Release 中附带的 SHA-256。
- 通过 Android 系统安装器完成更新；首次使用需要允许 LookLab 安装未知应用。
- 适配深色 / 浅色主题。

### 安装与更新

- 支持 Android 8.0 (API 26) 及以上，目标版本 Android 15。
- 首次更新时，系统会提示允许 LookLab 安装未知应用。
- 更新包由 GitHub Releases 分发，下载完成后校验 SHA-256 再安装。
