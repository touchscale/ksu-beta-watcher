package com.ksu.betawatch.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ksu.betawatch.data.Prefs
import com.ksu.betawatch.worker.CheckWorker

/** 开机后恢复后台检查（WorkManager + 常驻监控服务）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        try {
            CheckWorker.schedule(context)
        } catch (_: Exception) {
        }
        val prefs = Prefs(context)
        if (prefs.isMonitorEnabled()) {
            MonitorService.start(context)
            AlarmScheduler.schedule(context, prefs.getMonitorInterval())
        }
    }
}
