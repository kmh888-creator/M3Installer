package com.m3.installer.installer

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {

    private const val REQUEST_CODE = 1001

    /** 授权结果回调：授权弹窗关闭后自动让界面重新检测 */
    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                PermissionEvents.publish(if (granted) "已获得 Shizuku 授权" else "Shizuku 授权被拒绝")
            }
        }

    private var listenerRegistered = false

    /** 尽量早调用；Shizuku 服务未运行时会抛异常，吞掉即可在下次请求前重试 */
    fun ensureListener() {
        if (listenerRegistered) return
        runCatching {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            listenerRegistered = true
        }
    }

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

    /** 详细探测结果，用于「重新检测」给出可读反馈 */
    fun probe(): Probe = when {
        !isAlive() -> Probe(false, false, "Shizuku 服务未运行")
        hasPermission() -> Probe(true, true, "Shizuku 已运行且已授权")
        else -> Probe(true, false, "Shizuku 已运行，但尚未授权本应用")
    }

    fun requestPermission() {
        ensureListener()
        if (!hasPermission()) {
            runCatching { Shizuku.requestPermission(REQUEST_CODE) }
        }
    }

    data class Probe(val alive: Boolean, val granted: Boolean, val message: String)
}

/** Shizuku 授权结果的全局事件，界面订阅后自动刷新状态 */
object PermissionEvents {
    private val listeners = mutableListOf<(String) -> Unit>()
    private var last: String? = null

    fun publish(message: String) {
        last = message
        listeners.toList().forEach { it(message) }
    }

    fun current(): String? = last

    fun subscribe(listener: (String) -> Unit): () -> Unit {
        listeners += listener
        last?.let(listener)
        return { listeners -= listener }
    }
}
