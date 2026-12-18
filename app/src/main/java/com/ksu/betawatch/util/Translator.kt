package com.ksu.betawatch.util

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * 轻量英译中：MyMemory（重试 + 状态校验）优先，失败时用 Google 翻译兜底。
 * 全部失败返回 null。
 */
object Translator {

    private const val UA = "KSUBetaWatcher-Translator"

    fun enToZh(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        // 已是中文（含大量 CJK）就不再翻译
        if (hasCjk(t)) return null
        for (i in 0 until 3) {
            val z = tryMyMemory(t)
            if (valid(t, z)) return z
            if (i < 2) try { Thread.sleep(700) } catch (_: InterruptedException) {}
        }
        val g = tryGoogle(t)
        if (valid(t, g)) return g
        return null
    }

    fun hasCjk(s: String): Boolean = s.any { it.code in 0x4E00..0x9FFF }

    private fun valid(src: String, dst: String?): Boolean {
        val z = dst?.trim().orEmpty()
        if (z.isEmpty()) return false
        if (z.equals(src.trim(), ignoreCase = true)) return false
        val up = z.uppercase()
        // MyMemory 失败时会把警告文本放在 translatedText 里
        if (up.contains("MYMEMORY WARNING") || up.contains("QUERY LENGTH LIMIT") ||
            up.contains("INVALID LANGUAGE PAIR") || up.contains("PLEASE SELECT TWO DISTINCT")
        ) return false
        return true
    }

    private fun tryMyMemory(text: String): String? {
        return try {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$q&langpair=en%7Czh-CN"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", UA)
                connectTimeout = 10000
                readTimeout = 12000
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                if (root.optBoolean("quotaFinished", false)) return null
                val status = root.optString("responseStatus", "")
                if (status.isNotBlank() && status != "200") return null
                root.getJSONObject("responseData").optString("translatedText", "")
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun tryGoogle(text: String): String? {
        val q = URLEncoder.encode(text, "UTF-8")
        val hosts = listOf(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=zh-CN&dt=t&q=$q",
            "https://clients5.google.com/translate_a/single?client=dict-chrome-ex&sl=en&tl=zh-CN&dt=t&q=$q"
        )
        for (url in hosts) {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", UA)
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                try {
                    if (conn.responseCode !in 200..299) continue
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val arr = JSONArray(body).optJSONArray(0) ?: continue
                    val sb = StringBuilder()
                    for (i in 0 until arr.length()) {
                        val seg = arr.optJSONArray(i) ?: continue
                        sb.append(seg.optString(0, ""))
                    }
                    val z = sb.toString().trim()
                    if (z.isNotEmpty()) return z
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                // try next host
            }
        }
        return null
    }
}
