package com.m3.installer.installer

import com.m3.installer.model.ArchiveInfo
import java.io.DataOutputStream

object RootInstaller {

    fun install(archive: ArchiveInfo): Result<String> {
        return runCatching {
            val process = Runtime.getRuntime().exec(arrayOf("su"))
            val output = process.inputStream.bufferedReader().readText()
            val error = process.errorStream.bufferedReader().readText()

            DataOutputStream(process.outputStream).use { os ->
                val files = archive.apks.joinToString(" ") { "\"${it.absolutePath}\"" }
                val cmd = if (archive.isMultiApk) {
                    "pm install-multiple -r --user 0 $files"
                } else {
                    "pm install -r --user 0 $files"
                }
                os.writeBytes("$cmd\n")
                os.writeBytes("exit\n")
                os.flush()
            }

            process.waitFor()
            val full = buildString {
                append(output.trim())
                if (error.isNotBlank()) {
                    if (isNotEmpty()) appendLine()
                    append(error.trim())
                }
            }

            if (process.exitValue() == 0 && full.contains("Success", ignoreCase = true)) {
                "Root 安装完成：$full"
            } else if (process.exitValue() == 0) {
                "Root 命令已执行：$full"
            } else {
                throw RuntimeException(full.ifBlank { "Root 安装失败，退出码 ${process.exitValue()}" })
            }
        }
    }
}
