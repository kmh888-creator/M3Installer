package com.m3.installer.installer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.m3.installer.model.ArchiveInfo

object SessionInstaller {

    fun install(context: Context, archive: ArchiveInfo): Result<String> {
        return runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )

            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)

            archive.apks.forEach { apk ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { input -> input.copyTo(out) }
                }
            }

            val receiver = Intent(context, InstallResultReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context,
                sessionId,
                receiver,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            session.commit(pending.intentSender)
            "已提交安装会话（${archive.apks.size} 个包），请在系统弹窗中确认。"
        }
    }
}
