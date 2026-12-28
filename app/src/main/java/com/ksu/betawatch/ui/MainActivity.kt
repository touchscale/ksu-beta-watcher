package com.ksu.betawatch.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build as AndroidBuild
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.ksu.betawatch.R
import com.ksu.betawatch.data.BuildRepository
import com.ksu.betawatch.data.Prefs
import com.ksu.betawatch.data.UpdateChecker
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.ApkDownloader
import com.ksu.betawatch.util.AstraIslandReporter
import com.ksu.betawatch.util.AlarmScheduler
import com.ksu.betawatch.util.AutoStartHelper
import com.ksu.betawatch.util.RootKeepAlive
import com.ksu.betawatch.util.DownloadProxy
import com.ksu.betawatch.util.InstalledKsu
import com.ksu.betawatch.util.MonitorService
import com.ksu.betawatch.util.Notifications
import com.ksu.betawatch.worker.CheckWorker

class MainActivity : AppCompatActivity() {

    private lateinit var repo: BuildRepository
    private lateinit var prefs: Prefs
    private var downloadDialog: AlertDialog? = null

    private var buildsState by mutableStateOf<List<Build>>(emptyList())
    private var infoState by mutableStateOf("")
    private var tabState by mutableIntStateOf(0)
    private var refreshing by mutableStateOf(false)
    private var installedSha by mutableStateOf<String?>(null)
    private var latestRunId by mutableLongStateOf(0L)
    private var permTick by mutableIntStateOf(0)

