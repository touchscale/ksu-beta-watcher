package com.ksu.betawatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build as AndroidBuild
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.MaterialToolbar
import com.ksu.betawatch.R
import com.ksu.betawatch.data.BuildRepository
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.ApkDownloader
import com.ksu.betawatch.util.InstalledKsu
import com.ksu.betawatch.util.Notifications
import com.ksu.betawatch.worker.CheckWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var repo: BuildRepository
    private lateinit var adapter: BuildAdapter
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var infoView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repo = BuildRepository(this)
        Notifications.ensureChannels(this)

        findViewById<MaterialToolbar>(R.id.toolbar).setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh -> { refresh(); true }
                R.id.action_token -> { showTokenDialog(); true }
                else -> false
            }
        }

        swipe = findViewById(R.id.swipe)
        recycler = findViewById(R.id.recycler)
        emptyView = findViewById(R.id.empty)
        infoView = findViewById(R.id.info)

        adapter = BuildAdapter(
            onDownload = { b ->
                val token = repo.getToken()
                if (token.isBlank()) showTokenDialog(true) else ApkDownloader.handle(this, b, token)
            },
            onOpen = { b -> openUrl(b.runUrl) }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
        swipe.setOnRefreshListener { refresh() }

        requestNotifyPermissionIfNeeded()
        CheckWorker.schedule(this)

        render(repo.loadCached())
        refresh()
    }

    private fun refresh() {
        swipe.isRefreshing = true
        Thread {
            val result = repo.refresh()
            runOnUiThread {
                swipe.isRefreshing = false
                when (result) {
                    is BuildRepository.Result.Success -> {
                        render(result.builds)
                        Toast.makeText(this, "已更新", Toast.LENGTH_SHORT).show()
                    }
                    is BuildRepository.Result.Error ->
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun render(list: List<Build>) {
        val inst = InstalledKsu.read(this)
        val latest = list.maxByOrNull { it.runId }
        android.util.Log.i(
            "KSUBeta",
            "KSU installed=${inst.versionName} sha=${inst.sha} latest=${latest?.versionLabel} latestSha=${latest?.sha} match=${InstalledKsu.matches(latest?.sha, inst.sha)}"
        )
        adapter.installedSha = inst.sha
        adapter.latestRunId = list.maxOfOrNull { it.runId } ?: 0L
        adapter.submit(list.take(15))
        val empty = list.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        recycler.visibility = if (empty) View.GONE else View.VISIBLE
        updateInfo(inst, list)
    }

    private fun updateInfo(inst: InstalledKsu.Info, list: List<Build>) {
        val installedStr = if (inst.installed) "已装 ${inst.label}" else "未检测到 KernelSU"
        val latest = list.maxByOrNull { it.runId }
        val latestStr = latest?.let { "最新 ${it.versionLabel}" } ?: "最新 -"
        val updateHint = if (inst.installed && latest != null &&
            !InstalledKsu.matches(latest.sha, inst.sha)
        ) "  ·  ⬆ 有更新" else ""
        val tokenState = if (repo.getToken().isBlank()) "未设 Token" else "Token 已设"
        infoView.text = "$installedStr  ·  $latestStr$updateHint  ·  $tokenState"
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTokenDialog(promptOnly: Boolean = false) {
        val input = EditText(this).apply {
            setText(repo.getToken())
            hint = "github_pat_... 或 ghp_..."
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("设置 GitHub Token")
            .setMessage("下载 APK 需要一个带 Actions: read 权限的 GitHub token。仅保存在本机。生成：GitHub → Settings → Developer settings → Personal access tokens。")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                repo.setToken(input.text.toString().trim())
                render(repo.loadCached())
                if (promptOnly) Toast.makeText(this, "已保存 Token", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun requestNotifyPermissionIfNeeded() {
        if (AndroidBuild.VERSION.SDK_INT >= AndroidBuild.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
                )
            }
        }
    }
}
