package com.m3.installer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.IncomingBus
import com.m3.installer.installer.InstallController
import com.m3.installer.installer.InstallMethod
import com.m3.installer.installer.InstallResultReceiver
import com.m3.installer.installer.PermissionEvents
import com.m3.installer.installer.Prereq
import com.m3.installer.installer.PrereqAction
import com.m3.installer.installer.PrerequisiteChecker
import com.m3.installer.installer.ShizukuManager
import com.m3.installer.model.ArchiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstallerScreen() {
    var tab by remember { mutableStateOf(0) }
    var showDownloadSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("M3 Installer") },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(),
                actions = {
                    if (tab == 2) {
                        IconButton(onClick = { showDownloadSettings = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "下载设置")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    label = { Text("常规安装") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    label = { Text("降级安装") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                    label = { Text("Pixel 套件") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Filled.Transform, contentDescription = null) },
                    label = { Text("格式转换") }
                )
            }
        }
    ) { inner ->
        when (tab) {
            0 -> RegularInstallPane(Modifier.padding(inner))
            1 -> DowngradeScreen(Modifier.padding(inner))
            2 -> PixelSuiteScreen(Modifier.padding(inner))
            else -> ConvertScreen(Modifier.padding(inner))
        }
    }

    if (showDownloadSettings) {
        DownloadSettingsDialog(onDismiss = { showDownloadSettings = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegularInstallPane(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var method by remember { mutableStateOf(InstallMethod.System) }
    var archive by remember { mutableStateOf<ArchiveInfo?>(null) }
    var log by remember { mutableStateOf("支持 APK / XAPK / APKS / APKM / ZIP，选择文件开始。") }
    var working by remember { mutableStateOf(false) }

    var prereq by remember { mutableStateOf<Prereq>(Prereq.Ok) }
    var prereqChecking by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }
    var detectMsg by remember { mutableStateOf("") }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
    }

    suspend fun evaluatePrereq() {
        prereqChecking = true
        prereq = when (method) {
            InstallMethod.System -> {
                if (PrerequisiteChecker.systemOk(context)) {
                    Prereq.Ok
                } else {
                    Prereq.Missing(
                        "未开启「允许安装未知应用」，系统安装方式不可用。",
                        PrereqAction.UnknownSources
                    )
                }
            }

            InstallMethod.Root -> {
                if (PrerequisiteChecker.rootOk()) {
                    Prereq.Ok
                } else {
                    Prereq.Missing(
                        "未获取到 Root 权限，Root 安装方式不可用。",
                        PrereqAction.RootProbe
                    )
                }
            }

            InstallMethod.Shizuku -> PrerequisiteChecker.shizuku()
        }
        detectMsg = when (method) {
            InstallMethod.System -> if (prereq is Prereq.Ok) "已允许安装未知应用" else "未允许安装未知应用"
            InstallMethod.Root -> if (prereq is Prereq.Ok) "Root 已授权" else "Root 不可用"
            else -> ShizukuManager.probe().message
        }
        prereqChecking = false
    }

    fun runAction(action: PrereqAction) {
        when (action) {
            PrereqAction.UnknownSources -> {
                settingsLauncher.launch(PrerequisiteChecker.unknownSourcesIntent(context))
            }

            PrereqAction.RootProbe -> {
                scope.launch { evaluatePrereq() }
            }

            PrereqAction.OpenShizukuManager -> {
                val intent = PrerequisiteChecker.shizukuManagerLauncher(context)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    settingsLauncher.launch(intent)
                } else {
                    log = "未安装 Shizuku 管理器，请先安装并启动服务。"
                }
            }

            PrereqAction.RequestShizukuPermission -> {
                detectMsg = "正在请求 Shizuku 授权…"
                ShizukuManager.requestPermission()
                // 授权结果由 PermissionEvents / ON_RESUME 自动刷新，不立即用旧状态覆盖提示
            }
        }
    }

    LaunchedEffect(method, refreshTick) {
        evaluatePrereq()
    }

    // 从 Shizuku 授权页 / 系统设置返回时自动重检
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Shizuku 授权回调 / 轮询发现已授权后自动重检
    DisposableEffect(Unit) {
        val unsubscribe = PermissionEvents.subscribe {
            scope.launch {
                delay(200)
                refreshTick++
            }
        }
        onDispose { unsubscribe() }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = queryDisplayName(context, uri) ?: "package"
        working = true
        log = "正在解析 $name ..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ArchiveParser.prepareFromUri(context, uri, name)
            }
            working = false
            applyResult(result, onInfo = { archive = it }, onLog = { log = it })
        }
    }

    // 在系统文件管理器里「用其他应用打开」/ 分享进来的文件
    LaunchedEffect(Unit) {
        IncomingBus.flow.collectLatest { batch ->
            val files = batch?.files ?: return@collectLatest
            val first = files.firstOrNull() ?: return@collectLatest
            val uri = first.uri ?: return@collectLatest
            working = true
            log = "收到系统打开方式传入：${first.displayName}\n正在解析 ..."
            val result = withContext(Dispatchers.IO) {
                ArchiveParser.prepareFromUri(context, uri, first.displayName)
            }
            working = false
            applyResult(
                result,
                onInfo = { archive = it },
                onLog = { archive = null; log = it },
                prefix = "来源：系统打开方式 / 分享"
            )
            if (files.size > 1) {
                log += "\n另有 ${files.size - 1} 个文件未处理（单次安装一个包）"
            }
        }
    }

    LaunchedEffect(Unit) {
        InstallResultReceiver.lastResult.collectLatest { result ->
            if (!result.isNullOrBlank()) log = result
        }
    }

    val ready = prereq is Prereq.Ok

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("安装方式", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InstallMethod.entries.forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(m.label) }
                        )
                    }
                }
                Text(
                    text = methodHint(method),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!ready) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("权限未就绪", style = MaterialTheme.typography.titleMedium)
                    val missing = prereq as? Prereq.Missing
                    Text(
                        text = missing?.reason ?: "当前安装方式缺少必要权限。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detectMsg.isNotBlank()) {
                        Text(
                            "检测结果：$detectMsg",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Button(
                        onClick = { missing?.let { runAction(it.action) } },
                        enabled = !prereqChecking,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when (missing?.action) {
                                PrereqAction.UnknownSources -> "去开启"
                                PrereqAction.RootProbe -> "获取 Root 权限"
                                PrereqAction.OpenShizukuManager -> "打开 Shizuku"
                                PrereqAction.RequestShizukuPermission -> "请求授权"
                                null -> "开启"
                            }
                        )
                    }
                    TextButton(
                        onClick = { scope.launch { evaluatePrereq() } },
                        enabled = !prereqChecking
                    ) {
                        Text(if (prereqChecking) "检测中…" else "重新检测")
                    }
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("安装包", style = MaterialTheme.typography.titleMedium)
                    val info = archive
                    if (info == null) {
                        Text(
                            "未选择文件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FileSummary(info)
                    }

                    OutlinedButton(
                        onClick = {
                            picker.launch(
                                arrayOf(
                                    "application/vnd.android.package-archive",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (working) "解析中…" else "选择文件")
                    }

                    Text(
                        text = "也可以在系统文件管理器中点击 APK / XAPK / APKS / APKM / ZIP，选择「用其他应用打开」→ M3 Installer，文件会自动带回本页解析。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    val current = archive ?: run {
                        log = "请先选择安装包"
                        return@Button
                    }
                    working = true
                    log = "正在通过 ${method.label} 安装…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            InstallController.install(context, method, current)
                        }
                        working = false
                        result.onSuccess { log = it }
                            .onFailure { log = "安装失败：${it.message ?: "未知错误"}" }
                    }
                },
                enabled = !working && archive != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (working) "处理中…" else "开始安装")
            }

            LogCard(log = log)
        }
    }
}

