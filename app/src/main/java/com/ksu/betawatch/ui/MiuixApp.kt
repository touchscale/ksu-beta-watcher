package com.ksu.betawatch.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ksu.betawatch.R
import com.ksu.betawatch.model.Build
import com.ksu.betawatch.util.InstalledKsu
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PermissionSummary(
    val notification: String,
    val background: String,
    val autostart: String,
    val root: String,
    val lock: String,
    val island: String
)

data class SettingsSummary(
    val version: String,
    val limit: String,
    val monitor: String,
    val proxy: String,
    val token: String,
    val download: String,
    val update: String,
    val about: String
)

@Composable
fun KsuApp(
    builds: List<Build>,
    info: String,
    tab: Int,
    version: String,
    refreshing: Boolean,
    installedSha: String?,
    latestRunId: Long,
    settings: SettingsSummary,
    permissions: PermissionSummary,
    onTab: (Int) -> Unit,
    onRefresh: () -> Unit,
    onDownload: (Build) -> Unit,
    onCopy: (Build) -> Unit,
    onOpen: (Build) -> Unit,
    onLimit: () -> Unit,
    onProxy: () -> Unit,
    onMonitor: () -> Unit,
    onToken: () -> Unit,
    onDownloadSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    onNotifyPermission: () -> Unit,
    onBackgroundPermission: () -> Unit,
    onAutoStart: () -> Unit,
    onRootKeepAlive: () -> Unit,
    onLockGuide: () -> Unit,
    onIslandTip: () -> Unit
) {
    MiuixTheme(
        controller = remember { ThemeController(colorSchemeMode = ColorSchemeMode.System) },
        content = {
            var showAbout by remember { androidx.compose.runtime.mutableStateOf(false) }
            if (showAbout) {
                AboutScreen(version = version, onBack = { showAbout = false })
            } else {
            val backdrop = rememberLayerBackdrop()
            val scrollBehavior = MiuixScrollBehavior()
            val glass = isRuntimeShaderSupported()
            Scaffold(
                topBar = {
                    if (glass) {
                        GlassTopAppBar(
                            title = "KSU 内测版监控",
                            expandable = true,
                            backdrop = backdrop,
                            scrollBehavior = scrollBehavior
                        )
                    } else {
                        TopAppBar(title = "KSU 内测版监控")
                    }
                },
                bottomBar = {
                    if (glass) {
                        GlassNavigationBar(
                            items = listOf(
                                GlassNavigationItem(
                                    icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                                    label = "主页"
                                ),
                                GlassNavigationItem(
                                    icon = MiuixIcons.Symbol.AppSettings.toImageVector(),
                                    label = "设置"
                                )
                            ),
                            selectedIndex = tab,
                            onSelect = { onTab(it) },
                            backdrop = backdrop,
                            modifier = Modifier
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 8.dp)
                                .widthIn(max = 400.dp)
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 8.dp)
                        ) {
                            NavigationBar(modifier = Modifier.fillMaxWidth()) {
                                NavigationBarItem(
                                    selected = tab == 0,
                                    onClick = { onTab(0) },
                                    icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                                    label = "主页"
                                )
                                NavigationBarItem(
                                    selected = tab == 1,
                                    onClick = { onTab(1) },
                                    icon = MiuixIcons.Symbol.AppSettings.toImageVector(),
                                    label = "设置"
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop).padding(padding)) {
                    if (tab == 0) {
                        PullToRefresh(
                            isRefreshing = refreshing,
                            onRefresh = onRefresh,
                            refreshTexts = listOf("下拉刷新", "释放刷新", "正在刷新…"),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            HomeScreen(
                                builds, info, installedSha, latestRunId,
                                onDownload, onCopy, onOpen
                            )
                        }
                    } else {
                        SettingsScreen(
                            settings, permissions,
                            onLimit, onProxy, onMonitor, { showAbout = true }, onToken, onDownloadSettings, onCheckUpdate,
                            onNotifyPermission, onBackgroundPermission, onAutoStart,
                            onRootKeepAlive, onLockGuide, onIslandTip
                        )
                    }
                }
            }
            }
        }
    )
}

@Composable
private fun HomeScreen(
    builds: List<Build>,
    info: String,
    installedSha: String?,
    latestRunId: Long,
    onDownload: (Build) -> Unit,
    onCopy: (Build) -> Unit,
    onOpen: (Build) -> Unit
) {
    val compact = LocalConfiguration.current.screenWidthDp < 400
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = Color(0xFFDFFAE4))
            ) {
                Text(
                    text = info,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = Color(0xFF1F5C33),
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    maxLines = 2
                )
            }
        }
        if (installedSha == null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "未检测到 KernelSU：仍可下载内测包安装；安装后本页会自动显示已装版本与「当前」标记。",
                        modifier = Modifier.padding(16.dp),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary
                    )
                }
            }
        }
        items(builds) { b ->
            BuildCard(b, installedSha, latestRunId, onDownload, onCopy, onOpen)
        }
        item { Spacer(Modifier.height(96.dp)) }
    }
}

