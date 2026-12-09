package com.ksu.betawatch.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.ksu.betawatch.R
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.model.CommitEntry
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
        private val versionTv: TextView = itemView.findViewById(R.id.tv_version)
        private val dateTv: TextView = itemView.findViewById(R.id.tv_date)
        private val metaTv: TextView = itemView.findViewById(R.id.tv_meta)
        private val changelogTv: TextView = itemView.findViewById(R.id.tv_changelog)
        private val downloadBtn: TextView = itemView.findViewById(R.id.btn_download)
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
            versionTv.text = b.versionLabel + tag
            dateTv.text = formatDate(b.createdAt)
            metaTv.text = "Manager · Branch: main · ${b.sha}"
            changelogTv.text = formatChangelog(b.changelog)

            downloadBtn.isEnabled = b.isSuccess
            downloadBtn.text = if (isCurrent) "重装" else "下载"
            downloadBtn.setOnClickListener { onDownload(b) }
            openBtn.setOnClickListener { onOpen(b) }
        }
    }

    /** 中文在上、英文在下、12345 编号。 */
    private fun formatChangelog(list: List<CommitEntry>): String {
        if (list.isEmpty()) return "（无更新日志）"
        val sb = StringBuilder()
        sb.append("【中文】\n")
        list.forEachIndexed { i, e -> sb.append("${i + 1}. ${e.zh}\n") }
        sb.append("\n【English】\n")
        list.forEachIndexed { i, e -> sb.append("${i + 1}. ${e.en}\n") }
        return sb.toString().trimEnd()
    }

    private fun formatDate(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
