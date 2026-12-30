package com.m3.installer.download

import android.os.Build

/**
 * MindTheGapps 版本目录。
 *
 * GApps 卡刷包必须与 ROM 的 Android 大版本、设备 ABI 对应，不能所有版本共用一个包。
 * Android 12 / 12L 均使用 12.1.0 分支。
 */
object GAppsCatalog {

    const val ANDROID_12L_API = 32

    data class Variant(
        val api: Int,
        val androidLabel: String,
        val releaseVersion: String,
        val arch: String,
        val archLabel: String
    ) {
        val repo: String get() = "$releaseVersion-$arch"
        val releasePage: String
            get() = "https://github.com/MindTheGapps/$repo/releases"
    }

    fun androidLabel(api: Int): String = when (api) {
        29 -> "10"
        30 -> "11"
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        37 -> "17"
        38 -> "18"
        else -> "API $api"
    }

    fun releaseVersion(api: Int): String? = when (api) {
        29 -> "10.0.0"
        30 -> "11.0.0"
        31, 32 -> "12.1.0"
        33 -> "13.0.0"
        34 -> "14.0.0"
        35 -> "15.0.0"
        36 -> "16.0.0"
        37 -> "17.0.0"
        else -> null
    }

    fun supportedArchs(api: Int): List<String> = when (api) {
        31, 32, 33 -> listOf(ARCH_ARM64, ARCH_ARM, ARCH_X86_64)
        in 29..37 -> listOf(ARCH_ARM64, ARCH_ARM)
        else -> emptyList()
    }

    fun archLabel(arch: String): String = when (arch) {
        ARCH_ARM64 -> "ARM64（绝大多数手机）"
        ARCH_ARM -> "ARM（32 位）"
        ARCH_X86_64 -> "x86_64（模拟器/平板）"
        else -> arch
    }

    fun variant(api: Int, arch: String): Variant? {
        val version = releaseVersion(api) ?: return null
        if (arch !in supportedArchs(api)) return null
        return Variant(
            api = api,
            androidLabel = androidLabel(api),
            releaseVersion = version,
            arch = arch,
            archLabel = archLabel(arch)
        )
    }

    fun preferredArch(): String {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        return when {
            abis.any { it.equals("arm64-v8a", ignoreCase = true) } -> ARCH_ARM64
            abis.any { it.equals("x86_64", ignoreCase = true) } -> ARCH_X86_64
            abis.any {
                it.equals("armeabi-v7a", ignoreCase = true) ||
                    it.equals("armeabi", ignoreCase = true)
            } -> ARCH_ARM

            else -> ARCH_ARM64
        }
    }

    const val ARCH_ARM64 = "arm64"
    const val ARCH_ARM = "arm"
    const val ARCH_X86_64 = "x86_64"
}
