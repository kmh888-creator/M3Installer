package com.m3.installer.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ResolvedDownload(
    val url: String,
    val versionName: String?,
    val fileName: String
)

/**
 * 国内可直连的应用镜像源解析。
 *
 * 目前接入豌豆荚（wandoujia.com，下载跳转至阿里 PP 助手 CDN，支持 Range 多线程）。
 * 严格校验详情页包名并识别「相似应用 / 已下架」页面，避免下到推荐位的其他 APK；
 * 下载完成后安装前还会再用 PackageManager 校验实际包名。
 */
object MirrorResolver {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    suspend fun resolve(mirrorId: String, packageName: String): Result<ResolvedDownload> =
        withContext(Dispatchers.IO) {
            runCatching {
                when (mirrorId) {
                    DownloadPrefs.MIRROR_WANDOUJIA -> resolveWandoujia(packageName)
                    else -> error("不支持的镜像源：$mirrorId")
                }
            }
        }

    private fun resolveWandoujia(pkg: String): ResolvedDownload {
        val html = httpGetString("https://www.wandoujia.com/apps/$pkg")
            ?: error("无法连接镜像源")

        val title = Regex("<title>([^<]*)</title>").find(html)
            ?.groupValues?.get(1).orEmpty()

        if (html.contains("该应用已下架") || title.contains("已下架")) {
            error("镜像源已下架该应用（$pkg）")
        }

        val pagePkg = Regex("""data-app-pname="([^"]+)"""")
            .find(html)?.groupValues?.get(1)
        val appId = Regex("""data-app-id="(\d+)"""")
            .find(html)?.groupValues?.get(1)
        val version = Regex("""data-app-vname="([^"]*)"""")
            .find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

        if (title.contains("相似应用") || pagePkg == null || appId == null) {
            error("镜像源未收录 $pkg（页面为相似应用推荐或不存在）")
        }
        if (pagePkg != pkg) {
            error("镜像源返回包名不匹配：期望 $pkg，实际 $pagePkg，已阻止")
        }

        val downloadPage = "https://www.wandoujia.com/apps/$appId/download"
        val cdnUrl = resolveFinalUrl(downloadPage)
            ?: error("无法获取下载地址")

        return ResolvedDownload(
            url = cdnUrl,
            versionName = version,
            fileName = "$pkg.apk"
        )
    }

    private fun httpGetString(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** 手动跟随 302，拿到最终 CDN 地址 */
    private fun resolveFinalUrl(startUrl: String): String? {
        var current = URL(startUrl)
        repeat(6) {
            var conn: HttpURLConnection? = null
            try {
                conn = (current.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA)
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && !location.isNullOrBlank()) {
                    current = URL(current, location)
                    return@repeat
                }
                if (code in 200..299) return current.toString()
                return null
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return current.toString()
    }
}
