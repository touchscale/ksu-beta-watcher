package com.ksu.betawatch.model

/**
 * 一次 GitHub Actions「Build Manager」CI 构建。
 */
data class Build(
    val runId: Long,
    val runNumber: Long,      // #ci_ 编号
    val sha: String,          // 短提交哈希（展示用）
    val shaFull: String,      // 完整提交哈希（compare 用）
    val title: String,        // 提交信息（首行）
    val status: String,       // queued / in_progress / completed
    val conclusion: String?,  // success / failure / ...
    val createdAt: Long,      // epoch millis
    val runUrl: String
) {
    val versionLabel: String get() = "#ci_$runNumber"
    val isDone: Boolean get() = status == "completed"
    val isSuccess: Boolean get() = conclusion == "success"
}
