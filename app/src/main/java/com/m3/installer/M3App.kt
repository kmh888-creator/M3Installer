package com.m3.installer

import android.app.Application
import rikka.shizuku.Shizuku

class M3App : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { Shizuku.pingBinder() }
    }
}
