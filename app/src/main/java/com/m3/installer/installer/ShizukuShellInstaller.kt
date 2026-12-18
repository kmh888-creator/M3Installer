package com.m3.installer.installer

import android.os.ParcelFileDescriptor
import com.m3.installer.model.ArchiveInfo
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/**
 * 通过 Shizuku 以 shell 权限执行 pm 命令做覆盖（含降级）安装。
 *
 * - 单包：pm install -d -r --user 0 <apk>
 * - 多分包：pm install-multiple -d -r --user 0 <apk...>
 *
 * `-d` 允许版本号更低的包覆盖已安装应用；系统应用（如设置）在签名一致时
 * 可被旧版本覆盖，覆盖结果属于用户更新，不会改动系统分区。
 */
object ShizukuShellInstaller {

    fun installDowngrade(archive: ArchiveInfo): Result<String> = runCatching {
        if (!ShizukuManager.isAlive()) error("Shizuku 未运行，请先启动服务")
        if (!ShizukuManager.hasPermission()) error("尚未获得 Shizuku 授权")

        val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
        val multi = archive.isMultiApk

        val cmd = buildList {
            add("pm")
            add(if (multi) "install-multiple" else "install")
            add("-d")
            add("-r")
            add("--user")
            add("0")
            addAll(archive.apks.map { it.absolutePath })
        }

        val remote = service.newProcess(cmd.toTypedArray(), null, null)

        val out = remote.inputStream?.use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        } ?: ""
        val err = remote.errorStream?.use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        } ?: ""
        val code = remote.waitFor()

        remote.destroy()

        val full = buildString {
            append(out.trim())
            if (err.trim().isNotBlank()) {
                if (isNotEmpty()) appendLine()
                append(err.trim())
            }
        }

        when {
            code == 0 && full.contains("Success", ignoreCase = true) ->
                "降级安装完成：$full"

            code == 0 -> "命令已执行：$full"

            else -> throw RuntimeException(full.ifBlank { "退出码 $code" })
        }
    }
}
