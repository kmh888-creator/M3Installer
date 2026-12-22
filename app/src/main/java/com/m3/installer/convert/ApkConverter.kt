package com.m3.installer.convert

import android.content.Context
import com.m3.installer.model.ArchiveFormat
import com.m3.installer.model.ArchiveInfo
import java.io.File

/** 转换结果：提取出的主 APK + 需要明确告知用户的限制 */
data class ConvertedApk(
    val file: File,
    val packageName: String?,
    val versionName: String?,
    val sourceFormat: ArchiveFormat,
    val splitCount: Int,
    val warning: String?
)

/**
 * 把 XAPK / APKS / APKM / ZIP 容器中的主 APK 提取为独立 APK。
 *
 * 注意：APKS/APKM 多为 split APK 集合（base + ABI/密度/语言分包），
 * 无法在手机端无损合并成单个 APK，这里提取的是 base 主包；
 * 完整安装仍应走 PackageInstaller 会话（[ArchiveInfo.apks] 全量安装）。
 */
object ApkConverter {

    fun convert(context: Context, archive: ArchiveInfo): ConvertedApk {
        val main = archive.apks.firstOrNull()
            ?: error("容器内没有找到 APK，无法转换")

        val outDir = File(context.cacheDir, "converted").apply { mkdirs() }
        val pkgPart = archive.packageName?.takeIf { it.isNotBlank() }
            ?: main.name.substringBeforeLast('.')
        val verPart = archive.versionName?.takeIf { it.isNotBlank() }?.let { "_$it" } ?: ""
        val outName = "${sanitize(pkgPart)}${verPart}_converted.apk"
        val out = File(outDir, outName)

        main.inputStream().use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }

        val warning = buildWarning(archive)

        return ConvertedApk(
            file = out,
            packageName = archive.packageName,
            versionName = archive.versionName,
            sourceFormat = archive.format,
            splitCount = archive.apks.size,
            warning = warning
        )
    }

    private fun buildWarning(archive: ArchiveInfo): String? {
        val parts = mutableListOf<String>()

        if (archive.apks.size > 1) {
            parts += "源包包含 ${archive.apks.size} 个 split APK（架构 / 分辨率 / 语言分包）。" +
                "转换只提取主包 base.apk，缺少必要分包时可能安装失败或闪退；" +
                "要完整安装请直接点「直接安装」，系统会安装全部分包。"
        }

        if (archive.format == ArchiveFormat.XAPK) {
            parts += "若原 XAPK 还带有 OBB 数据包，数据包不会被合并进 APK，" +
                "大型游戏安装后可能需要另行放置数据包。"
        }

        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "app" }
}
