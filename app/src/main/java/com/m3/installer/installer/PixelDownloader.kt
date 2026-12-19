package com.m3.installer.installer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 把直链安装包下载到应用缓存目录 */
object PixelDownloader {

    suspend fun download(context: Context, url: String, displayName: String): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "pixel_suite")
            dir.mkdirs()
            val out = File(dir, displayName)
            val conn = (URL(url).openConnection() as HttpURLConnection)
            try {
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "M3Installer/1.5")
                conn.connect()
                conn.inputStream.use { ins ->
                    out.outputStream().use { os -> ins.copyTo(os) }
                }
                if (out.length() <= 0) error("下载文件为空")
                out
            } finally {
                conn.disconnect()
            }
        }
}
