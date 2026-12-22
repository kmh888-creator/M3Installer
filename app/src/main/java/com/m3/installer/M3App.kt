package com.m3.installer

import android.app.Application
import com.m3.installer.download.DownloadSettings
import com.m3.installer.installer.ShizukuManager
import rikka.shizuku.Shizuku

class M3App : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadSettings.init(this)
        runCatching { Shizuku.pingBinder() }
        // 提前注册授权结果监听，避免授予权限后界面一直停在「未授权」
        ShizukuManager.ensureListener()
    }
}
