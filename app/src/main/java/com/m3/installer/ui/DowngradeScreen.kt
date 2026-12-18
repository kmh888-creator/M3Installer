package com.m3.installer.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.m3.installer.installer.Prereq
import com.m3.installer.installer.PrereqAction
import com.m3.installer.installer.PrerequisiteChecker
import com.m3.installer.installer.ShizukuManager
import com.m3.installer.installer.ShizukuShellInstaller
import com.m3.installer.model.ArchiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DowngradeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var archive by remember { mutableStateOf<ArchiveInfo?>(null) }
    var log by remember {
        mutableStateOf("通过 Shizuku 覆盖安装旧版本；选择 APK / XAPK / APKS / APKM / ZIP 开始。")
    }
    var working by remember { mutableStateOf(false) }

    var prereq by remember { mutableStateOf<Prereq>(Prereq.Ok) }
    var prereqChecking by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
    }

    suspend fun evaluatePrereq() {
        prereqChecking = true
        prereq = PrerequisiteChecker.shizuku()
        prereqChecking = false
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
                refreshTick++
            }

            else -> scope.launch { evaluatePrereq() }
        }
    }

    LaunchedEffect(refreshTick) {
        evaluatePrereq()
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
                Text("降级安装（Shizuku）", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "通过 Shizuku 以 shell 权限执行 pm install -d -r（多分包为 install-multiple -d -r），可覆盖安装旧版本。系统应用（如设置）需签名一致；覆盖结果属于用户更新，不会改动系统分区。",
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
                        text = missing?.reason ?: "Shizuku 未就绪。",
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
                                PrereqAction.OpenShizukuManager -> "打开 Shizuku"
                                PrereqAction.RequestShizukuPermission -> "请求授权"
                                else -> "开启"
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

            Button(
                onClick = {
                    val current = archive ?: run {
                        log = "请先选择安装包"
                        return@Button
                    }
                    working = true
                    log = "正在通过 Shizuku 降级安装…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            ShizukuShellInstaller.installDowngrade(current)
                        }
                        working = false
                        result.onSuccess { log = it }
                            .onFailure { log = "降级安装失败：${it.message ?: "未知错误"}" }
                    }
                },
                enabled = !working && archive != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (working) "处理中…" else "开始降级安装")
            }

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
