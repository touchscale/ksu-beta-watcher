package com.ksu.betawatch.ui

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.ksu.betawatch.util.ApkDownloader
import com.ksu.betawatch.util.AstraIslandReporter
import java.io.File

/**
 * 透明中转页：用户点「下载完成」通知后，应用来到前台，
 * 再由这里拉起安装器，避免后台启动 Activity 被系统拦截。
 */
class InstallActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent?.getStringExtra(EXTRA_APK_PATH)
        if (path.isNullOrBlank()) {
            finish()
            return
        }
        val apk = File(path)
        if (!apk.exists()) {
            Toast.makeText(this, "安装包不存在，可能已被清理", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "安装包" }
        // 用户已点开安装入口，岛上的“点击安装”卡片可以收掉了
        AstraIslandReporter.dismiss(this)
        ApkDownloader.install(this, apk, label)
        finish()
    }

    companion object {
        const val EXTRA_APK_PATH = "apk_path"
        const val EXTRA_LABEL = "label"
    }
}
