package com.m3.installer.installer

import android.content.Context
import android.content.Intent

/**
 * MT 管理器（bin.mt.plus）联动。
 * MT 本身没有对外暴露“选文件给我”的接口，可行的联动方式是：
 * 在 MT 里长按文件 -> 打开方式 -> 类型（外部应用）-> 本应用。
 * 因此这里只负责检测 MT 是否安装，并把用户带到 MT。
 */
object MtIntegration {

    private val PACKAGES = listOf("bin.mt.plus", "bin.mt.plus.canary")

    fun installedPackage(context: Context): String? = PACKAGES.firstOrNull { pkg ->
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    fun isInstalled(context: Context): Boolean = installedPackage(context) != null

    fun launch(context: Context): Boolean {
        val pkg = installedPackage(context) ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
