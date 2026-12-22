package com.m3.installer.installer

import android.os.ParcelFileDescriptor
import com.m3.installer.model.ArchiveInfo
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/**
 * 通过 Shizuku（shell，uid 2000）执行 pm 做强制覆盖 / 降级安装。
 *
 * 默认参数：-d（允许降级） -r（保留数据） -t（允许测试包） -g（授予全部运行时权限）
 * 失败后按错误码自动加码重试：
 *  1. targetSdk 过低被拦 → 追加 --bypass-low-target-sdk-block
 *  2. 签名不一致 / 覆盖不兼容 → （开启强制模式时）先 pm uninstall --user 0 再装
 */
object ShizukuShellInstaller {

    private data class CmdResult(val code: Int, val out: String, val err: String) {
        val text: String get() = listOf(out.trim(), err.trim())
            .filter { it.isNotBlank() }.joinToString("\n")
        val success: Boolean get() = code == 0 && text.contains("Success", true)
    }

    fun installDowngrade(
        archive: ArchiveInfo,
        forceReplace: Boolean = false
    ): Result<String> = runCatching {
        if (!ShizukuManager.isAlive()) error("Shizuku 未运行，请先启动服务")
        if (!ShizukuManager.hasPermission()) error("尚未获得 Shizuku 授权")

        val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
        val multi = archive.isMultiApk
        val files = archive.apks.map { it.absolutePath }

        fun pm(vararg extra: String): CmdResult =
            runProcess(service, installCmd(multi, files, extra.toList()))

        var result = pm()
        val tried = mutableListOf<String>()

        // 1) targetSdk 低于设备要求（Android 14+ 拦截）
        if (!result.success && result.text.contains("target", true) &&
            result.text.contains("sdk", true)
        ) {
            tried += "追加 --bypass-low-target-sdk-block"
            result = pm("--bypass-low-target-sdk-block")
        }

        // 2) 签名 / 覆盖不兼容：强制模式下卸载用户层再装
        if (!result.success && forceReplace &&
            archive.packageName != null &&
            (result.text.contains("signatures do not match", true) ||
                result.text.contains("UPDATE_INCOMPATIBLE", true) ||
                result.text.contains("SHARED_USER", true) ||
                result.text.contains("VERSION_DOWNGRADE", true))
        ) {
            tried += "卸载用户层后重装（${archive.packageName}）"
            val uninstall = runProcess(
                service,
                arrayOf("pm", "uninstall", "--user", "0", "-k", archive.packageName)
            )
            result = pm("--bypass-low-target-sdk-block")
            if (!result.success) {
                val hint = uninstall.text.ifBlank { "卸载未返回信息" }
                throw RuntimeException(
                    "强制替换失败：${result.text}\n卸载步骤：$hint\n" +
                        "系统应用若与原包签名不一致，只能等官方同签名版本，无法替换。"
                )
            }
        }

        val note = if (tried.isEmpty()) "" else "\n已尝试：${tried.joinToString("；")}"

        when {
            result.success -> "降级安装完成：${result.text}$note"
            result.code == 0 -> "命令已执行：${result.text}$note"
            else -> throw RuntimeException(
                result.text.ifBlank { "退出码 ${result.code}" } + note
            )
        }
    }

    private fun installCmd(multi: Boolean, files: List<String>, extra: List<String>): Array<String> =
        buildList {
            add("pm")
            add(if (multi) "install-multiple" else "install")
            add("-d")   // 允许降级
            add("-r")   // 覆盖安装并保留数据
            add("-t")   // 允许 test-only 包
            add("-g")   // 授予全部运行时权限
            add("--user")
            add("0")
            addAll(extra)
            addAll(files)
        }.toTypedArray()

    private fun runProcess(
        service: IShizukuService,
        cmd: Array<String>
    ): CmdResult {
        val remote = service.newProcess(cmd, null, null)
        val out = remote.inputStream?.use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        } ?: ""
        val err = remote.errorStream?.use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        } ?: ""
        val code = remote.waitFor()
        remote.destroy()
        return CmdResult(code, out, err)
    }
}
