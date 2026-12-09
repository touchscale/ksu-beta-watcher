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
