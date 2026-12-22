package com.m3.installer.installer

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {

    private const val REQUEST_CODE = 1001

    /** 授权结果回调：授权弹窗关闭后通知界面 */
    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    PermissionEvents.publish("Shizuku 已授权")
                } else {
                    PermissionEvents.publish("Shizuku 授权被拒绝")
                }
            }
        }

    private var listenerRegistered = false

    @Volatile
    private var watching = false

    /** 尽量早调用；Shizuku 服务未运行时内部仅操作本地监听列表，不会崩 */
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
        else -> Probe(
            true,
            false,
            "Shizuku 已运行但尚未授权；若刚在弹窗点了允许仍提示，请重新点「请求授权」，" +
                "或在 Shizuku 应用内停止后重新启动服务再试。"
        )
    }

    fun requestPermission() {
        ensureListener()
        if (hasPermission()) {
            PermissionEvents.publish("Shizuku 已授权")
            return
        }
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
        startPermissionWatch()
    }

    /**
     * 授权后轮询一段时间：部分 ROM 上授权结果写入 / Binder 状态刷新有延迟，
     * 只靠一次性回调或延时 300ms 复查可能仍读到拒绝。
     */
    private fun startPermissionWatch() {
        if (watching) return
        watching = true
        Thread({
            try {
                var tries = 0
                while (tries < 60) { // 最长约 30 秒
                    Thread.sleep(500)
                    tries++
                    if (isAlive() && hasPermission()) {
                        PermissionEvents.publish("Shizuku 已授权")
                        break
                    }
                }
            } catch (_: InterruptedException) {
                // 忽略
            } finally {
                watching = false
            }
        }, "shizuku-permission-watch").apply { isDaemon = true }.start()
    }

    data class Probe(val alive: Boolean, val granted: Boolean, val message: String)
}

/** Shizuku 授权结果的全局事件，界面订阅后自动刷新状态 */
object PermissionEvents {
    private val listeners = mutableListOf<(String) -> Unit>()

    @Volatile
    private var last: String? = null

    fun publish(message: String) {
        last = message
        listeners.toList().forEach { runCatching { it(message) } }
    }

    fun current(): String? = last

    fun subscribe(listener: (String) -> Unit): () -> Unit {
        listeners += listener
        last?.let { runCatching { listener(it) } }
        return { listeners -= listener }
    }
}
