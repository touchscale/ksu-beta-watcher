package com.ksu.betawatch.util

import android.content.Context
import com.astraisland.sdk.BuiltinSymbol
import com.astraisland.sdk.Capsule
import com.astraisland.sdk.CapsuleTrailing
import com.astraisland.sdk.IslandActivity
import com.astraisland.sdk.IslandCallback
import com.astraisland.sdk.IslandClient
import com.astraisland.sdk.IslandImage
import com.astraisland.sdk.Outro
import com.astraisland.sdk.ProgressCard

/**
 * 把下载进度投送到「星流 / 星河岛」。
 * 未安装星流或星河岛未启用时静默跳过，不影响正常通知栏进度。
 */
object AstraIslandReporter {

    private const val ACTIVITY_ID = "ksu-download"

    private var client: IslandClient? = null

    @Volatile
    private var lastLabel: String = ""

    @Volatile
    private var lastPercent: Int = -1

    /** 应用启动时提前连接，保证下载开始时能立刻判断星河岛是否可用。 */
    fun prepare(context: Context) {
        Thread {
            try {
                ensureClient(context)
            } catch (_: Throwable) {
            }
        }.start()
    }

    /** 星流是否已安装（不要求星河岛已启用）。 */
    fun isHostInstalled(context: Context): Boolean = try {
        ensureClient(context)?.isHostInstalled() == true
    } catch (_: Throwable) {
        false
    }

    /** 当前是否已连接星河岛，可用于显示内容。 */
    fun isActive(): Boolean = client?.isReady == true

    /** 连接星河岛并在限定时间内等待就绪；返回是否可用。应在后台线程调用。 */
    fun ensureReady(context: Context, timeoutMs: Long): Boolean {
        val c = try {
            ensureClient(context)
        } catch (_: Throwable) {
            return false
        } ?: return false
        if (c.isReady) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (c.isReady) return true
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                break
            }
        }
        return c.isReady
    }

    fun update(context: Context, label: String, percent: Int) {
        lastLabel = label
        lastPercent = percent
        Thread {
            try {
                val c = ensureClient(context) ?: return@Thread
                if (!c.isReady) return@Thread
                c.update(buildActivity(label, percent))
            } catch (_: Throwable) {
            }
        }.start()
    }

    fun finish(context: Context, label: String, success: Boolean) {
        Thread {
            try {
                val c = client
                if (c != null && c.isReady) {
                    c.end(
                        ACTIVITY_ID,
                        Outro(success, if (success) "${label} 下载完成" else "${label} 下载失败")
                    )
                }
                c?.disconnect()
            } catch (_: Throwable) {
            }
            client = null
            lastLabel = ""
            lastPercent = -1
        }.start()
    }

    @Synchronized
    private fun ensureClient(context: Context): IslandClient? {
        val app = context.applicationContext
        val c = client ?: IslandClient(app).also { client = it }
        if (c.isReady) return c
        c.setCallback(object : IslandCallback() {
            override fun onStateChanged(state: IslandClient.State) {
                if (state == IslandClient.State.READY && lastLabel.isNotEmpty()) {
                    Thread {
                        try {
                            c.update(buildActivity(lastLabel, lastPercent))
                        } catch (_: Throwable) {
                        }
                    }.start()
                }
            }
        })
        c.connect()
        return c
    }

    private fun buildActivity(label: String, percent: Int): IslandActivity {
        val pct = percent.coerceIn(0, 100)
        val fraction = pct / 100f
        val capsule = Capsule.Builder(IslandImage.symbol(BuiltinSymbol.DOWNLOAD))
            .setTrailing(CapsuleTrailing.progress(fraction))
            .build()
        val builder = ProgressCard.Builder("正在下载 $label")
        if (percent < 0) builder.setIndeterminate() else builder.setProgress(fraction)
        val card = builder.build()
        return IslandActivity.Builder(ACTIVITY_ID, capsule, card)
            .setAccentColor(0xFF1565C0.toInt())
            .build()
    }
}
