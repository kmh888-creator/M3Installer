package com.m3.installer.installer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** 从外部（MT 管理器 / 其他文件管理器）传进来的待安装文件 */
data class IncomingFile(
    val uri: Uri?,
    val path: String?,
    val displayName: String
)

/** 把 Intent 里的文件交给界面，避免 Activity 重建时丢失 */
object IncomingBus {
    data class Batch(val id: Long, val files: List<IncomingFile>)

    val flow = MutableStateFlow<Batch?>(null)

    fun publish(files: List<IncomingFile>) {
        if (files.isNotEmpty()) {
            flow.value = Batch(System.nanoTime(), files)
        }
    }
}

object IncomingIntent {

    private val SUPPORTED = listOf(".apk", ".xapk", ".apks", ".apkm", ".zip")

    /** 解析 ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE 携带的文件 */
    fun parse(context: Context, intent: Intent?): List<IncomingFile> {
        if (intent == null) return emptyList()

        val uris = mutableListOf<Uri>()
        intent.data?.let { uris.add(it) }

        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        @Suppress("DEPRECATION")
        intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
        @Suppress("DEPRECATION")
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }

        val result = mutableListOf<IncomingFile>()

        uris.distinct().forEach { uri ->
            val scheme = uri.scheme?.lowercase()
            if (scheme != "content" && scheme != "file") return@forEach
            val name = if (scheme == "file") {
                uri.lastPathSegment?.substringAfterLast('/') ?: "package"
            } else {
                queryName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "package"
            }
            result.add(IncomingFile(uri = uri, path = null, displayName = name))
        }

        // 部分文件管理器（含 MT 的某些入口）直接给绕对路径
        val pathKeys = listOf("path", "file_path", "filePath", "single_path", "selected_path", "mt_path")
        pathKeys.forEach { key ->
            val p = intent.getStringExtra(key) ?: return@forEach
            if (p.isBlank()) return@forEach
            val file = File(p)
            result.add(IncomingFile(uri = null, path = file.absolutePath, displayName = file.name))
        }

        return result
            .filter { f -> SUPPORTED.any { f.displayName.lowercase().endsWith(it) } }
            .distinctBy { f -> f.uri?.toString() ?: f.path }
    }

    private fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull()
}
