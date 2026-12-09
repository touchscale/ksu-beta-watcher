package com.ksu.betawatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build as AndroidBuild
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
import com.ksu.betawatch.data.Prefs
import com.ksu.betawatch.data.UpdateChecker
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
    private lateinit var prefs: Prefs
    private lateinit var adapter: BuildAdapter
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var infoView: TextView

    private val tokenPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val t = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }?.trim()
                if (!t.isNullOrBlank()) {
                    repo.setToken(t)
                    render(repo.loadCached())
                    Toast.makeText(this, "已使用 gh_token.txt 里的 Token", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "文件内容为空", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "读取失败：${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repo = BuildRepository(this)
        prefs = Prefs(this)
        Notifications.ensureChannels(this)

        findViewById<MaterialToolbar>(R.id.toolbar).setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh -> { refresh(); true }
                R.id.action_check_update -> { doCheckUpdate(manual = true); true }
                R.id.action_download_settings -> { showDownloadSettingsDialog(); true }
                R.id.action_token -> { showTokenChoiceDialog(); true }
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

        // 打开应用自动检查更新
        doCheckUpdate(manual = false)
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
        if (url.isBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- 应用自身更新检查 ----------

    private fun currentVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun doCheckUpdate(manual: Boolean) {
        if (manual) Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show()
        Thread {
            val result = UpdateChecker.check(this, repo.getToken())
            runOnUiThread {
                when (result) {
                    is UpdateChecker.Result.Update -> {
                        android.util.Log.i("KSUBeta", "update available: ${result.info.latestVersion}")
                        val info = result.info
                        val lastShown = prefs.getLastShownUpdateVersion()
                        if (manual || info.latestVersion != lastShown) {
                            showUpdateDialog(info)
                            prefs.setLastShownUpdateVersion(info.latestVersion)
                        }
                    }
                    UpdateChecker.Result.NoUpdate -> {
                        android.util.Log.i("KSUBeta", "update check: no update")
                        if (manual) Toast.makeText(this, "已是最新版本 v${currentVersionName()}", Toast.LENGTH_SHORT).show()
                    }
                    is UpdateChecker.Result.Error -> {
                        android.util.Log.i("KSUBeta", "update check failed: ${result.message}")
                        if (manual) Toast.makeText(this, "检查更新失败：${result.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun showUpdateDialog(info: UpdateChecker.Info) {
        val sb = StringBuilder()
        sb.append("当前版本：v${info.currentVersion}\n")
        sb.append("最新版本：v${info.latestVersion}\n\n")
        if (info.entries.isEmpty()) {
            sb.append("（本次更新无详细变更记录）")
        } else {
            sb.append("【中文更新日志】\n")
            info.entries.forEachIndexed { i, e -> sb.append("${i + 1}. ${e.zh}\n") }
            sb.append("\n【English Changelog】\n")
            info.entries.forEachIndexed { i, e -> sb.append("${i + 1}. ${e.en}\n") }
        }
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val tv = TextView(this).apply {
            text = sb.toString()
            setPadding(pad, pad / 2, pad, 0)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("发现新版本 v${info.latestVersion}")
            .setView(scroll)
            .setPositiveButton("下载") { _, _ -> startSelfUpdate(info) }
            .setNegativeButton("以后再说", null)
            .show()
    }

    /** 检测到新版本后：直接下载 APK 并拉起安装器。 */
    private fun startSelfUpdate(info: UpdateChecker.Info) {
        val token = repo.getToken()
        if (token.isBlank()) {
            showTokenDialog(true)
            return
        }
        val assetId = info.apkAssetId
        if (assetId == null) {
            openUrl(info.releaseUrl)   // 没有 APK 资产时退回打开 release 页
            return
        }
        ApkDownloader.downloadSelfUpdateAndInstall(this, assetId, info.latestVersion, token)
    }

    // ---------- 设置 Token ----------

    private fun showTokenChoiceDialog() {
        val options = arrayOf("使用自带的 Token（gh_token.txt）", "自己设置")
        AlertDialog.Builder(this)
            .setTitle("设置 GitHub Token")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> tokenPicker.launch(arrayOf("*/*"))
                    1 -> showTokenDialog()
                }
            }
            .setNegativeButton("取消", null)
            .show()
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

    private fun showDownloadSettingsDialog() {
        val p = Prefs(this)
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val subInput = EditText(this).apply {
            setText(p.getDownloadSubdir())
            hint = "Download 下的子目录，如 KSU"
        }
        val delCheck = CheckBox(this).apply {
            text = "安装完成后删除安装包（公共 Download 里那份）"
            isChecked = p.getDeleteAfterInstall()
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(this@MainActivity).apply { text = "下载目录：Download/" })
            addView(subInput)
            addView(delCheck)
        }
        AlertDialog.Builder(this)
            .setTitle("下载设置")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                p.setDownloadSubdir(subInput.text.toString())
                p.setDeleteAfterInstall(delCheck.isChecked)
                Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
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
