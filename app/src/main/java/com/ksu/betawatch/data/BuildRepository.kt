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

    fun loadCached(): List<Build> = prefs.loadBuilds()

    fun getToken(): String = prefs.getToken()

    fun setToken(value: String) = prefs.setToken(value)

    fun getLastCheck(): Long = prefs.getLastCheck()

    fun refresh(): Result {
        return try {
            val token = prefs.getToken().ifBlank { null }
            val all = GitHubApi.fetchRuns(token, 40)
            val cached = prefs.loadBuilds().associateBy { it.runId }
            val displayed = ArrayList<Build>()
            for (i in all.indices) {
                val b = all[i]
                if (!b.isSuccess) continue          // 无产物 / 失败的构建不显示
                if (displayed.size >= 15) break
                val prev = all.getOrNull(i + 1)
                val cachedCl = cached[b.runId]?.changelog.orEmpty()
                val changelog = when {
                    cachedCl.isNotEmpty() -> cachedCl
                    prev != null && prev.shaFull.isNotBlank() && prev.shaFull != b.shaFull ->
                        buildChangelog(prev.shaFull, b.shaFull, token)
                    else -> emptyList()
                }
                displayed.add(b.copy(changelog = changelog))
            }
            prefs.saveBuilds(displayed)
            prefs.setLastCheck(System.currentTimeMillis())
            checkAndNotify(displayed)
            Result.Success(displayed)
        } catch (e: Exception) {
            Result.Error(e.message ?: "网络错误")
        }
    }

    private fun buildChangelog(baseSha: String, headSha: String, token: String?): List<CommitEntry> {
        val raw = try {
            GitHubApi.fetchChangelog(baseSha, headSha, token)
        } catch (e: Exception) {
            emptyList()
        }
        return raw.map { c ->
            val en = if (c.author.isNotBlank()) "${c.subject} by ${c.author}" else c.subject
            val zhSubject = prefs.getTranslation(c.subject)
                ?: Translator.enToZh(c.subject)?.also { prefs.putTranslation(c.subject, it) }
                ?: c.subject
            val zh = if (c.author.isNotBlank()) "$zhSubject by ${c.author}" else zhSubject
            CommitEntry(en, zh)
        }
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
