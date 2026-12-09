package com.ksu.betawatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build as AndroidBuild
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.ksu.betawatch.R
import com.ksu.betawatch.data.BuildRepository
import com.ksu.betawatch.data.Prefs
import com.ksu.betawatch.data.UpdateChecker
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.ApkDownloader
import com.ksu.betawatch.util.DownloadProxy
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
    private var downloadDialog: AlertDialog? = null

    private lateinit var screenHome: View
    private lateinit var screenSettings: View
    private lateinit var navHome: View
    private lateinit var navSettings: View
    private lateinit var settingsGeneral: LinearLayout
    private lateinit var settingsDownload: LinearLayout
    private lateinit var aboutText: TextView

    private var rowLimit: TextView? = null
    private var rowProxy: TextView? = null
    private var rowToken: TextView? = null
    private var rowDownload: TextView? = null
    private var rowUpdate: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repo = BuildRepository(this)
        prefs = Prefs(this)
        Notifications.ensureChannels(this)

        swipe = findViewById(R.id.swipe)
        recycler = findViewById(R.id.recycler)
        emptyView = findViewById(R.id.empty)
        infoView = findViewById(R.id.info)

        screenHome = findViewById(R.id.screen_home)
        screenSettings = findViewById(R.id.screen_settings)
        navHome = findViewById(R.id.nav_home)
        navSettings = findViewById(R.id.nav_settings)
        settingsGeneral = findViewById(R.id.settings_general)
        settingsDownload = findViewById(R.id.settings_download)
        aboutText = findViewById(R.id.about_text)

        setupSettings()
        navHome.setOnClickListener { selectTab(0) }
        navSettings.setOnClickListener { selectTab(1) }
        selectTab(0)

        adapter = BuildAdapter(
            onDownload = { b -> startBuildDownload(b) },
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

    // ---------- 底部导航 / 设置页 ----------

    private fun selectTab(index: Int) {
        screenHome.visibility = if (index == 0) View.VISIBLE else View.GONE
        screenSettings.visibility = if (index == 1) View.VISIBLE else View.GONE
        val selectedColor = ContextCompat.getColor(this, R.color.primary)
        val normalColor = ContextCompat.getColor(this, R.color.nav_icon)
        styleNavItem(index == 0, R.id.nav_home_icon, R.id.nav_home_text, selectedColor, normalColor)
        styleNavItem(index == 1, R.id.nav_settings_icon, R.id.nav_settings_text, selectedColor, normalColor)
        if (index == 1) updateSettingsSummaries()
    }

    private fun styleNavItem(
        selected: Boolean,
        iconId: Int,
        textId: Int,
        selectedColor: Int,
        normalColor: Int
    ) {
        val icon = findViewById<android.widget.ImageView>(iconId)
        val text = findViewById<TextView>(textId)
        val color = if (selected) selectedColor else normalColor
        icon.setColorFilter(color)
        icon.alpha = if (selected) 1f else 0.65f
        text.setTextColor(color)
        text.alpha = if (selected) 1f else 0.65f
    }

    private fun setupSettings() {
        rowLimit = addSettingRow(settingsGeneral, "拉取条数") { showBuildLimitDialog() }
        rowProxy = addSettingRow(settingsGeneral, "下载代理") { showProxyDialog() }
        rowToken = addSettingRow(settingsDownload, "GitHub Token") { showTokenChoiceDialog() }
        rowDownload = addSettingRow(settingsDownload, "下载设置") { showDownloadSettingsDialog() }
        rowUpdate = addSettingRow(settingsDownload, "检查更新") { doCheckUpdate(manual = true) }
        updateSettingsSummaries()
    }

    private fun addSettingRow(container: LinearLayout, title: String, onClick: () -> Unit): TextView {
        val density = resources.displayMetrics.density
        if (container.childCount > 0) {
            val divider = View(this)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (density).toInt().coerceAtLeast(1)
            )
            lp.marginStart = (20 * density).toInt()
            divider.layoutParams = lp
            divider.setBackgroundColor(ContextCompat.getColor(this, R.color.nav_stroke))
            container.addView(divider)
        }
        val row = layoutInflater.inflate(R.layout.item_setting_row, container, false)
        row.findViewById<TextView>(R.id.row_title).text = title
        val summary = row.findViewById<TextView>(R.id.row_summary)
        row.setOnClickListener { onClick() }
        container.addView(row)
        return summary
    }

    private fun updateSettingsSummaries() {
        rowLimit?.text = "首页最多显示 ${prefs.getBuildLimit()} 条"
        rowProxy?.text = if (prefs.getUseProxy()) {
            "已开启 · ${DownloadProxy.BASE}"
        } else {
            "未开启（直连 GitHub）"
        }
        rowToken?.text = repo.tokenStateLabel()
        rowDownload?.text = "Download/${prefs.getDownloadSubdir()} · 安装完成后删除安装包：${
            if (prefs.getDeleteAfterInstall()) "开" else "关"
        }"
        rowUpdate?.text = "当前版本 v${currentVersionName()}"
        aboutText.text = "KSUBetaWatcher v${currentVersionName()} · 监控 tiann/KernelSU CI 构建"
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
        adapter.submit(list.take(prefs.getBuildLimit()))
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
        val tokenState = repo.tokenStateLabel()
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
        val dialog = AlertDialog.Builder(this)
            .setTitle("发现新版本 v${info.latestVersion}")
            .setView(scroll)
            .setPositiveButton("下载", null)
            .setNegativeButton("以后再说", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                startSelfUpdate(info, dialog)
            }
        }
        dialog.show()
    }

    /** 检测到新版本后：下载 APK 并拉起安装器，按钮文字实时显示百分比。 */
    private fun startSelfUpdate(info: UpdateChecker.Info, dialog: AlertDialog) {
        val token = repo.getToken()
        if (token.isBlank()) {
            showTokenChoiceDialog()
            return
        }
        val assetId = info.apkAssetId
        if (assetId == null) {
            openUrl(info.releaseUrl)   // 没有 APK 资产时退回打开 release 页
            return
        }
        val btn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val cancelBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        btn.isEnabled = false
        btn.text = "0%"
        cancelBtn.text = "隐藏"
        ApkDownloader.downloadSelfUpdateAndInstall(
            this, assetId, info.apkUrl, info.latestVersion, token,
            onProgress = { pct ->
                runOnUiThread {
                    btn.text = if (pct < 0) "下载中…" else "$pct%"
                }
            },
            onFinished = { ok, msg ->
                runOnUiThread {
                    dialog.dismiss()
                    if (!ok) Toast.makeText(this, msg ?: "下载失败", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    // ---------- 设置 Token ----------

    /** 下载内测包：弹窗显示百分比进度，同时更新通知栏进度。 */
    private fun startBuildDownload(b: Build) {
        val token = repo.getToken()
        if (token.isBlank()) {
            showTokenChoiceDialog()
            return
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = true
        }
        val pctView = TextView(this).apply {
            text = "0%"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, 0)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(bar)
            addView(pctView)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("正在下载 ${b.versionLabel}")
            .setView(wrap)
            .setCancelable(false)
            .setNegativeButton("隐藏") { d, _ -> d.dismiss() }
            .create()
        downloadDialog = dialog
        dialog.show()

        ApkDownloader.handle(
            this, b, token,
            onProgress = { pct ->
                runOnUiThread {
                    if (pct < 0) {
                        bar.isIndeterminate = true
                        pctView.text = "下载中…"
                    } else {
                        bar.isIndeterminate = false
                        bar.progress = pct
                        pctView.text = "$pct%"
                    }
                }
            },
            onFinished = { ok, msg ->
                runOnUiThread {
                    downloadDialog?.takeIf { it.isShowing }?.dismiss()
                    downloadDialog = null
                    if (!ok) Toast.makeText(this, msg ?: "下载失败", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun showTokenChoiceDialog() {
        val current = repo.tokenStateLabel()
        val options = arrayOf("使用内置 Token（推荐，无需填写）", "使用自己的 Token")
        AlertDialog.Builder(this)
            .setTitle("GitHub Token · 当前：$current")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> useBuiltinToken()
                    1 -> showTokenDialog()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 使用内置（AES-GCM 加密写在 APK 内）的 Token，选择后直接解密调用。 */
    private fun useBuiltinToken() {
        if (!repo.useBuiltinToken()) {
            Toast.makeText(this, "内置 Token 解密失败", Toast.LENGTH_SHORT).show()
            render(repo.loadCached())
            return
        }
        updateSettingsSummaries()
        render(repo.loadCached())
        Toast.makeText(this, "已使用内置 Token", Toast.LENGTH_SHORT).show()
    }

    private fun showTokenDialog(promptOnly: Boolean = false) {
        val input = EditText(this).apply {
            setText(repo.getCustomToken())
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
            .setMessage("下载 APK 需要一个带 Actions: read 权限的 GitHub token。留空保存表示清除。若不想填写，可直接选择「使用内置 Token」。")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                repo.setToken(input.text.toString().trim())
                updateSettingsSummaries()
                render(repo.loadCached())
                Toast.makeText(this, "已保存 Token", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("用内置的") { _, _ -> useBuiltinToken() }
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
                updateSettingsSummaries()
                Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 拉取条数设置：1~100 的整数，保存前校验。 */
    private fun showBuildLimitDialog() {
        val p = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            setText(p.getBuildLimit().toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1-100"
            setSelectAllOnFocus(true)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(this@MainActivity).apply { text = "首页最多显示多少条内测构建（1~100，默认 15）" })
            addView(input)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("拉取条数")
            .setView(wrap)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim()
                val n = raw.toIntOrNull()
                when {
                    raw.isEmpty() -> input.error = "请输入 1~100 的整数"
                    n == null -> input.error = "只能输入整数"
                    n < 1 || n > 100 -> input.error = "取值范围 1~100"
                    else -> {
                        p.setBuildLimit(n)
                        updateSettingsSummaries()
                        dlg.dismiss()
                        Toast.makeText(this, "已保存：$n 条", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                }
            }
        }
        dlg.show()
    }

    /** 下载代理开关：开启后内测包与自身更新走 gh.dpik.top。 */
    private fun showProxyDialog() {
        val p = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val cb = CheckBox(this).apply {
            text = "使用 ${DownloadProxy.BASE} 加速下载"
            isChecked = p.getUseProxy()
        }
        val tip = TextView(this).apply {
            text = "开启后，内测包和应用自身更新会经该代理下载；代理不可用时自动回退直连。注意：代理服务能看到请求内容，内测包下载还会带上你的 GitHub Token。"
            textSize = 13f
            setPadding(0, pad / 2, 0, 0)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(cb)
            addView(tip)
        }
        AlertDialog.Builder(this)
            .setTitle("下载代理")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                p.setUseProxy(cb.isChecked)
                updateSettingsSummaries()
                Toast.makeText(
                    this,
                    if (cb.isChecked) "已开启代理下载" else "已关闭代理下载",
                    Toast.LENGTH_SHORT
                ).show()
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
