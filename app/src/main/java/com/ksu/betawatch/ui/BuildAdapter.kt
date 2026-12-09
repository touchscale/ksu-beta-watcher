package com.ksu.betawatch.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.ksu.betawatch.R
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.InstalledKsu
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BuildAdapter(
    private val onDownload: (Build) -> Unit,
    private val onOpen: (Build) -> Unit,
    private val onShowChangelog: (Build) -> Unit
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
        private val titleTv: TextView = itemView.findViewById(R.id.tv_title)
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

            val statusSuffix = when {
                !b.isDone -> "  ·  构建中…"
                b.isSuccess -> ""
                else -> "  ·  ${b.conclusion ?: "失败"}"
            }
            titleTv.text = "${b.sha}  ·  ${b.title}$statusSuffix"

            downloadBtn.isEnabled = b.isDone && b.isSuccess
            downloadBtn.text = when {
                !b.isDone -> "构建中"
                !b.isSuccess -> "无产物"
                isCurrent -> "重装"
                else -> "下载"
            }
            downloadBtn.setOnClickListener { onDownload(b) }
            openBtn.setOnClickListener { onOpen(b) }
            itemView.setOnClickListener { onShowChangelog(b) }
        }
    }

    private fun formatDate(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
