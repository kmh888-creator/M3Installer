package com.m3.installer.installer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 接收系统 PackageInstaller 会话结果。
 * 最新一条状态通过 [lastResult] 暴露给界面。
 */
class InstallResultReceiver : BroadcastReceiver() {

    companion object {
        val lastResult = MutableStateFlow<String?>(null)
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        val status = intent?.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent?.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        lastResult.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> "安装成功"
            else -> "安装失败：${msg ?: "状态码 $status"}"
        }
    }
}
