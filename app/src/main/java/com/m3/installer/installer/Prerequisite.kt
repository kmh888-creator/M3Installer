package com.m3.installer.installer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 当前安装方式的前置条件是否就绪 */
sealed interface Prereq {
    data object Ok : Prereq
    data class Missing(val reason: String, val action: PrereqAction) : Prereq
}

/** 前置条件缺失时点击「开启」要执行的动作 */
enum class PrereqAction {
    /** 跳转本应用「允许安装未知应用」设置页 */
    UnknownSources,

    /** 重新探测 su，触发 Root 管理器授权弹窗 */
    RootProbe,

    /** 拉起 Shizuku 管理器 */
    OpenShizukuManager,

    /** 请求 Shizuku 授权 */
    RequestShizukuPermission
}

object PrerequisiteChecker {

    /** 系统安装：是否允许安装未知应用 */
    fun systemOk(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Root：能否拿到 uid=0 的 su 会话 */
    suspend fun rootOk(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor()
            process.exitValue() == 0 && out.contains("uid=0")
        }.getOrDefault(false)
    }

    /** Shizuku：服务是否在跑、是否已授权 */
    fun shizuku(): Prereq = when {
        !ShizukuManager.isAlive() -> Prereq.Missing(
            "Shizuku 服务未运行，请先在 Shizuku 管理器中启动服务。",
            PrereqAction.OpenShizukuManager
        )

        !ShizukuManager.hasPermission() -> Prereq.Missing(
            "尚未获得 Shizuku 授权，请在授权弹窗中允许本应用。",
            PrereqAction.RequestShizukuPermission
        )

        else -> Prereq.Ok
    }

    fun unknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )

    fun shizukuManagerLauncher(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage("moe.shizuku.manager")
}
