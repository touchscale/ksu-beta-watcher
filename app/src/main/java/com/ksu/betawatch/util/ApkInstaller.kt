package com.ksu.betawatch.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.ksu.betawatch.ui.InstallResultActivity
import java.io.File

/**
 * 通过 PackageInstaller 会话安装 APK。
 * 会话回调交给 InstallResultActivity（前台 Activity），
 * 这样“允许来自此来源安装”确认之后，系统安装界面能在前台正常拉起。
 */
object ApkInstaller {

    fun install(context: Context, apk: File, label: String, fallback: () -> Unit) {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        try {
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            params.setSize(apk.length())
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val resultIntent = Intent(context, InstallResultActivity::class.java)
                    .putExtra(InstallResultActivity.EXTRA_LABEL, label)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pending = PendingIntent.getActivity(
                    context,
                    sessionId,
                    resultIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            if (sessionId >= 0) {
                try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) {
                }
            }
            fallback()
        }
    }
}
