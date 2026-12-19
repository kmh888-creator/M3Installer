package com.m3.installer.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * 支持 HTTP Range 的多线程下载器。
 *
 * - 线程数由下载设置控制（8~64）；
 * - 服务器不支持 Range 或文件过小时自动退化为单线程；
 * - 每个分片先写独立临时文件，全部完成后顺序拼接，避免多线程写同一文件。
 */
object MultiThreadDownloader {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private const val MIN_SEGMENT = 1L * 1024 * 1024

    suspend fun download(
        url: String,
        dest: File,
        threads: Int,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()
        val (total, rangeSupported) = probe(url)

        if (total <= 0 || !rangeSupported || threads <= 1 || total < MIN_SEGMENT * 2) {
            singleDownload(url, dest, total, onProgress)
        } else {
            multiDownload(url, dest, total, threads, onProgress)
        }
        dest
    }

    private fun probe(urlStr: String): Pair<Long, Boolean> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Range", "bytes=0-0")
            }
            val code = conn.responseCode
            when {
                code == 206 -> {
                    val contentRange = conn.getHeaderField("Content-Range").orEmpty()
                    val total = contentRange.substringAfterLast('/').toLongOrNull()
                        ?: conn.contentLengthLong.let { if (it > 1) it else -1L }
                    total to true
                }

                code == 200 -> conn.contentLengthLong to false
                else -> error("服务器返回 HTTP $code")
            }
        } finally {
            conn?.disconnect()
        }
    }

    private fun singleDownload(
        urlStr: String,
        dest: File,
        total: Long,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 60000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
            }
            if (conn.responseCode !in 200..299) error("下载失败：HTTP ${conn.responseCode}")
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        onProgress?.invoke(downloaded, total)
                    }
                }
            }
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun multiDownload(
        urlStr: String,
        dest: File,
        total: Long,
        threads: Int,
        onProgress: ((Long, Long) -> Unit)?
    ) = coroutineScope {
        val segmentCount = threads.coerceAtMost(
            ((total + MIN_SEGMENT - 1) / MIN_SEGMENT).toInt().coerceAtLeast(1)
        )
        val segmentSize = total / segmentCount
        val downloaded = java.util.concurrent.atomic.AtomicLong(0)

        val parts = (0 until segmentCount).map { i ->
            val start = i * segmentSize
            val end = if (i == segmentCount - 1) total - 1 else start + segmentSize - 1
            val part = File(dest.parentFile, "${dest.name}.part$i")
            async(Dispatchers.IO) {
                downloadRangeWithRetry(urlStr, part, start, end) { bytes ->
                    val now = downloaded.addAndGet(bytes)
                    onProgress?.invoke(now, total)
                }
                val expected = end - start + 1
                if (part.length() != expected) {
                    throw IllegalStateException(
                        "分片 $i 大小不正确：期望 $expected，实际 ${part.length()}"
                    )
                }
                part
            }
        }.awaitAll()

        RandomAccessFile(dest, "rw").use { raf ->
            raf.setLength(total)
            val buf = ByteArray(256 * 1024)
            parts.forEach { part ->
                part.inputStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        raf.write(buf, 0, n)
                    }
                }
                part.delete()
            }
        }
    }

    private fun downloadRangeWithRetry(
        urlStr: String,
        part: File,
        start: Long,
        end: Long,
        onBytes: (Long) -> Unit
    ) {
        repeat(3) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Range", "bytes=$start-$end")
                }
                val code = conn.responseCode
                if (code != 206) error("分片请求返回 HTTP $code")
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            onBytes(n.toLong())
                        }
                    }
                }
                return
            } catch (e: Exception) {
                part.delete()
                if (attempt == 2) throw e
            } finally {
                conn?.disconnect()
            }
        }
    }
}
