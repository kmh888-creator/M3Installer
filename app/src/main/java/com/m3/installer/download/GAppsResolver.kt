package com.m3.installer.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

data class GAppsPackage(
    val url: String,
    val fileName: String,
    val tag: String,
    val sourcePage: String
)

/**
 * 从 MindTheGapps 官方 GitHub Release 解析指定 Android 版本 / ABI 的最新 ZIP。
 *
 * 不使用一个固定包覆盖所有系统：Release 仓库按 Android 大版本和 ABI 分开，
 * 例如 14.0.0-arm64、13.0.0-x86_64。这里先取 latest tag，再读取 Release 资产列表。
 */
object GAppsResolver {

    private const val UA = "M3Installer"

    suspend fun resolve(variant: GAppsCatalog.Variant): Result<GAppsPackage> =
        withContext(Dispatchers.IO) {
            runCatching {
                val latestPage = "https://github.com/MindTheGapps/${variant.repo}/releases/latest"
                val finalUrl = followRedirects(latestPage)
                    ?: error("无法连接 GApps Release 页面")
                val tag = Regex("/releases/tag/([^/?#]+)")
                    .find(finalUrl)
                    ?.groupValues?.get(1)
                    ?.let { URLDecoder.decode(it, "UTF-8") }
                    ?: error("未找到 Android ${variant.androidLabel} ${variant.arch} 的 Release")

                val assetsHtml = httpGet(
                    "https://github.com/MindTheGapps/${variant.repo}/releases/expanded_assets/$tag"
                ) ?: error("无法读取 Release 资产列表")

                val downloadPath = Regex(
                    """href=\"([^\"]*?/releases/download/[^\"]+\.zip)""",
                    RegexOption.IGNORE_CASE
                ).findAll(assetsHtml)
                    .map { it.groupValues[1] }
                    .map { it.replace("&amp;", "&") }
                    .filter { !it.contains("/archive/refs/tags/", ignoreCase = true) }
                    .filter {
                        val name = it.substringAfterLast('/')
                        name.contains("-${variant.arch}-", ignoreCase = true) &&
                            !name.contains("-ATV-", ignoreCase = true)
                    }
                    .firstOrNull()
                    ?: error("该 Release 中没有匹配 ${variant.archLabel} 的标准 ZIP")

                val url = "https://github.com$downloadPath"
                val fileName = downloadPath.substringAfterLast('/')
                    .let { URLDecoder.decode(it, "UTF-8") }

                GAppsPackage(
                    url = url,
                    fileName = fileName,
                    tag = tag,
                    sourcePage = "https://github.com/MindTheGapps/${variant.repo}/releases/tag/$tag"
                )
            }
        }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun followRedirects(startUrl: String): String? {
        var current = URL(startUrl)
        repeat(6) {
            var conn: HttpURLConnection? = null
            try {
                conn = (current.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA)
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                when {
                    code in 300..399 && !location.isNullOrBlank() -> {
                        current = URL(current, location)
                    }

                    code in 200..299 -> return current.toString()
                    else -> return null
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return current.toString()
    }
}
