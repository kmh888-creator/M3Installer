package com.m3.installer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.IncomingBus
import com.m3.installer.installer.IncomingFile
import com.m3.installer.installer.InstallController
import com.m3.installer.installer.InstallMethod
import com.m3.installer.installer.InstallResultReceiver
import com.m3.installer.installer.MtIntegration
import com.m3.installer.model.ArchiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstallerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var method by remember { mutableStateOf(InstallMethod.System) }
    var archive by remember { mutableStateOf<ArchiveInfo?>(null) }
    var log by remember { mutableStateOf("支持 APK / XAPK / APKS / APKM / ZIP，选择文件开始。") }
    var working by remember { mutableStateOf(false) }
    var showMtDialog by remember { mutableStateOf(false) }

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

    // 从 MT 管理器“打开方式”送进来的文件
    LaunchedEffect(Unit) {
        IncomingBus.flow.collectLatest { batch ->
            val files = batch?.files ?: return@collectLatest
            val first = files.firstOrNull() ?: return@collectLatest
            working = true
            log = "收到 MT 传入：${first.displayName}\n正在解析 ..."
            val result = withContext(Dispatchers.IO) { loadIncoming(context, first) }
            working = false
            applyResult(
                result,
                onInfo = { archive = it },
                onLog = { archive = null; log = it },
                prefix = "来源：MT / 外部文件管理器"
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

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("M3 Installer") },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors()
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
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
                        Text(if (working) "解析中…" else "系统选择器选取")
                    }

                    OutlinedButton(
                        onClick = {
                            if (MtIntegration.isInstalled(context)) {
                                showMtDialog = true
                            } else {
                                log = "未检测到 MT 管理器（bin.mt.plus）"
                            }
                        },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("通过 MT 管理器选取")
                    }

                    Text(
                        text = "在 MT 里长按文件 → 打开方式 → 类型（外部应用）→ M3 Installer，即可直接带包回到这里。",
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

            StorageCard(onLog = { log = it })

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("日志", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = log,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }

    if (showMtDialog) {
        AlertDialog(
            onDismissRequest = { showMtDialog = false },
            title = { Text("在 MT 管理器中选取") },
            text = {
                Text(
                    "1. 打开 MT 管理器，找到 APK / XAPK / APKS / APKM 文件\n" +
                        "2. 长按文件 → 打开方式…\n" +
                        "3. 点右上角「类型」切到外部应用\n" +
                        "4. 选择 M3 Installer\n\n" +
                        "选完后会自动回到本页并解析该文件。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMtDialog = false
                        val ok = MtIntegration.launch(context)
                        log = if (ok) {
                            "已打开 MT 管理器，长按文件 → 打开方式 → 类型 → M3 Installer"
                        } else {
                            "无法启动 MT 管理器"
                        }
                    }
                ) {
                    Text("打开 MT")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMtDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun StorageCard(onLog: (String) -> Unit) {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("文件访问权限", style = MaterialTheme.typography.titleMedium)
            Text(
                if (granted) "已授予「所有文件访问权限」，可直接读取 MT 传入的路径。"
                else "未授予时，MT 若以文件路径方式传递会读取失败，建议开启。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        openAllFilesSettings(context)
                        onLog("已跳转权限页面，返回后请确认开关已打开")
                    }
                ) { Text(if (granted) "权限设置" else "去开启权限") }

                OutlinedButton(
                    onClick = {
                        granted = Environment.isExternalStorageManager()
                        onLog(if (granted) "已授予所有文件访问权限" else "尚未授予所有文件访问权限")
                    }
                ) { Text("刷新状态") }
            }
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

private suspend fun loadIncoming(context: Context, file: IncomingFile): Result<ArchiveInfo> {
    return withContext(Dispatchers.IO) {
        val uri = file.uri
        if (uri != null) {
            ArchiveParser.prepareFromUri(context, uri, file.displayName)
        } else {
            val path = file.path ?: return@withContext Result.failure(IllegalStateException("未获取到文件路径"))
            val f = File(path)
            if (!f.canRead()) {
                return@withContext Result.failure(
                    IllegalStateException("无法读取 $path，请先授予「所有文件访问权限」")
                )
            }
            ArchiveParser.prepareFromFile(context, f, file.displayName)
        }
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

private fun openAllFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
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
