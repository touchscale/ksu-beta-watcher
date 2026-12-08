# KSU 内测版监控 (KSUBetaWatcher)

一个用于监控 **KernelSU 内测版（GitHub Actions CI 构建）** 的 Android 应用：检测到新的 CI 构建时发送通知，首页列出最近构建，可一键下载并安装新版本。

## 功能

- 轮询 `tiann/KernelSU` 仓库「Build Manager」工作流在 `main` 分支的构建（GitHub 公开 API，无需登录）。
- 发现新构建时发送系统通知（WorkManager 后台周期检查）。
- 首页列出最近 15 次构建（`#ci_编号` + 提交哈希 + 提交说明 + 时间）。
- 与设备上已安装的 KernelSU 版本做对比：用 commit 哈希匹配，标记「✓ 当前」「⬆ 最新」「⬆ 有更新」。
- 下载：用 GitHub Token 通过 API 拉取该构建的 APK 产物并唤起安装。

## 使用

1. 打开应用，允许通知权限。
2. 菜单 →「设置 GitHub Token」：粘贴一个带 `Actions: read` 权限的 GitHub Token（仅存本机）。
3. 点击某条构建的「下载」即可下载并安装该内测版。

## GitHub Actions 自动构建

仓库已配置工作流 `.github/workflows/build.yml`：
- 每次 push 到 `main` 分支 → 自动编译 debug APK。
- APK 会作为 Actions 产物上传，并在 Releases 创建一个 `build-<编号>` 预发布，可直接下载。

## 技术栈

Kotlin + AndroidX（Material 3 / RecyclerView / SwipeRefreshLayout）+ WorkManager，minSdk 26 / targetSdk 34。

## 数据源

- 构建列表：`GET /repos/tiann/KernelSU/actions/workflows/build-manager.yml/runs?branch=main`
- 构建产物：`GET /repos/tiann/KernelSU/actions/runs/<id>/artifacts`（`manager` 产物即最终 APK）
