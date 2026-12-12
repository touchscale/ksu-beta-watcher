package com.ksu.betawatch.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.astraisland.sdk.BuiltinSymbol
import com.astraisland.sdk.Capsule
import com.astraisland.sdk.CapsuleTrailing
import com.astraisland.sdk.DismissPolicy
import com.astraisland.sdk.IslandActivity
import com.astraisland.sdk.IslandCallback
import com.astraisland.sdk.IslandClient
import com.astraisland.sdk.GenericCard
import com.astraisland.sdk.IslandImage
import com.astraisland.sdk.Outro
import com.astraisland.sdk.Priority
import com.astraisland.sdk.ProgressCard
import com.ksu.betawatch.ui.InstallActivity

/**
 * 把下载进度投送到「星流 / 星河岛」。
 * 未授权、未安装或星河岛未启用时返回失败，由调用方回退到系统实时通知。
 */
object AstraIslandReporter {

    private const val ACTIVITY_ID = "ksu-download"
    private const val READY_ID = "ksu-install-ready"
    private const val RESULT_ID = "ksu-install-result"
    private const val INSTALL_ID = "ksu-install"

    private var client: IslandClient? = null

    @Volatile
    private var lastLabel: String = ""

    @Volatile
    private var lastPercent: Int = -1

    /** 应用启动时提前连接，减少点下载时的等待。 */
    fun prepare(context: Context) {
        Thread {
            try {
                ensureClient(context, autoConnect = true)
            } catch (_: Throwable) {
            }
        }.start()
    }

    /**
     * 下载开始时调用：重新握手并真正投送一条内容。
     * @return 星河岛是否接受（接受后调用方不应再使用系统实时进度）
     */
    fun begin(context: Context, label: String, percent: Int): Boolean {
        lastLabel = label
        lastPercent = percent
        val c = try {
            ensureClient(context, autoConnect = false)
        } catch (_: Throwable) {
            return false
        } ?: return false
        try {
            c.disconnect()
        } catch (_: Throwable) {
        }
        try {
            c.connect()
        } catch (_: Throwable) {
            return false
        }
        val deadline = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < deadline) {
            when (c.state) {
                IslandClient.State.READY -> break
                IslandClient.State.NOT_INSTALLED, IslandClient.State.REJECTED -> return false
                else -> {
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        return false
                    }
                }
            }
        }
        if (!c.isReady) return false
        return try {
            c.start(buildActivity(label, percent)).accepted
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 更新进度。
     * @return 星河岛是否仍然接受内容（false 时调用方应回退系统实时通知）
     */
    fun update(context: Context, label: String, percent: Int): Boolean {
        lastLabel = label
        lastPercent = percent
        val c = client ?: return false
        if (!c.isReady) return false
        return try {
            c.update(buildActivity(label, percent)).accepted
        } catch (_: Throwable) {
            false
        }
    }

    /** 下载完成：不结束岛内容，改成“点击安装”卡片，点按卡片可直接拉起安装。 */
    fun showReady(context: Context, label: String, apkPath: String) {
        Thread {
            try {
                val c = client ?: return@Thread
                if (!c.isReady) return@Thread
                val intent = Intent(context, InstallActivity::class.java)
                    .putExtra(InstallActivity.EXTRA_APK_PATH, apkPath)
                    .putExtra(InstallActivity.EXTRA_LABEL, label)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pending = PendingIntent.getActivity(
                    context,
                    1004,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                // 结束下载进度条目，另起一条新的“下载完成，点击安装”岛提示
                try {
                    c.end(ACTIVITY_ID)
                } catch (_: Throwable) {
                }
                val capsule = Capsule.Builder(IslandImage.symbol(BuiltinSymbol.CHECK))
                    .setTrailing(CapsuleTrailing.text("已完成"))
                    .build()
                val card = GenericCard.Builder("下载完成，点击安装")
                    .setSubtitle(label)
                    .setBody("点击这里开始安装")
                    .setImage(IslandImage.symbol(BuiltinSymbol.CHECK))
                    .build()
                val activity = IslandActivity.Builder(INSTALL_ID, capsule, card)
                    .setPriority(Priority.HIGH)
                    .setAlertOnStart(true)
                    .setAccentColor(0xFF1565C0.toInt())
                    .setOpenIntent(pending)
                    .setDismissPolicy(DismissPolicy.afterMillis(15 * 60_000L))
                    .build()
                c.start(activity)
            } catch (_: Throwable) {
            }
        }.start()
    }

    /** 安装结果：在岛上显示成功/失败卡片，约 8 秒后自动收起。 */
    fun showResult(context: Context, label: String, success: Boolean, message: String?) {
        Thread {
            try {
                val c = client ?: return@Thread
                if (!c.isReady) return@Thread
                val symbol = if (success) BuiltinSymbol.CHECK else BuiltinSymbol.CLOSE
                val capsule = Capsule.Builder(IslandImage.symbol(symbol))
                    .setTrailing(CapsuleTrailing.text(if (success) "已完成" else "失败"))
                    .build()
                val card = GenericCard.Builder(if (success) "安装完成" else "安装失败")
                    .setSubtitle(label)
                    .setBody(message ?: if (success) "$label 已安装" else "请检查安装器或重试")
                    .setImage(IslandImage.symbol(symbol))
                    .build()
                val activity = IslandActivity.Builder(INSTALL_ID, capsule, card)
                    .setPriority(Priority.HIGH)
                    .setDismissPolicy(DismissPolicy.afterMillis(8_000L))
                    .build()
                c.update(activity)
            } catch (_: Throwable) {
            }
        }.start()
    }

    /** 结束当前下载/安装卡片，让星河岛立即消失。 */
    fun dismiss(context: Context) {
        Thread {
            try {
                val c = client?.takeIf { it.isReady } ?: return@Thread
                try {
                    c.end(ACTIVITY_ID)
                } catch (_: Throwable) {
                }
                try {
                    c.end(INSTALL_ID)
                } catch (_: Throwable) {
                }
            } catch (_: Throwable) {
            }
        }.start()
    }

    fun finish(context: Context, label: String, success: Boolean) {
        Thread {
            try {
                val c = client
                if (c != null && c.isReady) {
                    try {
                        c.end(ACTIVITY_ID)
                    } catch (_: Throwable) {
                    }
                    try {
                        c.end(INSTALL_ID, Outro(success, if (success) "${label} 下载完成" else "${label} 下载失败"))
                    } catch (_: Throwable) {
                    }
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
    private fun ensureClient(context: Context, autoConnect: Boolean): IslandClient {
        val app = context.applicationContext
        val c = client ?: IslandClient(app).also { created ->
            client = created
            created.setCallback(object : IslandCallback() {
                override fun onStateChanged(state: IslandClient.State) {
                    if (state == IslandClient.State.READY && lastLabel.isNotEmpty()) {
                        Thread {
                            try {
                                created.update(buildActivity(lastLabel, lastPercent))
                            } catch (_: Throwable) {
                            }
                        }.start()
                    }
                }
            })
        }
        if (autoConnect && !c.isReady) {
            try {
                c.connect()
            } catch (_: Throwable) {
            }
        }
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
            // 一直保留到下载结束，避免我们这边主动让内容消失
            .setDismissPolicy(DismissPolicy.untilEnded())
            .build()
    }
}