    private val autoRefreshHandler = Handler(Looper.getMainLooper())
    private val autoRefreshTask = object : Runnable {
        override fun run() {
            if (!refreshing) refresh(silent = true)
            autoRefreshHandler.postDelayed(this, 60_000L)
        }
    }
    private var settingsTick by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        permTick++
        autoRefreshHandler.removeCallbacks(autoRefreshTask)
        autoRefreshHandler.postDelayed(autoRefreshTask, 60_000L)
        if (!refreshing && System.currentTimeMillis() - prefs.getLastCheck() > 60_000L) {
            refresh(silent = true)
        }
    }

    override fun onPause() {
        autoRefreshHandler.removeCallbacks(autoRefreshTask)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = BuildRepository(this)
        prefs = Prefs(this)
        Notifications.ensureChannels(this)

        setContent {
            val tick = settingsTick
            val ptick = permTick
            KsuApp(
                builds = buildsState,
                info = infoState,
                tab = tabState,
                version = currentVersionName(),
                refreshing = refreshing,
                installedSha = installedSha,
                latestRunId = latestRunId,
                settings = settingsSummary(tick),
                permissions = permissionSummary(ptick),
                onTab = { tabState = it },
                onRefresh = { refresh() },
                onDownload = { startBuildDownload(it) },
                onCopy = { copyBuild(it) },
                onOpen = { openUrl(it.runUrl) },
                onLimit = { showBuildLimitDialog() },
                onProxy = { showProxyDialog() },
                onMonitor = { showMonitorDialog() },
                onToken = { showTokenChoiceDialog() },
                onDownloadSettings = { showDownloadSettingsDialog() },
                onCheckUpdate = { doCheckUpdate(manual = true) },
                onNotifyPermission = { requestNotifyPermission() },
                onBackgroundPermission = { requestBatteryExemption() },
                onAutoStart = { showAutoStartDialog(onboarding = false) },
                onRootKeepAlive = { showRootKeepAliveDialog() },
                onLockGuide = { showLockGuideDialog() },
                onIslandTip = { showIslandTipDialog() }
            )
        }

        startOnboarding()
        if (prefs.isMonitorEnabled()) MonitorService.start(this)
        AstraIslandReporter.prepare(this)
        CheckWorker.schedule(this)

        render(repo.loadCached())
        refresh()
        doCheckUpdate(manual = false)
    }

    /** tick 用于设置保存后让 Compose 重新读取偏好。 */
    private fun settingsSummary(tick: Int): SettingsSummary {
        if (tick < 0) Unit
        return SettingsSummary(
            version = currentVersionName(),
            limit = "首页最多显示 ${prefs.getBuildLimit()} 条",
            proxy = if (prefs.getUseProxy()) "已开启 · ${DownloadProxy.BASE}" else "未开启（直连 GitHub）",
            monitor = if (prefs.isMonitorEnabled()) {
                "常驻监控 · 每 ${prefs.getMonitorInterval()} 分钟"
            } else {
                "关闭（仅系统调度）"
            },
            token = repo.tokenStateLabel(),
            download = "Download/${prefs.getDownloadSubdir()} · 安装后删除：${
                if (prefs.getDeleteAfterInstall()) "开" else "关"
            }",
            update = "当前版本 v${currentVersionName()}",
            about = "KSUBetaWatcher v${currentVersionName()} · 监控 tiann/KernelSU CI 构建"
        )
    }

    private fun refresh(silent: Boolean = false) {
        if (refreshing) return
        refreshing = true
        Thread {
            val result = repo.refresh()
            runOnUiThread {
                refreshing = false
                when (result) {
                    is BuildRepository.Result.Success -> {
                        render(result.builds)
                        if (!silent) Toast.makeText(this, "已更新", Toast.LENGTH_SHORT).show()
                    }
                    is BuildRepository.Result.Error -> {
                        if (!silent) Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun render(list: List<Build>) {
        val inst = InstalledKsu.read(this)
        val shown = list.take(prefs.getBuildLimit())
        buildsState = shown
        installedSha = inst.sha
        latestRunId = shown.maxOfOrNull { it.runId } ?: 0L
        val installedStr = if (inst.installed) "已装 ${inst.label}" else "未检测到 KernelSU"
        val latest = shown.maxByOrNull { it.runId }
        val latestStr = latest?.let { "最新 ${it.versionLabel}" } ?: "最新 -"
        val updateHint = if (inst.installed && latest != null &&
            !InstalledKsu.matches(latest.sha, inst.sha)
        ) "  ·  ⬆ 有更新" else ""
        infoState = "$installedStr  ·  $latestStr$updateHint  ·  ${repo.tokenStateLabel()}"
    }

    private fun copyBuild(b: Build) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("KSU ${b.versionLabel}", buildCopyText(b)))
        Toast.makeText(this, "已复制 ${b.versionLabel} 中文更新日志", Toast.LENGTH_SHORT).show()
    }

    private fun buildCopyText(b: Build): String {
        val sb = StringBuilder()
        sb.append("管理器\n")
        sb.append("分支：main\n")
        sb.append(b.versionLabel)
        if (b.changelog.isNotEmpty()) {
            sb.append("\n")
            sb.append(b.changelog.joinToString("\n") { it.zhLine })
        }
        return sb.toString()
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
                    is UpdateChecker.Result.Forced -> {
                        android.util.Log.i("KSUBeta", "forced update required: ${result.info.latestVersion}")
                        if (!forcedDialogShowing) {
                            forcedDialogShowing = true
                            showUpdateDialog(result.info, forced = true)
                        }
                    }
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

    private var forcedDialogShowing = false

    private fun showUpdateDialog(info: UpdateChecker.Info, forced: Boolean = false) {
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
        if (forced) {
            sb.insert(0, "当前版本已停止使用，必须更新到 v${info.latestVersion} 后才能继续。\n\n")
            tv.text = sb.toString()
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (forced) "必须更新 v${info.latestVersion}" else "发现新版本 v${info.latestVersion}")
            .setView(scroll)
            .setPositiveButton(if (forced) "立即更新" else "下载", null)
            .setNegativeButton(if (forced) "退出应用" else "以后再说") { _, _ ->
                if (forced) finishAffinity()
            }
            .setCancelable(!forced)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                startSelfUpdate(info, dialog)
            }
        }
        dialog.setOnDismissListener {
            if (forced) forcedDialogShowing = false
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
                    if (!ok) {
                        Toast.makeText(this, msg ?: "下载失败", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "下载完成，请点击通知安装", Toast.LENGTH_LONG).show()
                    }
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
        settingsTick++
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
                settingsTick++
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
                settingsTick++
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
                        settingsTick++
                        dlg.dismiss()
                        Toast.makeText(this, "已保存：$n 条", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                }
            }
        }
        dlg.show()
    }

    /** 下载代理开关：开启后内测包与自身更新走 cfgh.ikgy.top。 */
    /** 后台刷新：常驻前台服务 + 自定义间隔。 */
    private fun showMonitorDialog() {
        val p = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val cb = CheckBox(this).apply {
            text = "启用常驻后台监控（显示常驻通知）"
            isChecked = p.isMonitorEnabled()
        }
        val input = EditText(this).apply {
            setText(p.getMonitorInterval().toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1-60"
            setSelectAllOnFocus(true)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(cb)
            addView(TextView(this@MainActivity).apply {
                text = "检查间隔（分钟，1~60；越短越耗电）"
                textSize = 13f
                setPadding(0, pad / 2, 0, 0)
            })
            addView(input)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("后台刷新")
            .setView(wrap)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim()
                val n = raw.toIntOrNull()
                if (n == null || n < 1 || n > 60) {
                    input.error = "请输入 1~60 的整数"
                    return@setOnClickListener
                }
                p.setMonitorInterval(n)
                p.setMonitorEnabled(cb.isChecked)
                if (cb.isChecked) {
                    MonitorService.start(this)
                    AlarmScheduler.schedule(this, n)
                } else {
                    MonitorService.stop(this)
                    AlarmScheduler.cancel(this)
                }
                settingsTick++
                dlg.dismiss()
                Toast.makeText(this, if (cb.isChecked) "已开启后台监控" else "已关闭后台监控", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.show()
    }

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
                settingsTick++
                Toast.makeText(
                    this,
                    if (cb.isChecked) "已开启代理下载" else "已关闭代理下载",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 权限引导 / 权限管理 ----------

    private fun startOnboarding() {
        if (prefs.isOnboardingDone()) {
            requestNotifyPermissionIfNeeded()
            return
        }
        requestNotifyPermission(onResult = { showBatteryDialog() })
    }

    private fun requestNotifyPermission(onResult: (() -> Unit)? = null) {
        if (AndroidBuild.VERSION.SDK_INT >= AndroidBuild.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotifyResult = onResult
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
            )
        } else {
            onResult?.invoke()
        }
    }

    private var pendingNotifyResult: (() -> Unit)? = null

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) {
            permTick++
            val next = pendingNotifyResult
            pendingNotifyResult = null
            next?.invoke()
        }
    }

    private fun notifyGranted(): Boolean =
        AndroidBuild.VERSION.SDK_INT < AndroidBuild.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun batteryIgnored(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun permissionSummary(tick: Int): PermissionSummary {
        if (tick < 0) Unit
        return PermissionSummary(
            notification = if (notifyGranted()) "已允许" else "未允许，点击申请",
            background = if (batteryIgnored()) "不受电池优化限制" else "受电池优化限制，点击设置",
            autostart = "按机型手动允许，点击前往设置",
            root = if (prefs.isRootKeepAlive()) "已优化（Root）" else "未开启，可一键优化",
            lock = "按机型手动锁定，点击查看方法",
            island = "展开后自动收回由星流设置控制，点击查看"
        )
    }

    private fun requestBatteryExemption() {
        if (batteryIgnored()) {
            toast("后台运行已不受限制")
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                toast("无法打开电池优化设置")
            }
        }
    }

    private fun showBatteryDialog() {
        AlertDialog.Builder(this)
            .setTitle("允许后台运行")
            .setMessage("为了让应用定时检查内测版更新并发送通知，需要把电池优化设为「不限制」。")
            .setPositiveButton("去设置") { _, _ ->
                requestBatteryExemption()
                showAutoStartDialog(onboarding = true)
            }
            .setNegativeButton("稍后") { _, _ -> showAutoStartDialog(onboarding = true) }
            .setCancelable(false)
            .show()
    }

    private fun showAutoStartDialog(onboarding: Boolean) {
        AlertDialog.Builder(this)
            .setTitle("允许自启动")
            .setMessage(
                "请在系统的「自启动 / 后台启动管理」里允许本应用，否则重启后可能无法自动检查内测更新。\n\n" +
                    "不同机型入口不同，点「去设置」会尽量直接打开对应页面。"
            )
            .setPositiveButton("去设置") { _, _ ->
                if (!AutoStartHelper.open(this)) {
                    toast("未找到自启动设置页，请在系统设置中手动允许")
                }
                if (onboarding) showLockGuideDialog()
            }
            .setNegativeButton("稍后") { _, _ ->
                if (onboarding) showLockGuideDialog()
            }
            .setCancelable(!onboarding)
            .show()
    }

    private fun showRootKeepAliveDialog() {
        if (!RootKeepAlive.isRootAvailable()) {
            AlertDialog.Builder(this)
                .setTitle("Root 保活")
                .setMessage("未检测到可用的 Root（su）。请先在 KernelSU/Magisk 中授予本应用 Root 权限。")
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        val cb = CheckBox(this).apply {
            text = "写入开机脚本（/data/adb/service.d，重启后仍生效）"
            isChecked = prefs.isRootKeepAlive()
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(this@MainActivity).apply {
                text = "将执行：Doze 白名单、允许后台运行/后台启动、退出待机分桶、补通知权限。"
                textSize = 13f
            })
            addView(cb)
        }
        AlertDialog.Builder(this)
            .setTitle("Root 保活")
            .setView(wrap)
            .setPositiveButton("一键优化") { _, _ ->
                Thread {
                    val err = RootKeepAlive.apply(cb.isChecked)
                    prefs.setRootKeepAlive(err == null)
                    runOnUiThread {
                        permTick++
                        Toast.makeText(
                            this,
                            if (err == null) "已应用 Root 保活优化" else "部分命令失败：$err",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.start()
            }
            .setNeutralButton("撤销") { _, _ ->
                Thread {
                    val err = RootKeepAlive.revert()
                    prefs.setRootKeepAlive(false)
                    runOnUiThread {
                        permTick++
                        Toast.makeText(
                            this,
                            if (err == null) "已撤销 Root 保活优化" else "撤销时出错：$err",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.start()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showLockGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle("锁定后台")
            .setMessage("在最近任务（多任务）界面，把本应用的卡片下拉或长按选择「锁定」，可防止被系统清理。\n\nColorOS / HyperOS 等系统还可在「应用管理 → 耗电管理」中允许后台活动。")
            .setPositiveButton("去应用设置") { _, _ ->
                openAppSettings()
                prefs.setOnboardingDone()
                permTick++
            }
            .setNegativeButton("知道了") { _, _ ->
                prefs.setOnboardingDone()
                permTick++
            }
            .setCancelable(false)
            .show()
    }

    private fun showIslandTipDialog() {
        AlertDialog.Builder(this)
            .setTitle("星河岛展开与收起")
            .setMessage(
                "星河岛在卡片展开后自动收回，是由星流·星河岛自己的设置控制的：" +
                    "请在星流里关闭「停留后收起」和「长时间未操作时收起」。\n\n" +
                    "系统流体云的展开/收起由系统控制，第三方应用无法修改。"
            )
            .setPositiveButton("打开星流") { _, _ ->
                val intent = packageManager.getLaunchIntentForPackage("com.astraflow.tool")
                if (intent != null) {
                    try {
                        startActivity(intent)
                    } catch (e: Exception) {
                        toast("无法打开星流")
                    }
                } else {
                    toast("未安装星流")
                }
            }
            .setNegativeButton("知道了", null)
            .show()
    }

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            toast("无法打开应用设置")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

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
