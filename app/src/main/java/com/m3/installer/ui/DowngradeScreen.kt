package com.m3.installer.ui

import android.content.Context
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.InstallMethod
import com.m3.installer.installer.PermissionEvents
import com.m3.installer.installer.Prereq
import com.m3.installer.installer.PrereqAction
import com.m3.installer.installer.PrerequisiteChecker
import com.m3.installer.installer.RootInstaller
import com.m3.installer.installer.ShizukuManager
import com.m3.installer.installer.ShizukuShellInstaller
import com.m3.installer.model.ArchiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DowngradeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var archive by remember { mutableStateOf<ArchiveInfo?>(null) }
    var log by remember {
        mutableStateOf("通过 Shizuku / Root 强制覆盖安装旧版本；选择 APK / XAPK / APKS / APKM / ZIP 开始。")
    }
    var working by remember { mutableStateOf(false) }

    var method by remember { mutableStateOf(InstallMethod.Shizuku) }
    var forceReplace by remember { mutableStateOf(false) }

    var prereq by remember { mutableStateOf<Prereq>(Prereq.Ok) }
    var prereqChecking by remember { mutableStateOf(true) }
    var detectMsg by remember { mutableStateOf("") }
    var refreshTick by remember { mutableStateOf(0) }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
    }

    suspend fun evaluatePrereq() {
        prereqChecking = true
        prereq = when (method) {
            InstallMethod.Root -> {
                val ok = withContext(Dispatchers.IO) { PrerequisiteChecker.rootOk() }
                if (ok) {
                    Prereq.Ok
                } else {
                    Prereq.Missing(
                        "未获取到 Root 权限，Root 降级不可用。",
                        PrereqAction.RootProbe
                    )
                }
            }

            else -> PrerequisiteChecker.shizuku()
        }
        detectMsg = when (method) {
            InstallMethod.Root -> if (prereq is Prereq.Ok) "Root 已授权" else "Root 不可用"
            else -> ShizukuManager.probe().message
        }
        prereqChecking = false
    }

    // 从 Shizuku 授权页 / 管理器返回时自动重检
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Shizuku 授权结果回调 / 轮询发现已授权后自动重检
    DisposableEffect(Unit) {
        val unsubscribe = PermissionEvents.subscribe { message ->
            log = message
            scope.launch {
                delay(200)
                evaluatePrereq()
            }
        }
        onDispose { unsubscribe() }
    }

    LaunchedEffect(method, refreshTick) {
        evaluatePrereq()
    }

    fun runAction(action: PrereqAction) {
        when (action) {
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
                log = "已发出授权请求，请在弹窗中允许。授予后会自动重新检测。"
                // 授权结果由 PermissionEvents 轮询回调与 ON_RESUME 自动刷新
            }

            else -> scope.launch { evaluatePrereq() }
        }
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
            result.onSuccess { info ->
                archive = info
                log = buildString {
                    append("已解析：").append(info.format.label).appendLine()
                    append("包含 ").append(info.apks.size).append(" 个 APK")
                    append("（").append(formatSize(info.totalSize)).append("）")
                    info.packageName?.let { p -> appendLine().append("包名：").append(p) }
                    info.versionName?.let { v -> append("    版本：").append(v) }
                }
            }.onFailure {
                log = "解析失败：${it.message ?: "未知错误"}"
            }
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
                Text("降级安装（强制覆盖）", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "安装参数已拉满：-d 允许降级、-r 保留数据、-t 测试包、-g 授予全部权限；" +
                        "遇到 targetSdk 拦截会自动追加 bypass 参数。" +
                        "Root 方式以 uid 0 执行，权限高于 Shizuku shell，可覆盖系统应用（需同签名）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(InstallMethod.Shizuku, InstallMethod.Root).forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(m.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("强制替换模式", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "签名冲突或版本不允许时，先卸载用户层再全新安装（数据可能丢失，" +
                                "系统应用卸载后仍是原厂版本可恢复）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = forceReplace,
                        onCheckedChange = { forceReplace = it }
                    )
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
                        text = missing?.reason ?: "当前方式权限未就绪。",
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
                                PrereqAction.OpenShizukuManager -> "打开 Shizuku"
                                PrereqAction.RequestShizukuPermission -> "请求授权"
                                PrereqAction.RootProbe -> "获取 Root 权限"
                                else -> "开启"
                            }
                        )
                    }
                    TextButton(
                        onClick = {
                            log = "正在重新检测…"
                            scope.launch { evaluatePrereq() }
                        },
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
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val current = archive ?: run {
                            log = "请先选择安装包"
                            return@Button
                        }
                        working = true
                        log = "正在通过 ${method.label} 降级安装…" +
                            if (forceReplace) "（强制替换模式）" else ""
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                when (method) {
                                    InstallMethod.Root ->
                                        RootInstaller.install(current, forceReplace)
                                    else ->
                                        ShizukuShellInstaller.installDowngrade(
                                            current,
                                            forceReplace
                                        )
                                }
                            }
                            working = false
                            result.onSuccess { log = it }
                                .onFailure {
                                    log = "降级安装失败：${it.message ?: "未知错误"}"
                                }
                        }
                    },
                    enabled = !working && archive != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (working) "处理中…" else "开始降级安装")
                }

                OutlinedButton(
                    onClick = {
                        log = "正在重新检测…"
                        scope.launch { evaluatePrereq() }
                    },
                    enabled = !prereqChecking,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (prereqChecking) "检测中…" else "重新检测")
                }
            }

            LogCard(log = log)
        }
    }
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
