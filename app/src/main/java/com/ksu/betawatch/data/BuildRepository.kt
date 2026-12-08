package com.ksu.betawatch.data

import android.content.Context
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.Notifications

/**
 * 负责：拉取 GitHub CI 构建 -> 缓存 -> 发现新构建 -> 发通知。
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
            val builds = GitHubApi.fetchRuns(token)
            android.util.Log.i("KSUBeta", "fetched ${builds.size} builds")
            prefs.saveBuilds(builds)
            prefs.setLastCheck(System.currentTimeMillis())
            checkAndNotify(builds)
            Result.Success(builds)
        } catch (e: Exception) {
            android.util.Log.e("KSUBeta", "refresh failed", e)
            Result.Error(e.message ?: "网络错误")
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
