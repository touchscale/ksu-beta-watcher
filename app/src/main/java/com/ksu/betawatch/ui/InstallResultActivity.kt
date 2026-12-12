package com.ksu.betawatch.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.ksu.betawatch.util.AstraIslandReporter
import com.ksu.betawatch.util.Notifications

/**
 * PackageInstaller 会话回调页。
 * 系统把“需要用户操作”的 Intent 交回这里，由前台 Activity 拉起安装界面，
 * 避免广播接收器在后台启动 Activity 被系统拦截。
 */
class InstallResultActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val status = intent?.getIntExtra(
            PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE
        ) ?: PackageInstaller.STATUS_FAILURE
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        startActivity(confirm)
                    } catch (e: Exception) {
                        Toast.makeText(this, "无法打开安装界面", Toast.LENGTH_SHORT).show()
                    }
                }
                finish()
            }
            PackageInstaller.STATUS_SUCCESS -> {
                cancelInstallNotification()
                AstraIslandReporter.showResult(this, label(), true, null)
                Notifications.notifyInstallResult(this, label(), true, null)
                finish()
            }
            else -> {
                val msg = intent?.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                cancelInstallNotification()
                AstraIslandReporter.showResult(this, label(), false, msg)
                Notifications.notifyInstallResult(this, label(), false, "安装失败：${msg ?: status}")
                finish()
            }
        }
    }

    private fun label(): String =
        intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "安装包" }

    private fun cancelInstallNotification() {
        try {
            NotificationManagerCompat.from(this).cancel(1003)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val EXTRA_LABEL = "label"
    }
}
