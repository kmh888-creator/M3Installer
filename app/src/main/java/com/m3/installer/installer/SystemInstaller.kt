package com.m3.installer.installer

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.m3.installer.model.ArchiveInfo
import java.io.File

/**
 * 系统安装：
 * - 单个 APK：通过 FileProvider 直接拉起系统包安装器（ACTION_VIEW），兼容性最好；
 * - 多个分包（APKS/XAPK 内多 APK）：走 PackageInstaller 会话，
 *   由 [InstallResultReceiver] 处理 PENDING_USER_ACTION 拉起确认页。
 */
object SystemInstaller {

    fun install(context: Context, archive: ArchiveInfo): Result<String> = runCatching {
        val apks = archive.apks
        require(apks.isNotEmpty()) { "没有可安装的 APK" }

        if (apks.size == 1) {
            launchSystemPackageInstaller(context, apks.first())
            "已拉起系统安装器，请在弹窗中确认安装。"
        } else {
            SessionInstaller.install(context, archive).getOrThrow()
        }
    }

    private fun launchSystemPackageInstaller(context: Context, apk: File) {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
