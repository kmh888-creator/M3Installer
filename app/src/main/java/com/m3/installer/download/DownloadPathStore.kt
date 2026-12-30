package com.m3.installer.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import java.io.File

/** 已落盘的下载文件句柄：普通 File 或 SAF 文档，供安装后清理使用 */
data class SavedFile(
    val displayPath: String,
    val file: File? = null,
    val uri: Uri? = null
)

/** 下载文件落盘：用户选择的 SAF 目录，或应用私有下载目录 */
object DownloadPathStore {

    fun defaultDir(context: Context): File =
        (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "Download")).apply { mkdirs() }

    fun defaultPath(context: Context): String = defaultDir(context).absolutePath

    /** 按用户设置落盘：优先 SAF 目录，未设置时用应用私有下载目录 */
    fun publish(
        context: Context,
        temp: File,
        displayName: String,
        treeUri: String?
    ): SavedFile {
        return if (!treeUri.isNullOrBlank()) {
            copyToSaf(context, temp, displayName, Uri.parse(treeUri))
        } else {
            copyToFileDir(context, temp, displayName)
        }
    }

    /** 安装完成后删除安装包（SAF 文档或私有目录文件） */
    fun delete(context: Context, saved: SavedFile): Boolean = runCatching {
        saved.file?.let { return@runCatching it.delete() }
        val uri = saved.uri ?: return@runCatching false
        DocumentFile.fromSingleUri(context, uri)?.delete() ?: false
    }.getOrDefault(false)

    private fun uniqueName(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot < 0) return "${name}_${System.currentTimeMillis()}"
        return "${name.substring(0, dot)}_${System.currentTimeMillis()}${name.substring(dot)}"
    }

    private fun copyToFileDir(context: Context, temp: File, displayName: String): SavedFile {
        val dest = File(defaultDir(context), uniqueName(displayName))
        temp.inputStream().use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        return SavedFile(displayPath = dest.absolutePath, file = dest)
    }

    private fun copyToSaf(
        context: Context,
        temp: File,
        displayName: String,
        tree: Uri
    ): SavedFile {
        val root = DocumentFile.fromTreeUri(context, tree)
            ?: error("无法访问所选文件夹，请重新选择下载路径")
        if (!root.canWrite()) error("所选文件夹不可写，请重新选择下载路径")

        val mime = when {
            displayName.endsWith(".apk", true) ->
                "application/vnd.android.package-archive"

            displayName.endsWith(".zip", true) ||
                displayName.endsWith(".xapk", true) ||
                displayName.endsWith(".apks", true) ||
                displayName.endsWith(".apkm", true) ->
                "application/zip"

            else -> "application/octet-stream"
        }
        val target = root.createFile(mime, uniqueName(displayName))
            ?: error("无法在所选文件夹创建文件")

        context.contentResolver.openOutputStream(target.uri)?.use { out ->
            temp.inputStream().use { it.copyTo(out) }
        } ?: error("无法写入所选文件夹")

        return SavedFile(
            displayPath = "${root.name ?: "所选文件夹"}/${target.name ?: displayName}",
            uri = target.uri
        )
    }
}
