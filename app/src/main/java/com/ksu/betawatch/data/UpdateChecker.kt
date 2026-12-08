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
        val releaseUrl: String
    )

    sealed class Result {
        data class Update(val info: Info) : Result()
        object NoUpdate : Result()
        data class Error(val message: String) : Result()
    }

    private data class Rel(val name: String, val tag: String, val body: String, val url: String)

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
        if (compareVersion(latestVer, curVer) <= 0) return Result.NoUpdate

        val en = ArrayList<String>()
        for (r in releases) {
            val ver = r.name.removePrefix("v")
            if (compareVersion(ver, curVer) > 0) {
                for (line in r.body.split("\n")) {
                    val t = line.trim()
                    if (t.startsWith("- ")) {
                        val e = t.substring(2).trim()
                        if (e.isNotEmpty() && en.size < 20) en.add(e)
                    }
                }
            }
        }
        val zh = ArrayList<String>(en.size)
        for (i in en.indices) {
            zh.add(if (i < 10) (translate(en[i]) ?: en[i]) else en[i])
        }
        val entries = en.indices.map { Entry(en[it], zh[it]) }
        return Result.Update(Info(latestVer, curVer, entries, latest.url))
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
            out.add(
                Rel(
                    name = o.optString("name", "").ifBlank { o.optString("tag_name", "") },
                    tag = o.optString("tag_name", ""),
                    body = o.optString("body", ""),
                    url = o.optString("html_url", "")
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
