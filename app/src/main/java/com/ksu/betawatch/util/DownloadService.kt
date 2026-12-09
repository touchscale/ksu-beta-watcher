package com.ksu.betawatch.util

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat

/**
 * 下载期间的前台服务：让系统把下载当成"正在进行"的任务，
 * Android 16 的实时进度通知（流体云 / 超级岛等会读取）才能持续展示。
 */
class DownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        val systemLive = intent?.getBooleanExtra(EXTRA_SYSTEM_LIVE, true) ?: true
        startForeground(
            1001,
            Notifications.buildDownloadProgress(this, label, -1, systemLive)
        )
        return START_NOT_STICKY
    }

    companion object {
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_SYSTEM_LIVE = "system_live"

        fun start(context: Context, label: String, systemLive: Boolean = true) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DownloadService::class.java)
                        .putExtra(EXTRA_LABEL, label)
                        .putExtra(EXTRA_SYSTEM_LIVE, systemLive)
                )
            } catch (_: Exception) {
                // 系统限制后台启动前台服务时忽略，下载仍可继续
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, DownloadService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
