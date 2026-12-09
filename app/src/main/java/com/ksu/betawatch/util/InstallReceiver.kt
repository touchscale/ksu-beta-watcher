package com.ksu.betawatch.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ksu.betawatch.data.Prefs

/**
 * 监听 KernelSU 被安装/更新：若开启了「安装完成后删除安装包」，
 * 删除上次下载到公共 Download 的那份 APK。
 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg != "me.weishu.kernelsu") return
        val prefs = Prefs(context)
        if (!prefs.getDeleteAfterInstall()) return
        val uriStr = prefs.getLastApkUri()
        if (uriStr.isBlank()) return
        DownloadStore.delete(context, Uri.parse(uriStr))
        prefs.setLastApkUri("")
    }
}
