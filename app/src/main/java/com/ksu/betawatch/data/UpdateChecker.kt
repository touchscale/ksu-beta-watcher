package com.ksu.betawatch.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 检查本应用自身在 GitHub 上的新版本（对比当前安装版本），并生成中英文更新日志。
 *
 * release body 约定格式（新）：
 *   ### 中文
 *   1. xxx
 *   ### English
 *   1. yyy
 * 兼容旧的纯英文 "- xxx" 列表（运行时翻译成中文兜底）。
 */
object UpdateChecker {

    private const val OWNER = "touchscale"
    private const val REPO = "ksu-beta-watcher"
    private const val UA = "KSUBetaWatcher-UpdateCheck"

    data class Entry(val en: String, val zh: String)

    data class Info(
        val latestVersion: String,
        val currentVersion: String,
        val entries: List<Entry>,
        val releaseUrl: String,
        val apkAssetId: Long?,
        val apkUrl: String? = null
    )

    sealed class Result {
        data class Update(val info: Info) : Result()
        /** 当前版本低于 min_version.txt 要求，必须更新后才能继续使用。 */
        data class Forced(val info: Info) : Result()
        object NoUpdate : Result()
        data class Error(val message: String) : Result()
    }

    private data class Rel(
        val name: String,
        val tag: String,
        val body: String,
        val url: String,
        val apkAssetId: Long?,
        val apkUrl: String? = null
    )

    fun check(context: Context, token: String?): Result {
        val curVer = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        if (curVer.isBlank()) return Result.Error("无法读取当前版本")

        val releases = try {
            fetchReleases(token)
        } catch (e: Exception) {
            return Result.Error(e.message ?: "网络错误")
        }
        if (releases.isEmpty()) return Result.Error("未获取到发布版本")
        val latest = releases.first()
        val latestVer = latest.name.removePrefix("v").ifBlank { latest.tag.removePrefix("build-") }
        val minVer = try {
            fetchMinVersion(token)
        } catch (e: Exception) {
            null
        }
        val forced = !minVer.isNullOrBlank() && compareVersion(curVer, minVer) < 0
        if (!forced && compareVersion(latestVer, curVer) <= 0) return Result.NoUpdate

        // 取所有比当前版本新的发布，按时间从旧到新，聚合日志
        val newer = releases
            .filter { compareVersion(it.name.removePrefix("v"), curVer) > 0 }
            .reversed()

        val entries = ArrayList<Entry>()
        for (r in newer) {
            val (zh, en) = parseBody(r.body)
            val n = maxOf(zh.size, en.size)
            for (i in 0 until n) {
                val e = en.getOrElse(i) { "" }
                val z = zh.getOrElse(i) { e }
                if (e.isNotBlank() || z.isNotBlank()) {
                    entries.add(Entry(en = e.ifBlank { z }, zh = z.ifBlank { e }))
                }
                if (entries.size >= 30) break
            }
            if (entries.size >= 30) break
        }
        val info = Info(latestVer, curVer, entries, latest.url, latest.apkAssetId, latest.apkUrl)
        return if (forced) Result.Forced(info) else Result.Update(info)
    }

    /** 读取仓库根目录的 min_version.txt（当前要求的最低版本）。 */
    private fun fetchMinVersion(token: String?): String? {
        val url = "https://api.github.com/repos/$OWNER/$REPO/contents/min_version.txt"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "application/vnd.github.raw")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 30000
        }
        if (conn.responseCode !in 200..299) return null
        val body = conn.inputStream.bufferedReader().use { it.readText() }.trim()
        val m = Regex("""\d+(?:\.\d+)+""").find(body) ?: return null
        return m.value
    }

    /** 解析 release body 为 (中文列表, 英文列表)。 */
    private fun parseBody(body: String): Pair<List<String>, List<String>> {
        val zh = ArrayList<String>()
        val en = ArrayList<String>()

        val hasMarkers = body.contains("### 中文") || body.contains("### 英文") || body.contains("### English")
        if (hasMarkers) {
            var section = ""
            for (raw in body.split("\n")) {
                val t = raw.trim()
                if (t.startsWith("### 中文") || t.startsWith("### 英文")) { section = "zh"; continue }
                if (t.startsWith("### English")) { section = "en"; continue }
                if (t.startsWith("###")) { section = ""; continue }
                val m = Regex("""^\d+\.\s+(.*)$""").find(t) ?: continue
                val item = m.groupValues[1].trim()
                if (item.isEmpty()) continue
                when (section) {
                    "zh" -> zh.add(item)
                    "en" -> en.add(item)
                }
            }
        } else {
            // 旧格式：纯英文 "- xxx" 列表
            for (raw in body.split("\n")) {
                val t = raw.trim()
                if (t.startsWith("- ")) {
                    val e = t.substring(2).trim()
                    if (e.isNotEmpty()) en.add(e)
                }
            }
            for (e in en) zh.add(translate(e) ?: e)
        }
        return zh to en
    }

    private fun fetchReleases(token: String?): List<Rel> {
        val url = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=30"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "application/vnd.github+json")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 30000
        }
        if (conn.responseCode !in 200..299) throw IOException("GitHub API ${conn.responseCode}")
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONArray(body)
        val out = ArrayList<Rel>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optBoolean("draft", false)) continue
            var apkId: Long? = null
            var apkUrl: String? = null
            val assets = o.optJSONArray("assets")
            if (assets != null) {
                for (k in 0 until assets.length()) {
                    val a = assets.getJSONObject(k)
                    if (a.optString("name", "").endsWith(".apk", true)) {
                        apkId = a.optLong("id", 0L)
                        apkUrl = a.optString("browser_download_url", "").ifBlank { null }
                        break
                    }
                }
            }
            out.add(
                Rel(
                    name = o.optString("name", "").ifBlank { o.optString("tag_name", "") },
                    tag = o.optString("tag_name", ""),
                    body = o.optString("body", ""),
                    url = o.optString("html_url", ""),
                    apkAssetId = apkId,
                    apkUrl = apkUrl
                )
            )
        }
        return out
    }

    private fun translate(text: String): String? {
        return try {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$q&langpair=en%7Czh-CN"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", UA)
                connectTimeout = 15000
                readTimeout = 15000
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val t = JSONObject(body).getJSONObject("responseData").optString("translatedText", "")
            if (t.isBlank() || t.equals(text, ignoreCase = true)) null else t
        } catch (e: Exception) {
            null
        }
    }

    private fun compareVersion(a: String, b: String): Int {
        val pa = a.split(".", "-").mapNotNull { it.toIntOrNull() }
        val pb = b.split(".", "-").mapNotNull { it.toIntOrNull() }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
