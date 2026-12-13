package com.m3.installer.installer

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {

    private const val REQUEST_CODE = 1001

    fun isAlive(): Boolean = try {
        Shizuku.pingBinder()
        true
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestPermission() {
        if (!hasPermission()) {
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }
}
