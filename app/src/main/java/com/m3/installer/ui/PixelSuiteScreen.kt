package com.m3.installer.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.InstallController
import com.m3.installer.installer.InstallMethod
import com.m3.installer.installer.PixelDownloader
import com.m3.installer.installer.Prereq
import com.m3.installer.installer.PrereqAction
import com.m3.installer.installer.PrerequisiteChecker
import com.m3.installer.installer.ShizukuManager
import com.m3.installer.model.AndroidVersion
import com.m3.installer.model.ArchiveInfo
import com.m3.installer.model.PixelApp
import com.m3.installer.model.PixelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppStatus { Idle, Downloading, Downloaded, Installed, Failed }

private class AppState(
    var status: AppStatus = AppStatus.Idle,
    var archive: ArchiveInfo? = null,
    var url: String = ""
)

@Composable
fun PixelSuiteScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var method by remember { mutableStateOf(InstallMethod.System) }
    var selectedApi by remember { mutableStateOf<Int?>(null) }
    var log by remember {
        mutableStateOf("Pixel 套件：列出 Android 10~18 机型自带应用。固件核心应用不可独立下载；可分发项填入直链后下载安装。")
    }
    var working by remember { mutableStateOf(false) }

    var prereq by remember { mutableStateOf<Prereq>(Prereq.Ok) }
    var prereqChecking by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }

    val states = remember { mutableStateMapOf<String, AppState>() }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { refreshTick++ }

    suspend fun evaluatePrereq() {
        prereqChecking = true
        prereq = when (method) {
            InstallMethod.System -> {
                if (PrerequisiteChecker.systemOk(context)) Prereq.Ok
                else Prereq.Missing(
                    "未开启「允许安装未知应用」，系统安装方式不可用。",
                    PrereqAction.UnknownSources
                )
            }

            InstallMethod.Root -> {
                if (PrerequisiteChecker.rootOk()) Prereq.Ok
                else Prereq.Missing(
                    "未获取到 Root 权限，Root 安装方式不可用。",
                    PrereqAction.RootProbe
                )
            }

            InstallMethod.Shizuku -> PrerequisiteChecker.shizuku()
        }
        prereqChecking = false
    }

    fun runAction(action: PrereqAction) {
        when (action) {
            PrereqAction.UnknownSources ->
                settingsLauncher.launch(PrerequisiteChecker.unknownSourcesIntent(context))

            PrereqAction.RootProbe -> scope.launch { evaluatePrereq() }

            PrereqAction.OpenShizukuManager -> {
                val intent = PrerequisiteChecker.shizukuManagerLauncher(context)
                if (intent != null) {
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    settingsLauncher.launch(intent)
                } else {
                    log = "未安装 Shizuku 管理器，请先安装并启动服务。"
                }
            }

            PrereqAction.RequestShizukuPermission -> {
                ShizukuManager.requestPermission()
                refreshTick++
            }
        }
    }

    LaunchedEffect(method, refreshTick) { evaluatePrereq() }

    fun stateOf(app: PixelApp): AppState =
        states.getOrPut(app.packageName) { AppState(url = app.sourceUrl ?: "") }

    fun startDownload(app: PixelApp, state: AppState) {
        working = true
        state.status = AppStatus.Downloading
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = PixelDownloader.download(
                        context, state.url, downloadFileName(app, state.url)
                    )
                    ArchiveParser.prepareFromFile(context, file).getOrThrow()
                }
            }
            working = false
            result.onSuccess {
                state.archive = it
                state.status = AppStatus.Downloaded
                log = "已下载：${app.name}（${it.format.label}，${it.apks.size} 个包）"
            }.onFailure {
                state.status = AppStatus.Failed
                log = "下载失败：${it.message ?: "未知错误"}"
            }
        }
    }

    fun startInstall(app: PixelApp, state: AppState) {
        val archive = state.archive ?: return
        working = true
        log = "正在通过 ${method.label} 安装 ${app.name} …"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                InstallController.install(context, method, archive)
            }
            working = false
            result.onSuccess {
                state.status = AppStatus.Installed
                log = it
            }.onFailure {
                state.status = AppStatus.Failed
                log = "安装失败：${it.message ?: "未知错误"}"
            }
        }
    }

    val ready = prereq is Prereq.Ok
    val filtered = PixelCatalog.apps.filter { app ->
        selectedApi == null || (app.minApi <= selectedApi!! && selectedApi!! <= app.maxApi)
    }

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
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("关于 Pixel 套件", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "清单覆盖 Android 10~18 机型预装应用。设置、相机等固件核心应用使用平台签名，"
                        + "无法作为独立安装包下载或替换；非 Pixel 设备上多数 Google 应用可能因框架或签名限制无法运行。"
                        + "可分发项填入直链后即可下载安装。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedApi == null,
                        onClick = { selectedApi = null },
                        label = { Text("全部版本") }
                    )
                    AndroidVersion.apiLabels().forEach { (api, label) ->
                        FilterChip(
                            selected = selectedApi == api,
                            onClick = { selectedApi = api },
                            label = { Text("Android $label") }
                        )
                    }
                }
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
        }

        filtered.forEach { app ->
            val state = stateOf(app)
            AppRow(
                app = app,
                state = state,
                ready = ready,
                working = working,
                onDownload = { startDownload(app, state) },
                onInstall = { startInstall(app, state) }
            )
        }

        LogCard(log = log)
    }
}

@Composable
private fun AppRow(
    app: PixelApp,
    state: AppState,
    ready: Boolean,
    working: Boolean,
    onDownload: () -> Unit,
    onInstall: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${app.category} · Android ${AndroidVersion.label(app.minApi)}~${AndroidVersion.label(app.maxApi)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (app.note.isNotBlank()) {
                Text(
                    app.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (app.systemApp) {
                Text(
                    "固件内置 · 平台签名，不可独立下载或替换",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                OutlinedTextField(
                    value = state.url,
                    onValueChange = { state.url = it },
                    label = { Text("下载直链（APK / XAPK / APKS / APKM）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (state.status) {
                        AppStatus.Downloading -> Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("下载中…") }

                        AppStatus.Downloaded, AppStatus.Installed -> {
                            OutlinedButton(onClick = onDownload, enabled = !working) {
                                Text("重新下载")
                            }
                            Button(
                                onClick = onInstall,
                                enabled = ready && !working && state.status != AppStatus.Installed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (state.status == AppStatus.Installed) "已安装" else "安装")
                            }
                        }

                        else -> Button(
                            onClick = onDownload,
                            enabled = ready && !working && state.url.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (state.status == AppStatus.Failed) "重试下载" else "下载")
                        }
                    }
                }
            }

            if (state.status != AppStatus.Idle) {
                Text(
                    "状态：${statusLabel(state.status)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun statusLabel(status: AppStatus): String = when (status) {
    AppStatus.Idle -> "待下载"
    AppStatus.Downloading -> "下载中"
    AppStatus.Downloaded -> "已下载"
    AppStatus.Installed -> "已安装"
    AppStatus.Failed -> "失败"
}

private fun downloadFileName(app: PixelApp, url: String): String {
    val ext = when {
        url.contains(".xapk", true) -> ".xapk"
        url.contains(".apks", true) -> ".apks"
        url.contains(".apkm", true) -> ".apkm"
        url.contains(".zip", true) -> ".zip"
        else -> ".apk"
    }
    return app.packageName + ext
}
