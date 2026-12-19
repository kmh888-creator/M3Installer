package com.m3.installer.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.m3.installer.download.DownloadPathStore
import com.m3.installer.download.DownloadSettings
import com.m3.installer.download.DownloadPrefs
import com.m3.installer.download.MirrorResolver
import com.m3.installer.download.MultiThreadDownloader
import com.m3.installer.download.SavedFile
import com.m3.installer.download.SearchEngines
import com.m3.installer.download.SourceMode
import com.m3.installer.download.StoreLinks
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.InstallController
import com.m3.installer.installer.InstallMethod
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
import java.io.File

private enum class AppStatus { Idle, Resolving, Downloading, Downloaded, Installed, Failed }

private class DownloadOutcome(
    val archive: ArchiveInfo,
    val saved: SavedFile?,
    val note: String
)

private class AppState(
    var status: AppStatus = AppStatus.Idle,
    var archive: ArchiveInfo? = null,
    var url: String = "",
    var saved: SavedFile? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PixelSuiteScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs by DownloadSettings.state.collectAsState()

    var method by remember { mutableStateOf(InstallMethod.System) }
    var selectedApi by remember { mutableStateOf<Int?>(null) }
    var linkTarget by remember { mutableStateOf<PixelApp?>(null) }
    var searchTarget by remember { mutableStateOf<PixelApp?>(null) }
    var copiedHint by remember { mutableStateOf("") }
    var log by remember {
        mutableStateOf("Pixel 套件：应用宝/豌豆荚按包名自动下载；源未收录时可点「单独下载链接」去商店页获取。")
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
        states.getOrPut(app.packageName) { AppState() }

    fun startMirrorDownload(app: PixelApp, state: AppState) {
        working = true
        state.status = AppStatus.Resolving
        log = "正在从镜像源解析 ${app.name}（${app.packageName}）…"
        scope.launch {
            val resolved = MirrorResolver.resolve(prefs.mirrorId, app.packageName)
            resolved.onSuccess { target ->
                log = "${target.sourceName.ifBlank { "镜像源" }}解析成功" +
                    "${target.versionName?.let { "（$it）" } ?: ""}，" +
                    "使用 ${prefs.threads} 线程下载…"
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val tmpDir = File(context.cacheDir, "pixel_dl").apply { mkdirs() }
                        val tmp = File(
                            tmpDir,
                            "${app.packageName}_${System.currentTimeMillis()}.apk"
                        )
                        MultiThreadDownloader.download(target.url, tmp, prefs.threads)
                        val parsed = ArchiveParser.prepareFromFile(context, tmp).getOrThrow()
                        parsed.packageName?.let { actual ->
                            if (actual != app.packageName) {
                                tmp.delete()
                                error("下载到的包名是 $actual，与目标 ${app.packageName} 不一致，已阻止安装")
                            }
                        }
                        val savedResult = runCatching {
                            DownloadPathStore.publish(
                                context, tmp, target.fileName, prefs.treeUri
                            )
                        }
                        val saved = savedResult.getOrNull()
                        tmp.delete()
                        DownloadOutcome(
                            archive = parsed,
                            saved = saved,
                            note = saved?.displayPath
                                ?: "保存到下载目录失败：${savedResult.exceptionOrNull()?.message}"
                        )
                    }
                }
                working = false
                result.onSuccess { outcome ->
                    state.archive = outcome.archive
                    state.saved = outcome.saved
                    state.status = AppStatus.Downloaded
                    log = "已下载：${app.name}（${outcome.archive.format.label}，" +
                        "${outcome.archive.apks.size} 个包，来源 ${target.sourceName.ifBlank { "镜像源" }}" +
                        "${target.versionName?.let { " $it" } ?: ""}）\n" +
                        "保存位置：${outcome.note}\n安装完成后会自动删除安装包。"
                }.onFailure {
                    state.status = AppStatus.Failed
                    log = "下载失败：${it.message ?: "未知错误"}"
                }
            }.onFailure {
                working = false
                state.status = AppStatus.Failed
                log = "镜像解析失败：${it.message ?: "未知错误"}\n" +
                    "可点击「单独下载链接」前往商店页面手动获取。"
            }
        }
    }

    fun startCustomDownload(app: PixelApp, state: AppState) {
        val url = state.url.trim()
        if (url.isBlank()) {
            log = "请先填写下载直链"
            return
        }
        working = true
        state.status = AppStatus.Downloading
        scope.launch {
            val fileName = downloadFileName(app, url)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tmpDir = File(context.cacheDir, "pixel_dl").apply { mkdirs() }
                    val tmp = File(
                        tmpDir,
                        "${app.packageName}_${System.currentTimeMillis()}_$fileName"
                    )
                    MultiThreadDownloader.download(url, tmp, prefs.threads)
                    val parsed = ArchiveParser.prepareFromFile(context, tmp).getOrThrow()
                    parsed.packageName?.let { actual ->
                        if (actual != app.packageName) {
                            tmp.delete()
                            error("下载到的包名是 $actual，与目标 ${app.packageName} 不一致，已阻止安装")
                        }
                    }
                    val savedResult = runCatching {
                        DownloadPathStore.publish(context, tmp, fileName, prefs.treeUri)
                    }
                    val saved = savedResult.getOrNull()
                    tmp.delete()
                    DownloadOutcome(
                        archive = parsed,
                        saved = saved,
                        note = saved?.displayPath
                            ?: "保存到下载目录失败：${savedResult.exceptionOrNull()?.message}"
                    )
                }
            }
            working = false
            result.onSuccess { outcome ->
                state.archive = outcome.archive
                state.saved = outcome.saved
                state.status = AppStatus.Downloaded
                log = "已下载：${app.name}（${outcome.archive.format.label}，" +
                    "${outcome.archive.apks.size} 个包）\n" +
                    "保存位置：${outcome.note}\n安装完成后会自动删除安装包。"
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
            result.onSuccess { message ->
                state.status = AppStatus.Installed
                val cleaned = withContext(Dispatchers.IO) { cleanAfterInstall(context, state, archive) }
                log = message + if (cleaned) {
                    "\n安装完成，已删除安装包与临时文件。"
                } else {
                    "\n安装完成，但删除安装包失败，可到下载目录手动清理。"
                }
            }.onFailure {
                state.status = AppStatus.Failed
                log = "安装失败：${it.message ?: "未知错误"}\n安装包已保留，可重试或手动安装。"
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
                    text = "清单覆盖 Android 10~18 机型预装应用。下载优先走国内可直连的应用宝、豌豆荚，" +
                        "并严格校验包名，避免装成推荐位的其他应用；设置、相机等平台签名应用通常不在公开商店，" +
                        "可通过「单独下载链接」前往 Play 商店或国内商店页面查找，设置类无商店包的组件可直接联网搜索。" +
                        "安装包会落到右上角设置里选定的下载路径，安装完成后自动删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "当前：${
                        if (prefs.mode == SourceMode.MIRROR) mirrorLabel(prefs.mirrorId)
                        else "自定义链接"
                    } · ${prefs.threads} 线程",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("安装方式", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InstallMethod.entries.forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(m.label) }
                        )
                    }
                }
                Text("Android 版本", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = selectedApi == null,
                        onClick = { selectedApi = null },
                        label = { Text("全部版本") }
                    )
                    AndroidVersion.apiLabels().forEach { (api, label) ->
                        FilterChip(
                            selected = selectedApi == api,
                            onClick = { selectedApi = api },
                            label = { Text(label) }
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
                mirrorMode = prefs.mode == SourceMode.MIRROR,
                onMirrorDownload = { startMirrorDownload(app, state) },
                onCustomDownload = { startCustomDownload(app, state) },
                onInstall = { startInstall(app, state) },
                onExternalLinks = {
                    copiedHint = ""
                    linkTarget = app
                },
                onWebSearch = { searchTarget = app }
            )
        }

        LogCard(log = log)
    }

    linkTarget?.let { app ->
        ExternalLinksDialog(
            app = app,
            copiedHint = copiedHint,
            onDismiss = { linkTarget = null },
            onOpen = { link ->
                val ok = StoreLinks.open(context, link)
                if (!ok) log = "无法打开链接：${link.url}"
            },
            onCopy = { text ->
                clipboard.setText(AnnotatedString(text))
                copiedHint = "已复制：$text"
            }
        )
    }

    searchTarget?.let { app ->
        SearchEngineDialog(
            app = app,
            onDismiss = { searchTarget = null },
            onPick = { engineId ->
                val query = SearchEngines.queryFor(app)
                val url = SearchEngines.searchUrl(engineId, query)
                val ok = runCatching {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(url)
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }.isSuccess
                log = if (ok) {
                    "已打开${SearchEngines.entries.firstOrNull { it.id == engineId }?.label ?: engineId}" +
                        "搜索：$query\n请在浏览器结果页自行进入下载页面。"
                } else {
                    "无法打开浏览器搜索：$url"
                }
                searchTarget = null
            }
        )
    }
}

