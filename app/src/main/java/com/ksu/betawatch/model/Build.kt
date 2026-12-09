package com.ksu.betawatch.model

/**
 * 一条更新日志：英文原文 subject、中文译文 zhSubject、作者。
 * 内联展示用英文 enLine（"subject by 作者"）；复制用中文 zhLine（"中文，作者 作者"）。
 */
data class CommitEntry(val subject: String, val zhSubject: String, val author: String) {
    val enLine: String get() = if (author.isBlank()) subject else "$subject by $author"
    val zhLine: String get() = if (author.isBlank()) zhSubject else "$zhSubject，作者 $author"
}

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
    val runUrl: String,
    val changelog: List<CommitEntry> = emptyList(),
    /** 与 KernelSU 管理器「管理器版本」括号内一致，如 "32761-6"；未知为 null。 */
    val versionTag: String? = null
) {
    val versionLabel: String get() = "#ci_$runNumber"
    val isDone: Boolean get() = status == "completed"
    val isSuccess: Boolean get() = conclusion == "success"
}
