package com.ksu.betawatch.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.ksu.betawatch.data.GitHubApi
import com.ksu.betawatch.model.Build
import java.io.File

/**
 * 用 GitHub token 下载某次 CI 构建的 APK 产物并触发安装。
 */
object ApkDownloader {

    fun handle(context: Context, build: Build, token: String) {
        if (token.isBlank()) {
            Notifications.notifyError(context, "请先在菜单「设置 GitHub Token」里填入 token")
            return
        }
        Notifications.notifyDownloadStart(context, build.versionLabel)
        Thread {
            try {
                val dir = File(context.getExternalFilesDir(null), "apks").apply { mkdirs() }
                val artifact = GitHubApi.findManagerArtifact(build.runId, token)
                    ?: throw Exception("该构建没有可下载的 manager 产物（可能已过期）")
                val apk = GitHubApi.downloadApk(artifact.first, token, dir)
                install(context, apk)
                Notifications.notifyDownloadDone(context, build.versionLabel)
            } catch (e: Exception) {
                Notifications.notifyError(context, "下载失败：${e.message ?: "未知错误"}")
            }
        }.start()
    }

    private fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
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
