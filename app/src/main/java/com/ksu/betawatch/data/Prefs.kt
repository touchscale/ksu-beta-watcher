package com.ksu.betawatch.data

import android.content.Context
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.model.CommitEntry
import org.json.JSONArray
import org.json.JSONObject

class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("ksu_beta_watch", Context.MODE_PRIVATE)
    private var transCache: MutableMap<String, String>? = null

    // ---------- GitHub Token ----------
    // 两种来源：内置（AES-GCM 加密写在 APK 里）与自定义（用户自己填）。
    // 内置模式下只记录来源标记，本机不落明文，用的时候现解密。

    fun getCustomToken(): String = sp.getString(KEY_TOKEN, "") ?: ""

    /** 当前 token 来源：internal / custom / 空。会顺带迁移旧版本明文存储。 */
    fun getTokenMode(): String {
        val mode = sp.getString(KEY_TOKEN_MODE, "") ?: ""
        if (mode.isNotBlank()) return mode
        val legacy = getCustomToken()
        if (legacy.isBlank()) return ""
        val migrated = if (legacy == BuiltInToken.get()) MODE_INTERNAL else MODE_CUSTOM
        sp.edit()
            .putString(KEY_TOKEN_MODE, migrated)
            .apply {
                if (migrated == MODE_INTERNAL) remove(KEY_TOKEN)
            }
            .apply()
        return migrated
    }

    fun getToken(): String = when (getTokenMode()) {
        MODE_INTERNAL -> BuiltInToken.get().orEmpty()
        MODE_CUSTOM -> getCustomToken()
        else -> ""
    }

    /** 选择“使用自带 Token”：直接解密内置 token，不写入明文。返回内置 token 是否可用。 */
    fun useBuiltinToken(): Boolean {
        val ok = !BuiltInToken.get().isNullOrBlank()
        sp.edit().putString(KEY_TOKEN_MODE, MODE_INTERNAL).remove(KEY_TOKEN).apply()
        return ok
    }

    /** 自定义 token；传空表示清除。 */
    fun setToken(v: String) {
        val t = v.trim()
        if (t.isEmpty()) {
            sp.edit().remove(KEY_TOKEN).remove(KEY_TOKEN_MODE).apply()
        } else {
            sp.edit().putString(KEY_TOKEN, t).putString(KEY_TOKEN_MODE, MODE_CUSTOM).apply()
        }
    }

    fun clearToken() = sp.edit().remove(KEY_TOKEN).remove(KEY_TOKEN_MODE).apply()

    fun tokenStateLabel(): String = when (getTokenMode()) {
        MODE_INTERNAL -> if (getToken().isBlank()) "内置 Token 异常" else "内置 Token"
        MODE_CUSTOM -> if (getCustomToken().isBlank()) "未设 Token" else "自定义 Token"
        else -> "未设 Token"
    }

    companion object {
        private const val KEY_TOKEN = "github_token"
        private const val KEY_TOKEN_MODE = "token_mode"
        const val MODE_INTERNAL = "internal"
        const val MODE_CUSTOM = "custom"
        const val DEFAULT_BUILD_LIMIT = 15
        const val MAX_BUILD_LIMIT = 100
    }

    fun getLastNotifiedRunId(): Long = sp.getLong("last_notified_run_id", 0L)

    fun setLastNotifiedRunId(v: Long) = sp.edit().putLong("last_notified_run_id", v).apply()

    fun getLastCheck(): Long = sp.getLong("last_check", 0L)

    fun setLastCheck(v: Long) = sp.edit().putLong("last_check", v).apply()

    // ---------- 拉取条数 ----------

    /** 首页最多显示多少条构建，默认 15，范围 1~100。 */
    fun getBuildLimit(): Int = sp.getInt("build_limit", DEFAULT_BUILD_LIMIT).coerceIn(1, MAX_BUILD_LIMIT)

    fun setBuildLimit(v: Int) =
        sp.edit().putInt("build_limit", v.coerceIn(1, MAX_BUILD_LIMIT)).apply()

    // ---------- 下载代理 ----------

    fun getUseProxy(): Boolean = sp.getBoolean("use_proxy", false)

    // ---------- Root 保活 ----------

    fun isRootKeepAlive(): Boolean = sp.getBoolean("root_keepalive", false)

    fun setRootKeepAlive(v: Boolean) = sp.edit().putBoolean("root_keepalive", v).apply()

    // ---------- 常驻后台监控 ----------

    fun isMonitorEnabled(): Boolean = sp.getBoolean("monitor_enabled", true)

    fun setMonitorEnabled(v: Boolean) = sp.edit().putBoolean("monitor_enabled", v).apply()

    fun getMonitorInterval(): Int = sp.getInt("monitor_interval", 5).coerceIn(1, 60)

    fun setMonitorInterval(v: Int) = sp.edit().putInt("monitor_interval", v.coerceIn(1, 60)).apply()

    // ---------- 首次启动引导 ----------

    fun isOnboardingDone(): Boolean = sp.getBoolean("onboarding_done", false)

    fun setOnboardingDone() = sp.edit().putBoolean("onboarding_done", true).apply()

    fun setUseProxy(v: Boolean) = sp.edit().putBoolean("use_proxy", v).apply()

    // ---------- 构建版本号缓存（按提交哈希，值形如 "2761|3.3.1-32761"） ----------

    fun getBuildMeta(sha: String): String? = sp.getString("bm2_$sha", null)

    fun putBuildMeta(sha: String, meta: String) =
        sp.edit().putString("bm2_$sha", meta).apply()

    fun getLastShownUpdateVersion(): String = sp.getString("last_shown_update_version", "") ?: ""

    fun setLastShownUpdateVersion(v: String) = sp.edit().putString("last_shown_update_version", v).apply()

    // ---------- 下载设置 ----------

    fun getDownloadSubdir(): String = sp.getString("download_subdir", "KSU") ?: "KSU"

    fun setDownloadSubdir(v: String) =
        sp.edit().putString("download_subdir", v.trim().trim('/').ifBlank { "KSU" }).apply()

    fun getDeleteAfterInstall(): Boolean = sp.getBoolean("delete_after_install", false)

    fun setDeleteAfterInstall(v: Boolean) = sp.edit().putBoolean("delete_after_install", v).apply()

    fun getLastApkUri(): String = sp.getString("last_apk_uri", "") ?: ""

    fun setLastApkUri(v: String) = sp.edit().putString("last_apk_uri", v).apply()

    // ---------- 安装完成后待删除的临时安装包 ----------

    fun getPendingKsuTemp(): String = sp.getString("pending_ksu_temp", "") ?: ""

    fun setPendingKsuTemp(v: String) = sp.edit().putString("pending_ksu_temp", v).apply()

    fun getPendingSelfTemp(): String = sp.getString("pending_self_temp", "") ?: ""

    fun setPendingSelfTemp(v: String) = sp.edit().putString("pending_self_temp", v).apply()

    // ---------- 翻译缓存 ----------

    private fun transMap(): MutableMap<String, String> {
        transCache?.let { return it }
        val m = HashMap<String, String>()
        try {
            val raw = sp.getString("translations", null)
            if (raw != null) {
                val o = JSONObject(raw)
                o.keys().forEach { k -> m[k] = o.getString(k) }
            }
        } catch (e: Exception) {
        }
        transCache = m
        return m
    }

    fun getTranslation(key: String): String? = transMap()[key]

    fun putTranslation(key: String, zh: String) {
        val m = transMap()
        m[key] = zh
        // 简单上限，避免无限增长
        if (m.size > 800) {
            val iter = m.keys.iterator()
            repeat(200) { if (iter.hasNext()) { iter.next(); iter.remove() } }
        }
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        sp.edit().putString("translations", o.toString()).apply()
    }

    // ---------- 构建列表缓存 ----------

    fun saveBuilds(list: List<Build>) {
        val arr = JSONArray()
        for (b in list) {
            val cl = JSONArray()
            for (e in b.changelog) {
                cl.put(JSONObject().put("subject", e.subject).put("zhSubject", e.zhSubject).put("author", e.author))
            }
            arr.put(
                JSONObject().apply {
                    put("runId", b.runId)
                    put("runNumber", b.runNumber)
                    put("sha", b.sha)
                    put("shaFull", b.shaFull)
                    put("title", b.title)
                    put("status", b.status)
                    put("conclusion", b.conclusion ?: JSONObject.NULL)
                    put("createdAt", b.createdAt)
                    put("runUrl", b.runUrl)
                    put("changelog", cl)
                    put("commitCount", b.commitCount ?: JSONObject.NULL)
                    put("versionTag", b.versionTag ?: JSONObject.NULL)
                }
            )
        }
        sp.edit().putString("builds", arr.toString()).apply()
    }

    fun loadBuilds(): List<Build> {
        val raw = sp.getString("builds", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Build>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cl = ArrayList<CommitEntry>()
                val clArr = o.optJSONArray("changelog")
                if (clArr != null) {
                    for (j in 0 until clArr.length()) {
                        val e = clArr.getJSONObject(j)
                        cl.add(CommitEntry(e.optString("subject"), e.optString("zhSubject"), e.optString("author")))
                    }
                }
                out += Build(
                    runId = o.getLong("runId"),
                    runNumber = o.getLong("runNumber"),
                    sha = o.getString("sha"),
                    shaFull = o.optString("shaFull", o.getString("sha")),
                    title = o.getString("title"),
                    status = o.getString("status"),
                    conclusion = if (o.isNull("conclusion")) null else o.getString("conclusion"),
                    createdAt = o.getLong("createdAt"),
                    runUrl = o.getString("runUrl"),
                    changelog = cl,
                    commitCount = if (o.isNull("commitCount")) null else o.optLong("commitCount"),
                    versionTag = if (o.isNull("versionTag")) null else o.optString("versionTag").ifBlank { null }
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }
}
