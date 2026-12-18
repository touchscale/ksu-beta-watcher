package com.ksu.betawatch.data

import android.content.Context
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.model.CommitEntry
import com.ksu.betawatch.util.Notifications
import com.ksu.betawatch.util.Translator

/**
 * 负责：拉取 GitHub CI 构建 -> 过滤失败 -> 计算每版更新日志(带翻译缓存) -> 缓存 -> 新构建通知。
 */
class BuildRepository(private val context: Context) {

    private val prefs = Prefs(context)

    sealed class Result {
        data class Success(val builds: List<Build>) : Result()
        data class Error(val message: String) : Result()
    }

    fun loadCached(): List<Build> = prefs.loadBuilds().map { b ->
        if (b.versionTag != null && b.commitCount != null) b
        else applyMeta(b, prefs.getBuildMeta(b.shaFull))
    }

    /** 把缓存里的 "提交数|版本号" 应用到构建上（缺什么补什么）。 */
    private fun applyMeta(b: Build, meta: String?): Build {
        if (meta.isNullOrBlank()) return b
        val parts = meta.split('|', limit = 2)
        val count = parts.getOrNull(0)?.toLongOrNull()
        val tag = parts.getOrNull(1)?.ifBlank { null }
        return b.copy(
            commitCount = b.commitCount ?: count,
            versionTag = b.versionTag ?: tag
        )
    }

    fun getToken(): String = prefs.getToken()

    fun getCustomToken(): String = prefs.getCustomToken()

    fun tokenStateLabel(): String = prefs.tokenStateLabel()

    /** 切换到内置 Token：直接现解密调用，不在本机保存明文。 */
    fun useBuiltinToken(): Boolean = prefs.useBuiltinToken()

    fun setToken(value: String) = prefs.setToken(value)

    fun getLastCheck(): Long = prefs.getLastCheck()

    @Synchronized
    fun refresh(): Result {
        return try {
            val token = prefs.getToken().ifBlank { null }
            val limit = prefs.getBuildLimit()
            // 多取一些，过滤掉失败构建后仍能满足显示条数；GitHub 单页最多 100 条
            val fetchCount = (limit * 2).coerceIn(40, 100)
            val all = GitHubApi.fetchRuns(token, fetchCount)
            val cached = prefs.loadBuilds().associateBy { it.runId }
            val displayed = ArrayList<Build>()
            for (i in all.indices) {
                val b = all[i]
                if (!b.isSuccess) continue          // 无产物 / 失败的构建不显示
                if (displayed.size >= limit) break
                val prev = all.getOrNull(i + 1)
                val cachedCl = cached[b.runId]?.changelog.orEmpty()
                val cachedValid = cachedCl.isNotEmpty() && cachedCl.any { it.subject.isNotBlank() }
                val changelog = when {
                    // 之前翻译失败而缓存成英文原文的条目，这里重试翻译
                    cachedValid -> cachedCl.map { e ->
                        if (e.zhSubject.trim() == e.subject.trim()) e.copy(zhSubject = localizeSubject(e.subject)) else e
                    }
                    prev != null && prev.shaFull.isNotBlank() && prev.shaFull != b.shaFull ->
                        buildChangelog(prev.shaFull, b.shaFull, token)
                    else -> emptyList()
                }
                displayed.add(b.copy(changelog = changelog))
            }
            val tagged = withVersionTags(displayed, token)
            prefs.saveBuilds(tagged)
            prefs.setLastCheck(System.currentTimeMillis())
            checkAndNotify(tagged)
            Result.Success(tagged)
        } catch (e: Exception) {
            Result.Error(e.message ?: "网络错误")
        }
    }

    /** 为每个构建补上「管理器版本」括号里的编号（如 32761-6），按提交哈希缓存，缺的才联网取。 */
    private fun withVersionTags(list: List<Build>, token: String?): List<Build> {
        if (list.isEmpty()) return list
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        return try {
            val futures = list.map { b ->
                pool.submit(java.util.concurrent.Callable {
                    val cached = prefs.getBuildMeta(b.shaFull)
                    if (!cached.isNullOrBlank()) {
                        applyMeta(b, cached)
                    } else {
                        val v = try {
                            GitHubApi.fetchBuildVersion(b.shaFull, token)
                        } catch (e: Exception) {
                            null
                        }
                        if (v != null) prefs.putBuildMeta(b.shaFull, "${v.commitCount}|${v.tag.orEmpty()}")
                        b.copy(commitCount = v?.commitCount, versionTag = v?.tag)
                    }
                })
            }
            futures.map { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    private fun buildChangelog(baseSha: String, headSha: String, token: String?): List<CommitEntry> {
        val raw = try {
            GitHubApi.fetchChangelog(baseSha, headSha, token)
        } catch (e: Exception) {
            emptyList()
        }
        return raw.map { c ->
            CommitEntry(c.subject, localizeSubject(c.subject), c.author)
        }
    }

    /** 取提交信息的中文译文；优先用有效缓存，失败时原样返回。 */
    private fun localizeSubject(subject: String): String {
        if (Translator.hasCjk(subject)) return subject
        val cached = prefs.getTranslation(subject)?.trim()
        if (!cached.isNullOrEmpty() && !cached.equals(subject.trim(), ignoreCase = true)) return cached
        val z = Translator.enToZh(subject)?.trim()
        if (!z.isNullOrEmpty() && !z.equals(subject.trim(), ignoreCase = true)) {
            prefs.putTranslation(subject, z)
            return z
        }
        return subject
    }

    private fun checkAndNotify(builds: List<Build>) {
        if (builds.isEmpty()) return
        val maxId = builds.maxOf { it.runId }
        val lastId = prefs.getLastNotifiedRunId()
        if (lastId == 0L) {
            prefs.setLastNotifiedRunId(maxId)
            return
        }
        val newOnes = builds.filter { it.runId > lastId }
        if (newOnes.isNotEmpty()) {
            prefs.setLastNotifiedRunId(newOnes.maxOf { it.runId })
            newOnes.sortedByDescending { it.runId }.take(3).forEach {
                Notifications.notifyNewBuild(context, it)
            }
        }
    }
}
