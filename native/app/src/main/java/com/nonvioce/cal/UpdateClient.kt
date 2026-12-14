package com.nonvioce.cal

import java.io.IOException
import java.net.HttpURLConnection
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

    data class Reply(val status: Int, val body: String)

    @Throws(IOException::class)
    fun fetchReleases(): Reply {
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
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Reply(status, body)
        } finally {
            connection.disconnect()
        }
    }
}
