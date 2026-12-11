package com.ksu.betawatch.util

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ksu.betawatch.data.BuildRepository
import com.ksu.betawatch.data.Prefs

/**
 * 常驻后台监控：前台服务里按设定间隔拉取 CI 构建，
 * 比 WorkManager 的 15 分钟最小间隔更可控，前台玩游戏时也不容易被系统延后。
 */
class MonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var intervalMin = 15
    private var loopStarted = false

    private val tick = object : Runnable {
        override fun run() {
            loopStarted = true
            Thread {
                try {
                    BuildRepository(applicationContext).refresh()
                } catch (_: Throwable) {
                }
            }.start()
            handler.postDelayed(this, intervalMin * 60_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        intervalMin = Prefs(this).getMonitorInterval()
        startForeground(NOTIFICATION_ID, Notifications.buildMonitorNotification(this, intervalMin))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val newInterval = Prefs(this).getMonitorInterval()
        if (!loopStarted || newInterval != intervalMin) {
            intervalMin = newInterval
            try {
                NotificationManagerCompat.from(this)
                    .notify(NOTIFICATION_ID, Notifications.buildMonitorNotification(this, intervalMin))
            } catch (_: Exception) {
            }
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 用户从最近任务划掉应用后，尽量重新拉起常驻监控
        if (Prefs(this).isMonitorEnabled()) {
            try {
                ContextCompat.startForegroundService(
                    this, Intent(this, MonitorService::class.java)
                )
            } catch (_: Exception) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2001

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, MonitorService::class.java)
                )
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MonitorService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