@Composable
private fun BuildCard(
    b: Build,
    installedSha: String?,
    latestRunId: Long,
    onDownload: (Build) -> Unit,
    onCopy: (Build) -> Unit,
    onOpen: (Build) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Manager", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Text(b.versionTag ?: "", fontSize = 14.sp, color = MiuixTheme.colorScheme.primary)
            }
            Text("Branch: main", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceSecondary)
            val isCurrent = InstalledKsu.matches(b.sha, installedSha)
            val isLatest = b.runId == latestRunId
            val tag = when {
                isCurrent && isLatest -> "   ✓ 当前·最新"
                isCurrent -> "   ✓ 当前"
                isLatest -> "   ⬆ 最新"
                else -> ""
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = b.versionLabel + tag,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                Text(formatDate(b.createdAt), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceSecondary)
            }
            Text(
                text = changelogText(b),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurface
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    text = if (isCurrent) "重装" else "下载",
                    onClick = { onDownload(b) },
                    modifier = Modifier.weight(1f),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    insideMargin = PaddingValues(horizontal = 4.dp)
                )
                TextButton(
                    text = "复制",
                    onClick = { onCopy(b) },
                    modifier = Modifier.weight(1f),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    insideMargin = PaddingValues(horizontal = 4.dp)
                )
                TextButton(
                    text = "原文",
                    onClick = { onOpen(b) },
                    modifier = Modifier.weight(1f),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    insideMargin = PaddingValues(horizontal = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    s: SettingsSummary,
    perms: PermissionSummary,
    onLimit: () -> Unit,
    onProxy: () -> Unit,
    onMonitor: () -> Unit,
    onAbout: () -> Unit,
    onToken: () -> Unit,
    onDownloadSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    onNotifyPermission: () -> Unit,
    onBackgroundPermission: () -> Unit,
    onAutoStart: () -> Unit,
    onRootKeepAlive: () -> Unit,
    onLockGuide: () -> Unit,
    onIslandTip: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp)
    ) {
        SectionCard("通用") {
            SettingRow("拉取条数", s.limit, onLimit)
            HorizontalDivider()
            SettingRow("下载代理", s.proxy, onProxy)
            HorizontalDivider()
            SettingRow("后台刷新", s.monitor, onMonitor)
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("下载") {
            SettingRow("GitHub Token", s.token, onToken)
            HorizontalDivider()
            SettingRow("下载设置", s.download, onDownloadSettings)
            HorizontalDivider()
            SettingRow("检查更新", s.update, onCheckUpdate)
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("权限") {
            SettingRow("通知权限", perms.notification, onNotifyPermission)
            HorizontalDivider()
            SettingRow("后台运行", perms.background, onBackgroundPermission)
            HorizontalDivider()
            SettingRow("自启动", perms.autostart, onAutoStart)
            HorizontalDivider()
            SettingRow("Root 保活", perms.root, onRootKeepAlive)
            HorizontalDivider()
            SettingRow("锁定后台", perms.lock, onLockGuide)
            HorizontalDivider()
            SettingRow("星河岛展开", perms.island, onIslandTip)
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("关于") {
            SettingRow("关于", "版本 v${s.version}", onAbout)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = s.about,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary
        )
        Card(modifier = Modifier.fillMaxWidth()) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingRow(title: String, summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (summary.isNotBlank()) {
                Text(summary, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceSecondary)
            }
        }
        Icon(
            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
            contentDescription = null,
            modifier = Modifier.width(20.dp),
            tint = MiuixTheme.colorScheme.onSurfaceSecondary
        )
    }
}

private fun changelogText(b: Build): String {
    if (b.changelog.isEmpty()) return "（无更新日志）"
    val en = b.changelog.joinToString("\n") { it.enLine }
    val zh = b.changelog.joinToString("\n") { it.zhLine }
    return "$en\n\n$zh"
}

private fun formatDate(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
}

@Composable
private fun AboutScreen(version: String, onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFDE7F4), Color(0xFFE9E4FF), Color(0xFFD8D4FF))
                )
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                contentDescription = "返回",
                modifier = Modifier
                    .size(40.dp)
                    .clickable(onClick = onBack)
                    .padding(8.dp),
                tint = Color(0xFF1B1B1B)
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher),
                contentDescription = "应用图标",
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp))
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = "KSU 内测版监控",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF6A1B9A)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "v$version",
                fontSize = 15.sp,
                color = Color(0xFF6B6B6B)
            )
        }
        Spacer(Modifier.height(96.dp))
        Card(modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
            SettingRow("在 GitHub 查看源码", "touchscale/ksu-beta-watcher") {
                uri.openUri("https://github.com/touchscale/ksu-beta-watcher")
            }
        }
    }
}
