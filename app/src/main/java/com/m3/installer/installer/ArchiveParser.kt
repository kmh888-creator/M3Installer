package com.m3.installer.installer

import android.content.Context
import android.net.Uri
import com.m3.installer.model.ArchiveFormat
import com.m3.installer.model.ArchiveInfo
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipFile

object ArchiveParser {

    fun prepareFromUri(context: Context, uri: Uri, displayName: String): Result<ArchiveInfo> =
        prepare(context, displayName) { context.contentResolver.openInputStream(uri) }

    fun prepareFromFile(context: Context, file: File, displayName: String): Result<ArchiveInfo> =
        prepare(context, displayName) { FileInputStream(file) }

    private fun prepare(
        context: Context,
        displayName: String,
        open: () -> InputStream?
    ): Result<ArchiveInfo> = runCatching {
        val format = ArchiveFormat.fromName(displayName)
        val workDir = File(context.cacheDir, "installer_${System.currentTimeMillis()}")
        workDir.mkdirs()

        val source = File(workDir, "source_$displayName")
        val input = open() ?: error("无法读取所选文件")
        input.use { ins ->
            source.outputStream().use { out -> ins.copyTo(out) }
        }

        if (!format.container) {
            val (pkg, ver) = readApkMeta(context, source)
            ArchiveInfo(
                displayName = displayName,
                format = format,
                packageName = pkg,
                versionName = ver,
                apks = listOf(source)
            )
        } else {
            val extracted = extractApks(source, workDir)
            require(extracted.isNotEmpty()) { "容器内未找到可安装的 APK" }
            val (pkg, ver) = readContainerMeta(source)
            ArchiveInfo(
                displayName = displayName,
                format = format,
                packageName = pkg,
                versionName = ver,
                apks = extracted
            )
        }
    }

    private fun extractApks(source: File, outDir: File): List<File> {
        val result = mutableListOf<File>()
        ZipFile(source).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (!entry.name.lowercase().endsWith(".apk")) continue
                val outFile = File(outDir, File(entry.name).name)
                zip.getInputStream(entry).use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
                result.add(outFile)
            }
        }
        return result.sortedWith(compareByDescending { it.name.equals("base.apk", true) })
    }

    private fun readContainerMeta(source: File): Pair<String?, String?> {
        return try {
            ZipFile(source).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    if (!entry.name.lowercase().endsWith(".json")) continue
                    val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    val json = JSONObject(text)
                    val pkg = json.optString("package_name").ifBlank { json.optString("package") }
                    val ver = json.optString("version_name").ifBlank { json.optString("versionName") }
                    if (pkg.isNotBlank()) return pkg to ver.ifBlank { null }
                }
                null to null
            }
        } catch (_: Exception) {
            null to null
        }
    }

    private fun readApkMeta(context: Context, apk: File): Pair<String?, String?> {
        return try {
            val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
            info?.let { it.packageName to it.versionName } ?: (null to null)
        } catch (_: Exception) {
            null to null
        }
    }
}
