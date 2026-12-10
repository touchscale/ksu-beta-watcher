package com.ksu.betawatch.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build as AndroidBuild
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ksu.betawatch.R
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.ui.InstallActivity
import com.ksu.betawatch.ui.MainActivity

object Notifications {

    private const val CHANNEL_BUILD = "ksu_build"
    private const val CHANNEL_DOWNLOAD = "ksu_download"
    private const val CHANNEL_MONITOR = "ksu_monitor"
    private const val CHANNEL_INSTALL = "ksu_install"

    fun ensureChannels(context: Context) {
        if (AndroidBuild.VERSION.SDK_INT < AndroidBuild.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_BUILD, "新构建提醒", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOAD, "下载状态", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MONITOR, "后台监控", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_INSTALL, "安装提示", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun canPost(context: Context): Boolean {
        if (AndroidBuild.VERSION.SDK_INT >= AndroidBuild.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    /** 后台下载完成后的安装提示，点击后由前台界面拉起安装器。 */
    fun notifyInstallReady(context: Context, apkPath: String, label: String) {
        ensureChannels(context)
        if (!canPost(context)) return
        val intent = android.content.Intent(context, InstallActivity::class.java)
            .putExtra(InstallActivity.EXTRA_APK_PATH, apkPath)
            .putExtra(InstallActivity.EXTRA_LABEL, label)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = android.app.PendingIntent.getActivity(
            context,
            1003,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_INSTALL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("下载完成，点击安装")
            .setContentText(label)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1003, n)
        } catch (_: Exception) {
        }
    }

    /** 安装结果通知，避免安装完成后没有任何反馈。 */
    fun notifyInstallResult(context: Context, label: String, success: Boolean, message: String?) {
        ensureChannels(context)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_INSTALL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(if (success) "安装完成" else "安装失败")
            .setContentText(
                if (success) "$label 已安装" else (message ?: "$label 安装失败")
            )
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1003, n)
        } catch (_: Exception) {
        }
    }

    fun buildMonitorNotification(context: Context, minutes: Int): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("KSU 内测版监控 · 后台监控中")
            .setContentText("每 $minutes 分钟检查一次更新")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    fun notifyNewBuild(context: Context, build: Build) {
        ensureChannels(context)
        if (!canPost(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, build.runId.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = "KSU 内测版新构建 ${build.versionLabel}"
        val text = "${build.sha} · ${build.title}".ifBlank { "发现新 CI 构建" }
        val n = NotificationCompat.Builder(context, CHANNEL_BUILD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(build.runId.toInt(), n)
        } catch (_: Exception) {
        }
    }

    fun notifyDownloadStart(context: Context, label: String, systemLive: Boolean = true) {
        notifyDownloadProgress(context, label, -1, systemLive)
    }

    @Suppress("unused")
    private fun notifyDownloadStartLegacy(context: Context, label: String) {
        ensureChannels(context)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("正在下载 $label")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1001, n)
        } catch (_: Exception) {
        }
    }

    /** 下载进度通知：Android 16+ 使用带进度点的实时进度样式，可被流体云/超级岛等展示。 */
    fun buildDownloadProgress(
        context: Context,
        label: String,
        percent: Int,
        systemLive: Boolean = true
    ): Notification {
        ensureChannels(context)
        val pct = percent.coerceIn(0, 100)
        val builder = Notification.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("正在下载 $label")
            .setContentText(if (percent < 0) "下载中…" else "$pct%")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (systemLive && AndroidBuild.VERSION.SDK_INT >= 36) {
            val style = Notification.ProgressStyle()
                .setProgress(if (percent < 0) 0 else pct)
                .setProgressPoints(
                    listOf(
                        Notification.ProgressStyle.Point(0),
                        Notification.ProgressStyle.Point(100)
                    )
                )
            builder.setStyle(style)
            builder.setRequestPromotedOngoing(percent >= 0)
        }
        return builder.build()
    }

    fun notifyDownloadProgress(
        context: Context,
        label: String,
        percent: Int,
        systemLive: Boolean = true
    ) {
        ensureChannels(context)
        if (!canPost(context)) return
        if (systemLive && AndroidBuild.VERSION.SDK_INT >= 36) {
            try {
                NotificationManagerCompat.from(context)
                    .notify(1001, buildDownloadProgress(context, label, percent, true))
            } catch (_: Exception) {
            }
            return
        }
        val pct = percent.coerceIn(0, 100)
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("正在下载 $label")
            .setContentText(if (percent < 0) "下载中…" else "$pct%")
            .setProgress(100, pct, percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1001, n)
        } catch (_: Exception) {
        }
    }

    /** 星河岛接管进度时使用的低干扰通知：无进度条，避免系统流体云重复显示。 */
    fun notifyDownloadSuppressed(context: Context, label: String) {
        ensureChannels(context)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("正在下载 $label")
            .setContentText("进度已在星流·星河岛显示")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1001, n)
        } catch (_: Exception) {
        }
    }

    fun notifyDownloadDone(context: Context, label: String) {
        ensureChannels(context)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("$label 下载完成")
            .setContentText("正在打开安装界面")
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1001, n)
        } catch (_: Exception) {
        }
    }

    fun notifyError(context: Context, message: String) {
        ensureChannels(context)
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("KSU 内测版监控")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1002, n)
        } catch (_: Exception) {
        }
    }
}
