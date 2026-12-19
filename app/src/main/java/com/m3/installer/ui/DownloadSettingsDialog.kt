package com.m3.installer.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.m3.installer.download.DownloadPathStore
import com.m3.installer.download.DownloadPrefs
import com.m3.installer.download.DownloadSettings
import com.m3.installer.download.SourceMode

@Composable
fun DownloadSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs by DownloadSettings.state.collectAsState()

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            DownloadSettings.setTreeUri(uri)
        }
    }

    val folderName = remember(prefs.treeUri) {
        prefs.treeUri?.let {
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it))?.name }
                .getOrNull()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("下载设置") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 来源模式
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("下载来源", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.mode == mode,
                                onClick = { DownloadSettings.setMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        if (prefs.mode == SourceMode.MIRROR) {
                            "按包名自动从镜像源解析下载地址；源未收录或已下架时会在日志中说明。"
                        } else {
                            "每个应用使用手动填写的直链下载。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 镜像源选择
                if (prefs.mode == SourceMode.MIRROR) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("镜像源", style = MaterialTheme.typography.titleSmall)
                        MirrorRow(
                            selected = prefs.mirrorId == DownloadPrefs.MIRROR_AUTO,
                            title = "智能选择（推荐）",
                            desc = "应用宝优先解析，未收录或不可下载时自动转豌豆荚。",
                            onClick = {
                                DownloadSettings.setMirror(DownloadPrefs.MIRROR_AUTO)
                            }
                        )
                        MirrorRow(
                            selected = prefs.mirrorId == DownloadPrefs.MIRROR_TENCENT,
                            title = "应用宝（国内直连）",
                            desc = "腾讯官方 CDN，无需登录；按包名校验，避免下错应用。",
                            onClick = {
                                DownloadSettings.setMirror(DownloadPrefs.MIRROR_TENCENT)
                            }
                        )
                        MirrorRow(
                            selected = prefs.mirrorId == DownloadPrefs.MIRROR_WANDOUJIA,
                            title = "豌豆荚（国内直连）",
                            desc = "跳转阿里 CDN，支持多线程与断点分片；仅收录其市场内的安装包。",
                            onClick = {
                                DownloadSettings.setMirror(DownloadPrefs.MIRROR_WANDOUJIA)
                            }
                        )
                    }
                }

                // 线程数
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "下载线程：${prefs.threads}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = prefs.threads.toFloat(),
                        onValueChange = { DownloadSettings.setThreads(it.toInt()) },
                        valueRange = DownloadPrefs.MIN_THREADS.toFloat()..
                            DownloadPrefs.MAX_THREADS.toFloat(),
                        steps = DownloadPrefs.MAX_THREADS - DownloadPrefs.MIN_THREADS - 1
                    )
                    Text(
                        "${DownloadPrefs.MIN_THREADS} ~ ${DownloadPrefs.MAX_THREADS} 线程，" +
                            "服务器不支持分片时自动单线程。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 下载路径
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("下载路径", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (folderName != null) {
                            "已选文件夹：$folderName"
                        } else {
                            "默认：${DownloadPathStore.defaultPath(context)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { folderPicker.launch(null) }) {
                            Text("选择文件夹")
                        }
                        if (prefs.treeUri != null) {
                            TextButton(onClick = { DownloadSettings.setTreeUri(null) }) {
                                Text("恢复默认")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun MirrorRow(
    selected: Boolean,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
