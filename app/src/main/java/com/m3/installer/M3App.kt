package com.m3.installer

import android.app.Application
import com.m3.installer.download.DownloadSettings
import rikka.shizuku.Shizuku

class M3App : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadSettings.init(this)
        runCatching { Shizuku.pingBinder() }
    }
}
