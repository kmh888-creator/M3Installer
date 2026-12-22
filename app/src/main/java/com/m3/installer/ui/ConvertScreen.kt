package com.m3.installer.ui

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.m3.installer.convert.ApkConverter
import com.m3.installer.convert.ConvertedApk
import com.m3.installer.download.DownloadPathStore
import com.m3.installer.download.DownloadSettings
import com.m3.installer.installer.ArchiveParser
import com.m3.installer.installer.InstallController
import com.m3.installer.installer.InstallMethod
import com.m3.installer.installer.InstallResultReceiver
import com.m3.installer.installer.Prereq
import com.m3.installer.installer.PrereqAction
import com.m3.installer.installer.PrerequisiteChecker
import com.m3.installer.model.ArchiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ConvertScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var working by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var archive by remember { mutableStateOf<ArchiveInfo?>(null) }
    var converted by remember { mutableStateOf<ConvertedApk?>(null) }
    var savedPath by remember { mutableStateOf<String?>(null) }
    var log by remember {
        mutableStateOf("把 XAPK / APKS / APKM / ZIP 里的主 APK 提取出来，转换后可直接安装、保存或分享。")
    }

    var prereq by remember { mutableStateOf<Prereq>(Prereq.Ok) }
    var refreshTick by remember { mutableStateOf(0) }
    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { refreshTick++ }

    LaunchedEffect(refreshTick) {
        prereq = if (PrerequisiteChecker.systemOk(context)) {
            Prereq.Ok
        } else {
            Prereq.Missing(
                "未开启「允许安装未知应用」，转换后的 APK 无法直接拉起安装器。",
                PrereqAction.UnknownSources
            )
        }
    }

    LaunchedEffect(Unit) {
        InstallResultReceiver.lastResult.collectLatest { result ->
            if (!result.isNullOrBlank()) {
                installing = false
                log = result
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = queryDisplayName(context, uri) ?: "package"
        working = true
        converted = null
        savedPath = null
        log = "正在解析并转换 $name …"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ArchiveParser.prepareFromUri(context, uri, name).mapCatching { info ->
                    val out = ApkConverter.convert(context, info)
                    info to out
                }
            }
            working = false
            result.onSuccess { (info, out) ->
                archive = info
                converted = out
                log = buildString {
                    append("转换完成：").append(out.file.name)
                    appendLine()
                    append("来源：").append(out.sourceFormat.label)
                    append(" · 提取 ").append(out.splitCount).append(" 个 APK 中的主包")
                    out.packageName?.let { appendLine().append("包名：").append(it) }
                    out.versionName?.let { append("    版本：").append(it) }
                    appendLine()
                    append("大小：").append(formatSize(out.file.length()))
                    if (out.warning != null) {
                        appendLine().appendLine()
                        append("注意：").append(out.warning)
                    }
                }
            }.onFailure {
                archive = null
                converted = null
                log = "转换失败：${it.message ?: "未知错误"}"
            }
        }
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("特殊包转 APK", style = MaterialTheme.typography.titleMedium)
                Text(
                    "选择 XAPK / APKS / APKM / ZIP / APK 文件，自动提取主 APK。" +
                        "转换不会修改原文件，提取结果可直接安装、保存到下载目录或分享给其他应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        picker.launch(
                            arrayOf(
                                "application/vnd.android.package-archive",
                                "application/octet-stream",
                                "application/zip",
                                "*/*"
                            )
                        )
                    },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (working) "转换中…" else "选择文件并转换")
                }
            }
        }

        val out = converted
        if (out != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("转换结果", style = MaterialTheme.typography.titleMedium)
                    Text(out.file.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${formatSize(out.file.length())} · ${out.sourceFormat.label} → APK",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    out.warning?.let { warning ->
                        Text(
                            warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (prereq is Prereq.Ok) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val info = archive ?: return@Button
                                    installing = true
                                    log = if (info.isMultiApk) {
                                        "正在通过系统会话安装全部分包，请在弹窗中确认…"
                                    } else {
                                        "正在拉起系统安装器…"
                                    }
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            InstallController.install(
                                                context,
                                                InstallMethod.System,
                                                info
                                            )
                                        }
                                        result.onSuccess { log = it }
                                            .onFailure {
                                                installing = false
                                                log = "安装失败：${it.message ?: "未知错误"}"
                                            }
                                    }
                                },
                                enabled = !installing,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (installing) "安装中…" else "直接安装")
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val saved = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val treeUri = DownloadSettings.state.value.treeUri
                                                DownloadPathStore.publish(
                                                    context,
                                                    out.file,
                                                    out.file.name,
                                                    treeUri
                                                )
                                            }
                                        }
                                        saved.onSuccess {
                                            savedPath = it.displayPath
                                            log = "已保存到：${it.displayPath}"
                                        }.onFailure {
                                            log = "保存失败：${it.message ?: "未知错误"}"
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("保存")
                            }
                        }

                        OutlinedButton(
                            onClick = { shareApk(context, out.file) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("分享 APK")
                        }

                        savedPath?.let {
                            Text(
                                "已保存：$it",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        val missing = prereq as? Prereq.Missing
                        Text(
                            missing?.reason ?: "系统安装权限未就绪。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                settingsLauncher.launch(
                                    PrerequisiteChecker.unknownSourcesIntent(context)
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("去开启安装权限")
                        }
                        TextButton(onClick = { refreshTick++ }) {
                            Text("重新检测")
                        }
                    }
                }
            }
        }

        LogCard(log = log)
    }
}

private fun shareApk(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/vnd.android.package-archive"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(intent, "分享 APK")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

private fun queryDisplayName(context: Context, uri: android.net.Uri): String? {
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
        } else {
            null
        }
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
