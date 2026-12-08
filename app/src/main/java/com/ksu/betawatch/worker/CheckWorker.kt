package com.ksu.betawatch.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.ksu.betawatch.data.BuildRepository
import java.util.concurrent.TimeUnit

/**
 * 周期后台检查：拉取 GitHub CI 构建，发现新构建时在 Repository 内部已发通知。
 */
class CheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        return try {
            val repo = BuildRepository(applicationContext)
            when (repo.refresh()) {
                is BuildRepository.Result.Success -> Result.success()
                is BuildRepository.Result.Error -> Result.retry()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "ksu_beta_check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request
            )
        }
    }
}
