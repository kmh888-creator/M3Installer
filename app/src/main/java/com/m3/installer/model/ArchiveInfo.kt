package com.m3.installer.model

import java.io.File

enum class ArchiveFormat(val label: String, val container: Boolean) {
    APK("APK", false),
    XAPK("XAPK", true),
    APKS("APKS", true),
    APKM("APKM", true),
    ZIP("ZIP", true);

    companion object {
        fun fromName(name: String?): ArchiveFormat {
            val n = name?.lowercase() ?: return APK
            return when {
                n.endsWith(".xapk") -> XAPK
                n.endsWith(".apks") -> APKS
                n.endsWith(".apkm") -> APKM
                n.endsWith(".zip") -> ZIP
                else -> APK
            }
        }
    }
}

data class ArchiveInfo(
    val displayName: String,
    val format: ArchiveFormat,
    val packageName: String?,
    val versionName: String?,
    val apks: List<File>,
    val minSdk: Int? = null
) {
    val isMultiApk: Boolean get() = apks.size > 1
    val totalSize: Long get() = apks.sumOf { it.length() }
}
