package com.ksu.betawatch.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ksu.betawatch.data.BuildRepository
import com.ksu.betawatch.data.Prefs

/** AlarmManager 触发的兜底检查；不依赖前台服务是否存活。 */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        if (!prefs.isMonitorEnabled()) return
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                BuildRepository(appContext).refresh()
            } catch (_: Throwable) {
            } finally {
                if (prefs.isMonitorEnabled()) {
                    AlarmScheduler.schedule(appContext, prefs.getMonitorInterval())
                }
                pending.finish()
            }
        }.start()
    }
}
