package com.ksu.betawatch.data

import android.content.Context
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.model.CommitEntry
import org.json.JSONArray
import org.json.JSONObject

class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("ksu_beta_watch", Context.MODE_PRIVATE)
    private var transCache: MutableMap<String, String>? = null

    fun getToken(): String = sp.getString("github_token", "") ?: ""

    fun setToken(v: String) = sp.edit().putString("github_token", v.trim()).apply()

    fun getLastNotifiedRunId(): Long = sp.getLong("last_notified_run_id", 0L)

    fun setLastNotifiedRunId(v: Long) = sp.edit().putLong("last_notified_run_id", v).apply()

    fun getLastCheck(): Long = sp.getLong("last_check", 0L)

    fun setLastCheck(v: Long) = sp.edit().putLong("last_check", v).apply()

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
                    changelog = cl
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }
}
