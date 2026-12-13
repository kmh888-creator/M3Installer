package com.m3.installer.installer

import android.content.Context
import com.m3.installer.model.ArchiveInfo

enum class InstallMethod(val label: String) {
    System("系统安装"),
    Shizuku("Shizuku"),
    Root("Root")
}

object InstallController {

    fun install(context: Context, method: InstallMethod, archive: ArchiveInfo): Result<String> {
        return when (method) {
            InstallMethod.System -> SessionInstaller.install(context, archive)

            InstallMethod.Shizuku -> runCatching {
                if (!ShizukuManager.isAlive()) {
                    error("Shizuku 未运行，请先启动 Shizuku 服务")
                }
                if (!ShizukuManager.hasPermission()) {
                    ShizukuManager.requestPermission()
                    return@runCatching "已请求 Shizuku 授权，请在弹窗中允许后再次点击安装。"
                }
                SessionInstaller.install(context, archive).getOrThrow()
            }

            InstallMethod.Root -> RootInstaller.install(archive)
        }
    }
}
