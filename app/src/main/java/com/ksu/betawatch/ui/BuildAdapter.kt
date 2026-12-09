package com.ksu.betawatch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.ksu.betawatch.R
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.InstalledKsu
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BuildAdapter(
    private val onDownload: (Build) -> Unit,
    private val onOpen: (Build) -> Unit
) : RecyclerView.Adapter<BuildAdapter.VH>() {

    private val items = ArrayList<Build>()
    var installedSha: String? = null
    var latestRunId: Long = 0L

    fun submit(list: List<Build>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_release, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val titleTv: TextView = itemView.findViewById(R.id.tv_title)
        private val branchTv: TextView = itemView.findViewById(R.id.tv_branch)
        private val versionTv: TextView = itemView.findViewById(R.id.tv_version)
        private val dateTv: TextView = itemView.findViewById(R.id.tv_date)
        private val changelogTv: TextView = itemView.findViewById(R.id.tv_changelog)
        private val zhTv: TextView = itemView.findViewById(R.id.tv_zh)
        private val downloadBtn: TextView = itemView.findViewById(R.id.btn_download)
        private val copyBtn: TextView = itemView.findViewById(R.id.btn_copy)
        private val openBtn: TextView = itemView.findViewById(R.id.btn_open)

        fun bind(b: Build) {
            val isCurrent = InstalledKsu.matches(b.sha, installedSha)
            val isLatest = b.runId == latestRunId
            val tag = when {
                isCurrent && isLatest -> "   ✓ 当前·最新"
                isCurrent -> "   ✓ 当前"
                isLatest -> "   ⬆ 最新"
                else -> ""
            }
            titleTv.text = "Manager"
            branchTv.text = "Branch: main"
            versionTv.text = b.versionLabel + tag
            dateTv.text = formatDate(b.createdAt)

            // 引号框：英文原文（与 Telegram 一致，每条一行，无序号）
            if (b.changelog.isEmpty()) {
                changelogTv.text = "（无更新日志）"
            } else {
                changelogTv.text = b.changelog.joinToString("\n") { it.en }
            }

            // 中文翻译另起一行
            if (b.changelog.isEmpty()) {
                zhTv.visibility = View.GONE
            } else {
                zhTv.visibility = View.VISIBLE
                zhTv.text = "中文：\n" + b.changelog.mapIndexed { i, e -> "${i + 1}. ${e.zh}" }.joinToString("\n")
            }

            downloadBtn.isEnabled = b.isSuccess
            downloadBtn.text = if (isCurrent) "重装" else "下载"
            downloadBtn.setOnClickListener { onDownload(b) }

            openBtn.setOnClickListener { onOpen(b) }

            copyBtn.setOnClickListener {
                val block = buildCopyText(b)
                val cm = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("KSU ${b.versionLabel}", block))
                Toast.makeText(itemView.context, "已复制 ${b.versionLabel} 更新日志", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 复制用的整段文本（Manager / Branch / #ci + 英文提交，和 Telegram 一致）。 */
    private fun buildCopyText(b: Build): String {
        val sb = StringBuilder()
        sb.append("Manager\n")
        sb.append("Branch: main\n")
        sb.append(b.versionLabel)
        if (b.changelog.isNotEmpty()) {
            sb.append("\n\n")
            sb.append(b.changelog.joinToString("\n") { it.en })
        }
        return sb.toString()
    }

    private fun formatDate(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
