package com.ksu.betawatch.data

import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.DownloadProxy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

/**
 * KernelSU 的 CI（GitHub Actions「Build Manager」工作流）客户端。
 * 监控 main 分支的构建：列表无需 token（公开 API）；下载 APK 需要 GitHub token（Actions: read）。
 */
object GitHubApi {

    private const val OWNER = "tiann"
    private const val REPO = "KernelSU"
    private const val WORKFLOW = "build-manager.yml"
    private const val BRANCH = "main"
    private const val API = "https://api.github.com"
    private const val UA = "KSUBetaWatcher/1.0"

    /** 一条提交（用于更新日志原始数据）。 */
    data class RawCommit(val subject: String, val author: String)

    fun fetchRuns(token: String?, limit: Int = 15): List<Build> {
        val url = "$API/repos/$OWNER/$REPO/actions/workflows/$WORKFLOW/runs?branch=$BRANCH&per_page=$limit"
        val body = httpGet(url, token)
        val arr = JSONObject(body).getJSONArray("workflow_runs")
        val out = ArrayList<Build>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val headSha = o.optString("head_sha", "")
            out += Build(
                runId = o.getLong("id"),
                runNumber = o.optLong("run_number", 0),
                sha = headSha.take(10),
                shaFull = headSha,
                title = firstLine(o.optString("display_title", o.optString("name", ""))),
                status = o.optString("status", ""),
                conclusion = if (o.isNull("conclusion")) null else o.optString("conclusion"),
                createdAt = parseIso(o.optString("created_at")),
                runUrl = o.optString("html_url", "")
            )
        }
        out.sortByDescending { it.runId }
        return out
    }

    /**
     * 拉取某次构建相对上一次构建之间的提交列表（与 Telegram CI 机器人格式一致：
     * "subject by 作者"）。
     */
    fun fetchChangelog(baseSha: String, headSha: String, token: String?): List<RawCommit> {
        if (baseSha.isBlank() || headSha.isBlank() || baseSha == headSha) return emptyList()
        val url = "$API/repos/$OWNER/$REPO/compare/${baseSha}...${headSha}"
        val body = httpGet(url, token)
        val arr = JSONObject(body).getJSONArray("commits")
        val out = ArrayList<RawCommit>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val msg = o.getJSONObject("commit").getString("message")
            val subject = msg.lineSequence().firstOrNull()?.trim().orEmpty()
            if (subject.isEmpty()) continue
            val author = o.optJSONObject("author")?.optString("login").orEmpty()
                .ifBlank { o.getJSONObject("commit").optJSONObject("author")?.optString("name").orEmpty() }
            out.add(RawCommit(subject, author))
        }
        return out
    }

    /** 找到某次构建的最终 manager APK 产物，返回 (artifactId, sizeBytes)，找不到返回 null。 */
    fun findManagerArtifact(runId: Long, token: String?): Pair<Long, Long>? {
        // 一次构建可能有 30+ 个产物（各内核 LKM、ksud 等），manager 往往排在最后，
        // API 默认每页只返回 30 条，必须翻页才能找到。
        var page = 1
        while (page <= 10) {
            val url = "$API/repos/$OWNER/$REPO/actions/runs/$runId/artifacts?per_page=100&page=$page"
            val body = httpGet(url, token)
            val root = JSONObject(body)
            val arr = root.getJSONArray("artifacts")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("name") == "manager" && !o.optBoolean("expired", false)) {
                    return o.getLong("id") to o.optLong("size_in_bytes", 0)
                }
            }
            val total = root.optInt("total_count", 0)
            if (page * 100 >= total || arr.length() < 100) break
            page++
        }
        return null
    }

    /** 下载 artifact zip 并解出其中的 .apk，返回本地 APK 文件。 */
    fun downloadApk(
        artifactId: Long,
        token: String,
        destDir: File,
        useProxy: Boolean = false,
        onProgress: ((read: Long, total: Long) -> Unit)? = null
    ): File {
        val url = DownloadProxy.wrap("$API/repos/$OWNER/$REPO/actions/artifacts/$artifactId/zip", useProxy)
        val zipFile = File(destDir, "manager-$artifactId.zip")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            instanceFollowRedirects = true
            connectTimeout = 30000
            readTimeout = 180000
        }
        if (conn.responseCode !in 200..299) {
            throw IOException("APK 产物下载失败 HTTP ${conn.responseCode}")
        }
        conn.inputStream.use { input ->
            zipFile.outputStream().use { out ->
                val total = conn.contentLengthLong
                val buf = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    read += n
                    onProgress?.invoke(read, total)
                }
            }
        }

        var apk: File? = null
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".apk", true)) {
                    val f = File(destDir, "KernelSU-$artifactId.apk")
                    f.outputStream().use { out -> zis.copyTo(out) }
                    apk = f
                    break
                }
                entry = zis.nextEntry
            }
        }
        zipFile.delete()
        return apk ?: throw IOException("产物里没有找到 APK")
    }

    /** 一次构建的版本信息：提交总数 + 展示用版本号（tag 版本 + versionCode，如 3.3.1-32761）。 */
    data class BuildVersion(val commitCount: Long, val tag: String?)

    /**
     * 版本号规则与 KernelSU 管理器一致：
     * - `#ci_` 后面用该提交上的提交总数（git rev-list --count HEAD）；
     * - versionCode = 30000 + 提交总数；
     * - 版本名前缀取该提交之前最近的 tag（如 v3.3.1 → 3.3.1），最终形如 `3.3.1-32761`。
     */
    fun fetchBuildVersion(sha: String, token: String?): BuildVersion? {
        if (sha.length < 7) return null
        val count = try {
            fetchCommitCount(sha, token)
        } catch (e: Exception) {
            return null
        }
        val base = try {
            nearestTagVersion(count, token)
        } catch (e: Exception) {
            null
        }
        val code = 30000L + count
        return BuildVersion(count, if (base != null) "$base-$code" else "$code")
    }

    @Volatile
    private var tagListCache: List<Pair<String, String>>? = null
    private val tagCountCache = HashMap<String, Long>()

    /** tags 按 API 返回顺序（新→旧），取提交数不超过该构建的最近一个 tag。 */
    @Synchronized
    private fun nearestTagVersion(buildCount: Long, token: String?): String? {
        val tags = tagListCache ?: fetchTags(token).also { tagListCache = it }
        for ((name, sha) in tags) {
            val c = tagCountCache[sha] ?: try {
                fetchCommitCount(sha, token)
            } catch (e: Exception) {
                continue
            }.also { tagCountCache[sha] = it }
            if (c <= buildCount) return name.removePrefix("v").removePrefix("V")
        }
        return null
    }

    private fun fetchTags(token: String?): List<Pair<String, String>> {
        val body = httpGet("$API/repos/$OWNER/$REPO/tags?per_page=100", token)
        val arr = JSONArray(body)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            o.getString("name") to o.getJSONObject("commit").getString("sha")
        }
    }

    /** 该提交上的提交总数：用 commits 列表的 Link rel="last" 页码得到。 */
    private fun fetchCommitCount(sha: String, token: String?): Long {
        val conn = openConn("$API/repos/$OWNER/$REPO/commits?sha=$sha&per_page=1", token)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("GitHub API $code")
            conn.inputStream.use { it.readBytes() }
            val link = conn.getHeaderField("Link") ?: return 1L
            return Regex("""[?&]page=(\d+)>; rel="last"""").find(link)
                ?.groupValues?.get(1)?.toLongOrNull() ?: 1L
        } finally {
            conn.disconnect()
        }
    }

    private fun openConn(
        url: String,
        token: String?,
        accept: String = "application/vnd.github+json"
    ): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", UA)
        setRequestProperty("Accept", accept)
        if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
        connectTimeout = 20000
        readTimeout = 30000
    }

    private fun httpGet(
        url: String,
        token: String?,
        accept: String = "application/vnd.github+json"
    ): String {
        val conn = openConn(url, token, accept)
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(200)
            throw IOException("GitHub API $code ${err ?: ""}".trim())
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun firstLine(s: String): String = s.lineSequence().firstOrNull()?.take(160) ?: ""

    private fun parseIso(s: String): Long = try {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        fmt.parse(s)?.time ?: 0L
    } catch (e: Exception) {
        0L
    }
}
