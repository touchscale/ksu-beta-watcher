package com.ksu.betawatch.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import java.io.File

/**
 * 通过 PackageInstaller 会话安装 APK。
 * 这种方式在应用处于后台时也能弹出系统安装确认界面，
 * 不受 Android 10+ 后台启动 Activity 限制的影响。
 */
object ApkInstaller {

    const val ACTION_INSTALL_RESULT = "com.ksu.betawatch.INSTALL_RESULT"

    fun install(context: Context, apk: File, fallback: () -> Unit) {
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            params.setSize(apk.length())
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val resultIntent = Intent(context, InstallResultReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    resultIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            fallback()
        }
    }
}
