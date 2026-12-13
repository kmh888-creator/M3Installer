package com.m3.installer.installer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow

/** 从系统「用其他应用打开」/ 分享进来的待安装文件 */
data class IncomingFile(
    val uri: Uri,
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

        return uris.distinct().mapNotNull { uri ->
            val scheme = uri.scheme?.lowercase()
            if (scheme != "content" && scheme != "file") return@mapNotNull null
            val name = if (scheme == "file") {
                uri.lastPathSegment?.substringAfterLast('/') ?: "package"
            } else {
                queryName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "package"
            }
            if (!SUPPORTED.any { name.lowercase().endsWith(it) }) return@mapNotNull null
            IncomingFile(uri = uri, displayName = name)
        }.distinctBy { it.uri.toString() }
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
