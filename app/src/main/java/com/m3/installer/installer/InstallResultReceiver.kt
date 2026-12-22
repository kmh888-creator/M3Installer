package com.m3.installer.installer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 接收系统 PackageInstaller 会话结果。
 * 最新一条状态通过 [lastResult] 暴露给界面。
 *
 * 关键点：非系统应用 commit 会话后通常先收到 [PackageInstaller.STATUS_PENDING_USER_ACTION]，
 * 必须把系统下发的确认 Intent 重新 startActivity，安装弹窗才会真正出现。
 */
class InstallResultReceiver : BroadcastReceiver() {

    companion object {
        val lastResult = MutableStateFlow<String?>(null)
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val launched = runCatching { context.startActivity(confirm) }.isSuccess
                    lastResult.value = if (launched) {
                        "请在系统安装弹窗中确认安装。"
                    } else {
                        "系统需要确认安装，但确认页拉起失败，请从通知栏或系统设置继续。"
                    }
                } else {
                    lastResult.value = "系统未返回安装确认页，请重试或改用单包安装。"
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                lastResult.value = "安装成功。"
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                lastResult.value = "已取消安装。"
            }

            else -> {
                lastResult.value = "安装失败（状态码 $status）：${msg ?: "未知错误"}"
            }
        }
    }
}
