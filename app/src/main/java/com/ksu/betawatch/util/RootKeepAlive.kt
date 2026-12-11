package com.ksu.betawatch.util

import android.util.Base64

/**
 * Root（KernelSU / Magisk）保活优化：
 * 把应用加入 Doze 白名单、允许后台运行/后台启动、退出待机分桶，
 * 可选写入开机脚本，让设置重启后仍生效。
 */
object RootKeepAlive {

    private const val PKG = "com.ksu.betawatch"
    private const val SCRIPT = "/data/adb/service.d/ksu_betawatch_keepalive.sh"

    private val BOOT_SCRIPT = """
#!/system/bin/sh
PKG=com.ksu.betawatch
while [ "${'$'}(getprop sys.boot_completed)" != "1" ]; do
  sleep 2
done
dumpsys deviceidle whitelist +${'$'}PKG >/dev/null 2>&1
cmd appops set ${'$'}PKG RUN_IN_BACKGROUND allow >/dev/null 2>&1
cmd appops set ${'$'}PKG START_ACTIVITIES_FROM_BACKGROUND allow >/dev/null 2>&1
cmd appops set ${'$'}PKG RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1
cmd power set-standby-bucket ${'$'}PKG active >/dev/null 2>&1
am set-inactive ${'$'}PKG false >/dev/null 2>&1
"""

    fun isRootAvailable(): Boolean = try {
        run("id -u").trim() == "0"
    } catch (_: Throwable) {
        false
    }

    /** 返回 null 表示成功，否则为错误信息。 */
    fun apply(withBootScript: Boolean): String? {
        val commands = listOf(
            "dumpsys deviceidle whitelist +$PKG",
            "cmd appops set $PKG RUN_IN_BACKGROUND allow",
            "cmd appops set $PKG START_ACTIVITIES_FROM_BACKGROUND allow",
            "cmd appops set $PKG RUN_ANY_IN_BACKGROUND allow",
            "cmd power set-standby-bucket $PKG active",
            "am set-inactive $PKG false",
            "pm grant $PKG android.permission.POST_NOTIFICATIONS"
        )
        for (cmd in commands) {
            val out = run(cmd)
            if (out.contains("Error", true) || out.contains("Exception", true)) {
                // 个别命令在部分 ROM 上不存在，继续执行其余项
            }
        }
        return if (withBootScript) writeBootScript() else removeBootScript()
    }

    /** 返回 null 表示成功。 */
    fun revert(): String? {
        run("dumpsys deviceidle whitelist -$PKG")
        run("cmd appops set $PKG RUN_IN_BACKGROUND default")
        run("cmd appops set $PKG START_ACTIVITIES_FROM_BACKGROUND default")
        run("cmd appops set $PKG RUN_ANY_IN_BACKGROUND default")
        run("cmd power set-standby-bucket $PKG rare")
        run("am set-inactive $PKG true")
        return removeBootScript()
    }

    private fun writeBootScript(): String? {
        val b64 = Base64.encodeToString(BOOT_SCRIPT.toByteArray(), Base64.NO_WRAP)
        val cmd = "mkdir -p /data/adb/service.d && echo '$b64' | base64 -d > $SCRIPT && chmod 755 $SCRIPT"
        val out = run(cmd)
        return if (out.contains("Error", true) || out.contains("denied", true)) out.trim() else null
    }

    private fun removeBootScript(): String? {
        val out = run("rm -f $SCRIPT")
        return if (out.contains("Error", true) || out.contains("denied", true)) out.trim() else null
    }

    private fun run(cmd: String): String {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = p.inputStream.bufferedReader().readText() +
                p.errorStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (e: Throwable) {
            e.message ?: "执行失败"
        }
    }
}
