# KSU 内测版监控 (KSUBetaWatcher)

监控 **KernelSU 内测版（GitHub Actions CI 构建）** 的 Android 应用：定时检查 `tiann/KernelSU` 的「Build Manager」工作流，发现新构建时提醒，首页列出最近构建，可下载并安装。

界面基于 Jetpack Compose + [Miuix](https://github.com/YuKongA/miuix)（KernelSU 管理器同款组件库），支持深浅色。

## 功能一览

### 首页（主页）
- 绿色状态卡单行显示：`已装 v3.3.1-32761 · 最新 #ci_2765 · 内置 Token`（窄屏自动 13sp 两行）。
- 构建卡片显示 `#ci_<提交数>`、tag 版本号（如 `3.3.1-32768`）、时间、提交说明与中英双语 changelog；失败/无产物构建自动隐藏。
- 已安装 KernelSU 与构建用 commit 哈希比对，标出 `✓ 当前·最新` / `✓ 当前` / `⬆ 最新`，当前版本按钮显示「重装」。
- 未安装 KernelSU 时显示提示卡，仍可下载安装包。
- 下拉刷新（中文字样）；应用在前台时每 60 秒自动静默刷新，回到前台若距上次检查超过 60 秒也会立即刷新。

### 下载与安装
- 点击「下载」弹出百分比进度弹窗，通知栏同步百分比；Android 16+ 使用 `Notification.ProgressStyle` 实时进度（可被系统流体云/超级岛展示），下载由前台服务保活。
- 已接入 **星流·星河岛** 官方 SDK（0.1.3）：
  - 检测到星河岛可用时，进度只走星河岛，不启用系统流体云；
  - 下载中显示胶囊进度环 + 进度卡片；
  - 下载完成结束进度卡并弹出一条**新的**「下载完成，点击安装」岛卡片，点按即可进入安装；
  - 安装完成/失败会在岛上短暂显示结果（约 8 秒）后自动收起；
  - 星河岛未授权/未启用时自动回退系统实时进度；授权开关被关闭也能识别并回退。
- 安装使用 `PackageInstaller` 会话 + 前台透明 Activity 回调，后台下载完成也能拉起系统安装器；应用在后台时额外发「下载完成，点击安装」通知，点击即可安装。
- 安装结果会发通知（成功/失败）；临时 APK 与 Download 里的旧安装包在安装完成后自动清理（公共 Download 副本是否删除可由设置控制）。
- 下载的 APK 另存到 `Download/<下载子目录>/`，命名为 `KernelSU-<版本号>.apk`（如 `KernelSU-3.3.1-32761.apk`）。

### 应用自身更新
- 打开应用自动检查 GitHub Releases 新版本，也可手动「检查更新」；弹窗展示聚合的双语更新日志。
- 下载进度显示在弹窗按钮与通知栏；下载完成后固定发「下载完成，点击安装」通知，点击后完成覆盖安装。
- 版本号规则：`1.3.<构建号>`，versionCode = 130000 + 构建号；仓库根目录 `min_version.txt` 指定最低可用版本，低于它的旧版本启动即弹出不可关闭的强制更新弹窗。

### 后台刷新与保活
- **常驻监控服务** `MonitorService`：默认开启，可设 1~60 分钟；前台服务内循环刷新，另有 `AlarmManager`（可用精确闹钟时用 `setExactAndAllowWhileIdle`）+ `CheckReceiver` 兜底。
- WorkManager 15 分钟周期检查作为第三层兜底；开机后 `BootReceiver` 恢复服务与闹钟；最近任务划掉后尝试重启服务。
- **Root 保活**（可选，一键优化/撤销）：Doze 白名单、`RUN_IN_BACKGROUND` / `START_ACTIVITIES_FROM_BACKGROUND` / `RUN_ANY_IN_BACKGROUND`、退出待机分桶、补通知权限；可写入 `/data/adb/service.d` 开机脚本（KernelSU/Magisk）。

### 权限与设置
- 首次启动引导：通知权限 → 后台运行（电池优化白名单）→ 自启动（跳转各厂商自启动页）→ 锁定后台说明。
- 设置页（Miuix 列表风格）：
  - 通用：拉取条数（1~100，默认 15）、下载代理（`cfgh.ikgy.top`，默认关闭，失败自动回退直连）、后台刷新（开关 + 1~60 分钟间隔）；
  - 下载：GitHub Token（内置/自定义）、下载设置（子目录、安装完成后删除安装包）、检查更新；
  - 权限：通知权限、后台运行、自启动、Root 保活、锁定后台、星河岛展开提示；
  - 关于：应用图标、名称、版本、在 GitHub 查看源码。
- GitHub Token 两种来源：
  - **内置 Token**：以 AES-256-GCM 密文写在 APK 中，选择后只在需要时现解密调用，本机不保存明文；
  - **自定义 Token**：手动填写带 `Actions: read` 权限的 token。
  - 代理下载时：内测包需要鉴权（会携带 token），自更新优先走 release 公开直链不携带 token。

## 构建

工具链：Gradle 9.9.3、AGP 9.5.3（内置 Kotlin）、Compose BOM 2026.12.00、Miuix 0.9.5-rc05、JDK 21、compileSdk 37.2（minor 2）、build-tools 37.0.0、minSdk 33 / targetSdk 34。

```bash
# 本地调试
gradle assembleDebug

# 发布包（需签名参数）
gradle assembleRelease \
  -PappVersionName=1.2.0 -PappVersionCode=150 \
  -PksStoreFile=/path/ksu-release.jks -PksStorePassword=*** \
  -PksKeyAlias=ksu -PksKeyPassword=***
```

## GitHub Actions 自动构建

`.github/workflows/build.yml`：
- push 到 `main`（或手动 `workflow_dispatch`）→ 自动执行 `assembleRelease`，用仓库 Secrets 里的固定 keystore 签名。
- 版本号：`1.3.<run_number-83>`（从 v1.3.0 起），versionCode = `130000 + (run_number-83)`。
- 自动生成中英双语更新日志（提交信息机翻：MyMemory 重试 + Google 兜底）并创建 `build-<run_number>` Release，APK 名为 `KSUBetaWatcher-v<version>.apk`。

## 数据源

- 构建列表：`GET /repos/tiann/KernelSU/actions/workflows/build-manager.yml/runs?branch=main`
- 构建产物：`GET /repos/tiann/KernelSU/actions/runs/<id>/artifacts`（`manager` 产物）
- 版本信息：提交总数来自 `commits?sha=<sha>&per_page=1` 的 `Link: rel="last"`；versionCode = `30000 + 提交总数`；版本前缀取该提交前最近的 tag（如 `v3.3.1` → `3.3.1`）。
- 本应用更新：`GET /repos/touchscale/ksu-beta-watcher/releases`

## 第三方组件与许可

- Miuix（`top.yukonga.miuix.kmp`，0.9.5-rc05）
- 星河岛 SDK 0.1.3：依 PolyForm Noncommercial License 1.0.0，仅限非商业使用；NOTICE 已随应用打包（`assets/ASTRAISLAND-NOTICE.md`）。
