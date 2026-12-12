package com.ksu.betawatch.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ksu.betawatch.data.Prefs
import java.io.File

/**
 * 安装完成后的清理：
 * - KernelSU 安装/更新完成 → 删除应用缓存目录（files/apks）里那份 APK；
 *   若开启了「安装完成后删除安装包」，再删除公共 Download 里的那份。
 * - 本应用自身更新完成（MY_PACKAGE_REPLACED）→ 删除缓存里的更新包，
 *   并清掉 Download 目录下残留的应用本体安装包（KSUBetaWatcher-*.apk）。
 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                deleteTemp(prefs.getPendingSelfTemp())
                prefs.setPendingSelfTemp("")
                cleanTempDir(context, "KSUBetaWatcher-")
                DownloadStore.deleteAppUpdateFiles(context, prefs.getDownloadSubdir())
                try {
                    androidx.core.app.NotificationManagerCompat.from(context).cancel(1003)
                } catch (_: Exception) {
                }
                try {
                    AstraIslandReporter.showResult(context, "KSUBetaWatcher", true, null)
                } catch (_: Exception) {
                }
                Notifications.notifyInstallResult(context, "KSUBetaWatcher", true, null)
            }

            Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REPLACED -> {
                val pkg = intent.data?.schemeSpecificPart ?: return
                if (pkg != "me.weishu.kernelsu") return
                deleteTemp(prefs.getPendingKsuTemp())
                prefs.setPendingKsuTemp("")
                cleanTempDir(context, "KernelSU-")
                if (prefs.getDeleteAfterInstall()) {
                    DownloadStore.delete(context, Uri.parse(prefs.getLastApkUri()))
                    prefs.setLastApkUri("")
                }
            }
        }
    }

    /** 兜底清掉缓存目录（files/apks）里该前缀的安装包。 */
    private fun cleanTempDir(context: Context, prefix: String) {
        try {
            val dir = File(context.getExternalFilesDir(null), "apks")
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(prefix) && f.name.endsWith(".apk", true)) f.delete()
            }
        } catch (e: Exception) {
        }
    }

    private fun deleteTemp(path: String) {
        if (path.isBlank()) return
        try {
            File(path).delete()
        } catch (e: Exception) {
        }
    }
}