private fun applyResult(
    result: Result<ArchiveInfo>,
    onInfo: (ArchiveInfo) -> Unit,
    onLog: (String) -> Unit,
    prefix: String? = null
) {
    result.onSuccess { info ->
        onInfo(info)
        val text = buildString {
            if (prefix != null) {
                append(prefix).appendLine()
            }
            append("已解析：").append(info.format.label)
            appendLine()
            append("包含 ").append(info.apks.size).append(" 个 APK")
            append("（").append(formatSize(info.totalSize)).append("）")
            info.packageName?.let { p -> appendLine().append("包名：").append(p) }
            info.versionName?.let { v -> append("    版本：").append(v) }
        }
        onLog(text)
    }.onFailure {
        onLog("解析失败：${it.message ?: "未知错误"}")
    }
}

@Composable
private fun FileSummary(info: ArchiveInfo) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(info.displayName, style = MaterialTheme.typography.bodyMedium)
        Text(
            "${info.format.label} · ${info.apks.size} 个包 · ${formatSize(info.totalSize)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        info.packageName?.let {
            Text("包名：$it", style = MaterialTheme.typography.bodySmall)
        }
        info.versionName?.let {
            Text("版本：$it", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun methodHint(method: InstallMethod): String = when (method) {
    InstallMethod.System -> "使用系统包安装器，会弹出系统安装确认页，无需特殊权限。"
    InstallMethod.Shizuku -> "通过 Shizuku 授权安装，需 Shizuku 服务已激活并允许本应用。"
    InstallMethod.Root -> "通过 Root 执行 pm install-multiple，支持多分包静默安装。"
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx) else null
        } else null
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1 -> String.format("%.1f MB", mb)
        kb >= 1 -> String.format("%.1f KB", kb)
        else -> "$bytes B"
    }
}
