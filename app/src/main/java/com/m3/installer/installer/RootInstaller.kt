package com.m3.installer.installer

import com.m3.installer.model.ArchiveInfo

/**
 * Root 安装：以 uid 0 执行 pm，权限比 shell 更高，可覆盖系统应用（同签名）。
 *
 * 参数：-d 允许降级 / -r 保留数据 / -t 测试包 / -g 授予全部运行时权限
 * 失败自动加码：
 *  1. targetSdk 过低 → 追加 --bypass-low-target-sdk-block
 *  2. 强制模式 + 签名冲突 → pm uninstall --user 0 后再装（-k 保留数据）
 */
object RootInstaller {

    private data class CmdResult(val code: Int, val text: String) {
        val success: Boolean get() = code == 0 && text.contains("Success", true)
    }

    fun install(archive: ArchiveInfo): Result<String> = install(archive, forceReplace = false)

    fun install(archive: ArchiveInfo, forceReplace: Boolean): Result<String> = runCatching {
        val multi = archive.isMultiApk
        val files = archive.apks.joinToString(" ") { "\"${it.absolutePath}\"" }

        fun pm(vararg extra: String): CmdResult {
            val cmd = buildList {
                add("pm")
                add(if (multi) "install-multiple" else "install")
                add("-d")
                add("-r")
                add("-t")
                add("-g")
                add("--user")
                add("0")
                addAll(extra)
                add(files)
            }.joinToString(" ")
            return su(cmd)
        }

        var result = pm()
        val tried = mutableListOf<String>()

        if (!result.success && result.text.contains("target", true) &&
            result.text.contains("sdk", true)
        ) {
            tried += "追加 --bypass-low-target-sdk-block"
            result = pm("--bypass-low-target-sdk-block")
        }

        if (!result.success && forceReplace && archive.packageName != null &&
            (result.text.contains("signatures do not match", true) ||
                result.text.contains("UPDATE_INCOMPATIBLE", true) ||
                result.text.contains("SHARED_USER", true) ||
                result.text.contains("VERSION_DOWNGRADE", true))
        ) {
            tried += "卸载用户层后重装（${archive.packageName}）"
            su("pm uninstall --user 0 -k ${archive.packageName}")
            result = pm("--bypass-low-target-sdk-block")
        }

        val note = if (tried.isEmpty()) "" else "\n已尝试：${tried.joinToString("；")}"

        when {
            result.success -> "Root 安装完成：${result.text}$note"
            result.code == 0 -> "Root 命令已执行：${result.text}$note"
            else -> throw RuntimeException(
                result.text.ifBlank { "Root 安装失败，退出码 ${result.code}" } + note
            )
        }
    }

    private fun su(cmd: String): CmdResult {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        process.waitFor()
        val text = listOf(out.trim(), err.trim())
            .filter { it.isNotBlank() }.joinToString("\n")
        return CmdResult(process.exitValue(), text)
    }
}
