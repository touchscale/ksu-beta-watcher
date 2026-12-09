package com.ksu.betawatch.util

import android.content.Context

/**
 * 读取设备上已安装的 KernelSU 管理器版本，并解析其中的 commit 哈希用于和 CI 构建对比。
 * 版本名形如 v3.3.1-71-g8153c346（git describe），其中 g 后面是短哈希。
 */
object InstalledKsu {

    data class Info(
        val installed: Boolean,
        val versionName: String?,
        val versionCode: Long,
        val sha: String?
    ) {
        /** 形如 v3.3.1-32761（版本前缀 + 管理器 versionCode），与内核里看到的编号一致。 */
        val label: String get() {
            val vn = versionName ?: return "-"
            val base = vn.removePrefix("v").removePrefix("V").substringBefore('-')
            return if (base.isBlank()) vn else "v$base-$versionCode"
        }
    }

    private const val PKG = "me.weishu.kernelsu"

    fun read(context: Context): Info {
        return try {
            val pi = context.packageManager.getPackageInfo(PKG, 0)
            val vn = pi.versionName ?: ""
            val vc = if (android.os.Build.VERSION.SDK_INT >= 28) {
                pi.longVersionCode
            } else {
                pi.versionCode.toLong()
            }
            Info(true, vn, vc, extractSha(vn))
        } catch (e: Exception) {
            Info(false, null, 0, null)
        }
    }

    /** build.sha 与已安装版本里的 sha 是否指向同一提交（按短哈希前缀比较）。 */
    fun matches(buildSha: String?, installedSha: String?): Boolean {
        if (buildSha.isNullOrEmpty() || installedSha.isNullOrEmpty()) return false
        val n = minOf(buildSha.length, installedSha.length, 8)
        if (n < 7) return false
        return buildSha.take(n).equals(installedSha.take(n), ignoreCase = true)
    }

    private fun extractSha(versionName: String): String? {
        val m = Regex("""g([0-9a-fA-F]{7,40})""").find(versionName) ?: return null
        return m.groupValues[1]
    }
}
