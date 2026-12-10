package com.ksu.betawatch.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.ksu.betawatch.data.GitHubApi
import com.ksu.betawatch.model.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 用 GitHub token 下载 APK 并触发安装（KSU 构建产物 / 本应用自更新）。
 */
object ApkDownloader {

    fun handle(
        context: Context,
        build: Build,
        token: String,
        onProgress: ((Int) -> Unit)? = null,
        onFinished: ((Boolean, String?) -> Unit)? = null
    ) {
        if (token.isBlank()) {
            Notifications.notifyError(context, "请先在菜单「设置 GitHub Token」里填入 token")
            onFinished?.invoke(false, "缺少 GitHub Token")
            return
        }
        Thread {
            // 星河岛可用时只用星河岛展示，避免同时触发系统流体云
            var systemLive = !AstraIslandReporter.begin(context, build.versionLabel, -1)
            Notifications.notifyDownloadStart(context, build.versionLabel, systemLive)
            DownloadService.start(context, build.versionLabel, systemLive)
            try {
                val dir = File(context.getExternalFilesDir(null), "apks").apply { mkdirs() }
                // 清理上次下载残留的临时 APK（公共 Download 里那份不动）
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("KernelSU-") && f.name.endsWith(".apk")) f.delete()
                }
                val artifact = GitHubApi.findManagerArtifact(build.runId, token)
                    ?: throw Exception("该构建没有可下载的 manager 产物（可能已过期）")
                val prefs = com.ksu.betawatch.data.Prefs(context)
                var lastPct = -2
                var lastEmit = 0L
                val progress = { read: Long, total: Long ->
                    val pct = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else -1
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (pct != lastPct && (pct == 100 || now - lastEmit >= 150)) {
                        lastPct = pct
                        lastEmit = now
                        val islandOk = AstraIslandReporter.update(context, build.versionLabel, pct)
                        systemLive = !islandOk
                        if (systemLive) {
                            Notifications.notifyDownloadProgress(context, build.versionLabel, pct, true)
                        } else {
                            Notifications.notifyDownloadSuppressed(context, build.versionLabel)
                        }
                        onProgress?.invoke(pct)
                    }
                }
                val useProxy = prefs.getUseProxy()
                val apk = try {
                    GitHubApi.downloadApk(artifact.first, token, dir, useProxy, progress)
                } catch (e: Exception) {
                    if (!useProxy) throw e
                    // 代理不可用时自动回退直连
                    GitHubApi.downloadApk(artifact.first, token, dir, false, progress)
                }

                // 另存一份到公共 Download/<子目录>/
                prefs.setPendingKsuTemp(apk.absolutePath)
                val subdir = prefs.getDownloadSubdir()
                val fileName = build.versionTag?.takeIf { it.isNotBlank() }
                    ?.let { "KernelSU-$it.apk" }
                    ?: "KernelSU-ci${build.commitCount ?: build.runNumber}-${build.sha}.apk"
                val savedUri = DownloadStore.saveToDownloads(context, subdir, fileName, apk.inputStream())
                if (savedUri != null) prefs.setLastApkUri(savedUri.toString())

                // 用临时 APK 安装（可靠）。注意：安装器是异步读取的，绝不能在这里立即删除临时文件，
                // 否则安装器打开时文件已被删，会报“没有文件/读取不到”。
                val islandOk100 = AstraIslandReporter.update(context, build.versionLabel, 100)
                systemLive = !islandOk100
                if (systemLive) {
                    Notifications.notifyDownloadProgress(context, build.versionLabel, 100, true)
                } else {
                    Notifications.notifyDownloadSuppressed(context, build.versionLabel)
                }
                onProgress?.invoke(100)
                if (isAppForeground(context)) {
                    install(context, apk, build.versionLabel)
                } else {
                    // 后台只发安装提示，避免和自动会话同时弹两次授权
                    Notifications.notifyInstallReady(context, apk.absolutePath, build.versionLabel)
                }
                Notifications.notifyDownloadDone(context, build.versionLabel)
                AstraIslandReporter.finish(context, build.versionLabel, true)
                onFinished?.invoke(true, null)
            } catch (e: Exception) {
                val msg = "下载失败：${e.message ?: "未知错误"}"
                Notifications.notifyError(context, msg)
                AstraIslandReporter.finish(context, build.versionLabel, false)
                onFinished?.invoke(false, msg)
            } finally {
                DownloadService.stop(context)
            }
        }.start()
    }

    /** 下载本应用最新版 APK（来自 release 资产）并拉起安装。 */
    fun downloadSelfUpdateAndInstall(
        context: Context,
        assetId: Long,
        apkUrl: String?,
        version: String,
        token: String,
        onProgress: ((Int) -> Unit)? = null,
        onFinished: ((Boolean, String?) -> Unit)? = null
    ) {
        if (token.isBlank()) {
            Notifications.notifyError(context, "请先在菜单「设置 GitHub Token」里填入 token")
            onFinished?.invoke(false, "缺少 GitHub Token")
            return
        }
        Thread {
            var systemLive = !AstraIslandReporter.begin(context, "v$version", -1)
            Notifications.notifyDownloadStart(context, "v$version", systemLive)
            DownloadService.start(context, "v$version", systemLive)
            try {
                val dir = File(context.getExternalFilesDir(null), "apks").apply { mkdirs() }
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("KSUBetaWatcher-") && f.name.endsWith(".apk")) f.delete()
                }
                val apk = File(dir, "KSUBetaWatcher-v$version.apk")
                val originalUrl =
                    "https://api.github.com/repos/touchscale/ksu-beta-watcher/releases/assets/$assetId"
                var lastPct = -2
                var lastEmit = 0L
                fun run(withProxy: Boolean) {
                    // 开启代理且知道 release 直链时，用公开直链走代理（不向代理暴露 token）
                    val publicUrl = apkUrl?.takeIf { withProxy }
                    val url = if (publicUrl != null) DownloadProxy.wrap(publicUrl, true)
                    else DownloadProxy.wrap(originalUrl, withProxy)
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        setRequestProperty("User-Agent", "KSUBetaWatcher")
                        setRequestProperty("Accept", "application/octet-stream")
                        if (publicUrl == null) setRequestProperty("Authorization", "Bearer $token")
                        instanceFollowRedirects = true
                        connectTimeout = 30000
                        readTimeout = 180000
                    }
                    if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
                    conn.inputStream.use { input ->
                        apk.outputStream().use { out ->
                            val total = conn.contentLengthLong
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                val pct = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else -1
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (pct != lastPct && (pct == 100 || now - lastEmit >= 150)) {
                                    lastPct = pct
                                    lastEmit = now
                                    val islandOk = AstraIslandReporter.update(context, "v$version", pct)
                                    systemLive = !islandOk
                                    if (systemLive) {
                                        Notifications.notifyDownloadProgress(context, "v$version", pct, true)
                                    } else {
                                        Notifications.notifyDownloadSuppressed(context, "v$version")
                                    }
                                    onProgress?.invoke(pct)
                                }
                            }
                        }
                    }
                }
                val useProxy = com.ksu.betawatch.data.Prefs(context).getUseProxy()
                try {
                    run(useProxy)
                } catch (e: Exception) {
                    if (!useProxy) throw e
                    lastPct = -2
                    run(false)   // 代理不可用时回退直连
                }
                com.ksu.betawatch.data.Prefs(context).setPendingSelfTemp(apk.absolutePath)
                val islandOk100 = AstraIslandReporter.update(context, "v$version", 100)
                systemLive = !islandOk100
                if (systemLive) {
                    Notifications.notifyDownloadProgress(context, "v$version", 100, true)
                } else {
                    Notifications.notifyDownloadSuppressed(context, "v$version")
                }
                onProgress?.invoke(100)
                if (isAppForeground(context)) {
                    install(context, apk, "v$version")
                } else {
                    Notifications.notifyInstallReady(context, apk.absolutePath, "v$version")
                }
                Notifications.notifyDownloadDone(context, "v$version")
                AstraIslandReporter.finish(context, "v$version", true)
                onFinished?.invoke(true, null)
            } catch (e: Exception) {
                val msg = "下载失败：${e.message ?: "未知错误"}"
                Notifications.notifyError(context, msg)
                AstraIslandReporter.finish(context, "v$version", false)
                onFinished?.invoke(false, msg)
            } finally {
                DownloadService.stop(context)
            }
        }.start()
    }

    private fun isAppForeground(context: Context): Boolean {
        return try {
            val info = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(info)
            info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } catch (_: Exception) {
            false
        }
    }

    fun install(context: Context, file: File, label: String) {
        // 优先用 PackageInstaller 会话：后台下载完成也能拉起系统安装确认
        ApkInstaller.install(context, file, label) {
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                Notifications.notifyError(context, "无法打开安装界面，请手动到 文件/Download 安装")
            }
        }
    }
}
