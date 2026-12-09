package com.ksu.betawatch.util

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

/**
 * 轻量英译中（MyMemory 免费接口），失败返回 null。
 */
object Translator {

    private const val UA = "KSUBetaWatcher-Translator"

    fun enToZh(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        // 已是中文（含大量 CJK）就不再翻译
        if (t.any { it.code in 0x4E00..0x9FFF }) return null
        return try {
            val q = URLEncoder.encode(t, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$q&langpair=en%7Czh-CN"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", UA)
                connectTimeout = 15000
                readTimeout = 15000
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val z = JSONObject(body).getJSONObject("responseData").optString("translatedText", "")
            if (z.isBlank() || z.equals(t, ignoreCase = true)) null else z
        } catch (e: Exception) {
            null
        }
    }
}
