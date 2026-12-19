package com.m3.installer.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import java.io.File

/** 下载文件落盘：用户选择的 SAF 目录，或应用私有下载目录 */
object DownloadPathStore {

    fun defaultDir(context: Context): File =
        (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "Download")).apply { mkdirs() }

    fun defaultPath(context: Context): String = defaultDir(context).absolutePath

    fun publish(
        context: Context,
        temp: File,
        displayName: String,
        treeUri: String?
    ): String {
        return if (!treeUri.isNullOrBlank()) {
            copyToSaf(context, temp, displayName, Uri.parse(treeUri))
        } else {
            copyToFileDir(context, temp, displayName)
        }
    }

    private fun uniqueName(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot < 0) return "${name}_${System.currentTimeMillis()}"
        return "${name.substring(0, dot)}_${System.currentTimeMillis()}${name.substring(dot)}"
    }

    private fun copyToFileDir(context: Context, temp: File, displayName: String): String {
        val dest = File(defaultDir(context), uniqueName(displayName))
        temp.inputStream().use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        return dest.absolutePath
    }

    private fun copyToSaf(
        context: Context,
        temp: File,
        displayName: String,
        tree: Uri
    ): String {
        val root = DocumentFile.fromTreeUri(context, tree)
            ?: error("无法访问所选文件夹，请重新选择下载路径")
        if (!root.canWrite()) error("所选文件夹不可写，请重新选择下载路径")

        val baseName = displayName.substringBeforeLast('.')
        val mime = when {
            displayName.endsWith(".apk", true) ->
                "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
        val target = root.createFile(mime, uniqueName(baseName))
            ?: error("无法在所选文件夹创建文件")

        context.contentResolver.openOutputStream(target.uri)?.use { out ->
            temp.inputStream().use { it.copyTo(out) }
        } ?: error("无法写入所选文件夹")

        return target.name ?: displayName
    }
}
