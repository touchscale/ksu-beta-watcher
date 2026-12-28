package com.ksu.betawatch.util

/** GitHub 下载加速代理。用法：在原始 GitHub 链接前加代理前缀。 */
object DownloadProxy {
    const val BASE = "https://cfgh.ikgy.top/"

    fun wrap(url: String, enabled: Boolean): String =
        if (enabled && url.startsWith("http")) BASE + url else url
}
