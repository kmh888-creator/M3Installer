package com.m3.installer.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ResolvedDownload(
    val url: String,
    val versionName: String?,
    val fileName: String,
    val sourceName: String = "",
    val size: Long = 0L,
    val md5: String? = null,
    val sha256: String? = null
)

/**
 * 国内可直连的应用镜像源解析。
 *
 * - 应用宝：upage.html5.qq.com 的 wechat-apkinfo 接口，无需登录/签名，
 *   返回官方 CDN（imtt.dd.qq.com）直链、版本、大小与校验值。
 * - 豌豆荚：详情页解析后 302 跳转阿里 PP 助手 CDN，支持 Range 多线程。
 *
 * 两个源都严格校验返回包名，并识别「相似应用 / 已下架」页面，
 * 避免下到推荐位的其他 APK；下载完成后安装前还会再用 PackageManager 校验实际包名。
 */
object MirrorResolver {

    private const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    // 应用宝 H5 接口要求桌面浏览器 UA
    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val TENCENT_APK_INFO =
        "https://upage.html5.qq.com/wechat-apkinfo"

    suspend fun resolve(mirrorId: String, packageName: String): Result<ResolvedDownload> =
        withContext(Dispatchers.IO) {
            runCatching {
                when (mirrorId) {
                    DownloadPrefs.MIRROR_TENCENT -> resolveTencent(packageName)
                    DownloadPrefs.MIRROR_WANDOUJIA -> resolveWandoujia(packageName)
                    DownloadPrefs.MIRROR_AUTO -> resolveAuto(packageName)
                    else -> error("不支持的镜像源：$mirrorId")
                }
            }
        }

    /** 智能选择：应用宝优先，未收录/不可下载时自动转豌豆荚，错误信息合并返回。 */
    private fun resolveAuto(pkg: String): ResolvedDownload {
        val errors = mutableListOf<String>()
        runCatching { resolveTencent(pkg) }
            .onSuccess { return it }
            .onFailure { errors += "应用宝：${it.message}" }
        runCatching { resolveWandoujia(pkg) }
            .onSuccess { return it }
            .onFailure { errors += "豌豆荚：${it.message}" }
        error(errors.joinToString("\n"))
    }

    // ---------------- 应用宝 ----------------

    private fun resolveTencent(pkg: String): ResolvedDownload {
        val body = httpPostJson(
            TENCENT_APK_INFO,
            JSONObject().put("packagename", pkg).toString(),
            UA_DESKTOP
        ) ?: error("无法连接应用宝接口")

        val root = runCatching { JSONObject(body) }
            .getOrElse { error("应用宝返回解析失败") }

        if (root.optString("ret") != "0") {
            error(root.optString("err_msg").ifBlank { "应用宝接口返回失败" })
        }

        val records = root.optJSONObject("app_detail_records")
            ?: error("应用宝未收录该应用（$pkg）")
        val record = records.optJSONObject(pkg)
            ?: error("应用宝未收录该应用（$pkg）")
        val apk = record.optJSONObject("apk_all_data")
            ?: error("应用宝未提供该应用的安装包（$pkg）")

        val actualPkg = apk.optString("package_name")
        if (actualPkg.isNotBlank() && actualPkg != pkg) {
            error("应用宝返回包名不匹配：期望 $pkg，实际 $actualPkg，已阻止")
        }

        val url = apk.optString("url")
            .replace("http://", "https://")
            .trim()
        if (url.isBlank()) error("应用宝暂不提供该应用的下载")

        // online_status == "0" 表示下架/不可下载
        val appInfo = record.optJSONObject("app_info")
        if (appInfo?.optString("online_status") == "0") {
            error("应用宝已下架该应用（$pkg）")
        }

        val version = apk.optString("version_name").takeIf { it.isNotBlank() }
        val size = apk.optString("size_byte").toLongOrNull() ?: 0L
        val md5 = apk.optString("apk_md5").lowercase().takeIf { it.length == 32 }
        val sha256 = apk.optString("sha256").lowercase().takeIf { it.length == 64 }

        return ResolvedDownload(
            url = url,
            versionName = version,
            fileName = "$pkg.apk",
            sourceName = "应用宝",
            size = size,
            md5 = md5,
            sha256 = sha256
        )
    }

    // ---------------- 豌豆荚 ----------------

    private fun resolveWandoujia(pkg: String): ResolvedDownload {
        val html = httpGetString("https://www.wandoujia.com/apps/$pkg", UA_MOBILE)
            ?: error("无法连接豌豆荚")

        val title = Regex("<title>([^<]*)</title>").find(html)
            ?.groupValues?.get(1).orEmpty()

        if (html.contains("该应用已下架") || title.contains("已下架")) {
            error("豌豆荚已下架该应用（$pkg）")
        }

        val pagePkg = Regex("""data-app-pname="([^"]+)"""")
            .find(html)?.groupValues?.get(1)
        val appId = Regex("""data-app-id="(\d+)"""")
            .find(html)?.groupValues?.get(1)
        val version = Regex("""data-app-vname="([^"]*)"""")
            .find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

        if (title.contains("相似应用") || pagePkg == null || appId == null) {
            error("豌豆荚未收录 $pkg（页面为相似应用推荐或不存在）")
        }
        if (pagePkg != pkg) {
            error("豌豆荚返回包名不匹配：期望 $pkg，实际 $pagePkg，已阻止")
        }

        val downloadPage = "https://www.wandoujia.com/apps/$appId/download"
        val cdnUrl = resolveFinalUrl(downloadPage)
            ?: error("无法获取豌豆荚下载地址")

        return ResolvedDownload(
            url = cdnUrl,
            versionName = version,
            fileName = "$pkg.apk",
            sourceName = "豌豆荚"
        )
    }

    // ---------------- HTTP 基础 ----------------

    private fun httpGetString(urlStr: String, ua: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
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

    private fun httpPostJson(urlStr: String, json: String, ua: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** 手动跟随 302，拿到最终 CDN 地址（部分 CDN 对自动跟随的跨协议重定向处理不一致） */
    private fun resolveFinalUrl(startUrl: String): String? {
        var current = URL(startUrl)
        repeat(6) {
            var conn: HttpURLConnection? = null
            try {
                conn = (current.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA_MOBILE)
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