private fun mirrorLabel(id: String): String = when (id) {
    DownloadPrefs.MIRROR_TENCENT -> "应用宝"
    DownloadPrefs.MIRROR_WANDOUJIA -> "豌豆荚"
    else -> "智能选择（应用宝→豌豆荚）"
}

/** 安装成功后清理：用户目录里的安装包 + 解析用的临时目录 */
private fun cleanAfterInstall(
    context: Context,
    state: AppState,
    archive: ArchiveInfo
): Boolean {
    val savedDeleted = state.saved?.let { saved ->
        DownloadPathStore.delete(context, saved).also { ok -> if (ok) state.saved = null }
    } ?: true
    runCatching { archive.apks.firstOrNull()?.parentFile?.deleteRecursively() }
    return savedDeleted
}

@Composable
private fun AppRow(
    app: PixelApp,
    state: AppState,
    ready: Boolean,
    working: Boolean,
    mirrorMode: Boolean,
    onMirrorDownload: () -> Unit,
    onCustomDownload: () -> Unit,
    onInstall: () -> Unit,
    onExternalLinks: () -> Unit,
    onWebSearch: () -> Unit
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

            if (app.webSearchOnly) {
                Text(
                    "系统组件没有官方商店独立包，点击下方按钮选择搜索引擎，" +
                        "在搜索结果中自行进入下载页；安装前请核对包名与来源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onWebSearch,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("上网搜索安装包")
                }
            } else if (app.systemApp) {
                Text(
                    "固件内置 · 平台签名，公开镜像源通常不提供，也不能直接覆盖安装；" +
                        "若有适配本机型的独立安装包，可通过商店链接手动获取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onExternalLinks,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("获取单独下载链接")
                }
            } else {
                if (!mirrorMode) {
                    OutlinedTextField(
                        value = state.url,
                        onValueChange = { state.url = it },
                        label = { Text("下载直链（APK / XAPK / APKS / APKM）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (state.status) {
                        AppStatus.Resolving -> Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("解析中…") }

                        AppStatus.Downloading -> Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("下载中…") }

                        AppStatus.Downloaded, AppStatus.Installed -> {
                            OutlinedButton(
                                onClick = if (mirrorMode) onMirrorDownload else onCustomDownload,
                                enabled = !working,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("重新下载")
                            }
                            Button(
                                onClick = onInstall,
                                enabled = ready && !working &&
                                    state.status != AppStatus.Installed,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (state.status == AppStatus.Installed) "已安装" else "安装")
                            }
                        }

                        else -> Button(
                            onClick = if (mirrorMode) onMirrorDownload else onCustomDownload,
                            enabled = ready && !working &&
                                (mirrorMode || state.url.isNotBlank()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    state.status == AppStatus.Failed -> "重试"
                                    mirrorMode -> "镜像下载"
                                    else -> "下载"
                                }
                            )
                        }
                    }
                }

                TextButton(onClick = onExternalLinks) {
                    Text("镜像源没有？获取单独下载链接")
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

@Composable
private fun ExternalLinksDialog(
    app: PixelApp,
    copiedHint: String,
    onDismiss: () -> Unit,
    onOpen: (StoreLinks.Link) -> Unit,
    onCopy: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${app.name} · 单独下载") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "包名：${app.packageName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "自动镜像未收录时，可打开以下官方商店详情页手动下载；" +
                        "Play 商店会优先调用本机 Play 应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StoreLinks.links(app.packageName).forEach { link ->
                    OutlinedButton(
                        onClick = { onOpen(link) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(link.label)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { onCopy(app.packageName) }) {
                        Text("复制包名")
                    }
                }
                if (copiedHint.isNotBlank()) {
                    Text(
                        copiedHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun SearchEngineDialog(
    app: PixelApp,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val query = SearchEngines.queryFor(app)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择搜索引擎") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "将搜索：$query",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SearchEngines.entries.forEach { engine ->
                    OutlinedButton(
                        onClick = { onPick(engine.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(engine.label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun statusLabel(status: AppStatus): String = when (status) {
    AppStatus.Idle -> "待下载"
    AppStatus.Resolving -> "解析下载地址"
    AppStatus.Downloading -> "多线程下载中"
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
