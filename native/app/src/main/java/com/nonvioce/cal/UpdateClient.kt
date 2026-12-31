package com.nonvioce.cal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * GitHub Releases 的最小 HTTP 读取（批次 6）。
 *
 * 不引 OkHttp/Retrofit：标准库 [HttpURLConnection] 足够，包体积零增长。
 * 只在用户点「检查更新」时由 [SettingsActivity] 在后台线程调用；
 * 不在 Application / Activity 启动时调用，也不做定时检查。
 * 超时口径与 Dart `_httpGet` 一致：连接 8 秒、读取 10 秒。
 */
object UpdateClient {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024

    data class Reply(val status: Int, val body: String)

    @Throws(IOException::class)
    fun fetchReleases(): Reply {
        // 批次 99：F-Droid 版没有自更新，任何路径都不该联网查更新。
        if (BuildConfig.FDROID) throw IOException("F-Droid 版不含更新检查")
        val connection = (URL(com.nonvioce.cal.parity.UpdateCore.RELEASES_URI)
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Someone-s-calculator")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val deadline = System.nanoTime() + READ_TIMEOUT_MS * 1_000_000L
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            stream?.use { input ->
                while (true) {
                    if (System.nanoTime() > deadline) {
                        throw SocketTimeoutException("读取 GitHub 响应超时")
                    }
                    val n = input.read(buf)
                    // read 本身可能阻塞到 readTimeout；返回后再核对一次总 deadline。
                    if (System.nanoTime() > deadline) {
                        throw SocketTimeoutException("读取 GitHub 响应超时")
                    }
                    if (n < 0) break
                    if (out.size() + n > MAX_BODY_BYTES) {
                        throw IOException("GitHub 响应过大（上限 $MAX_BODY_BYTES 字节）")
                    }
                    out.write(buf, 0, n)
                }
            }
            return Reply(status, String(out.toByteArray(), Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }
}
