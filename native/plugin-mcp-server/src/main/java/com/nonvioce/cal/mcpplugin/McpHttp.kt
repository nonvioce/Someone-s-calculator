package com.nonvioce.cal.mcpplugin

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一条已解析的 HTTP 请求（只实现 MCP 用到的子集：GET/POST/DELETE/OPTIONS）。
 * 纯 JVM 实现，不依赖 Android 或第三方库。
 */
class HttpRequest(
    val method: String,
    /** 仅路径部分（不含查询串）。 */
    val path: String,
    /** 头名统一小写。 */
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val bodyText: String get() = String(body, StandardCharsets.UTF_8)
}

/**
 * 一条待发送的 HTTP 响应。
 * [afterSend] 在响应字节写完并关闭连接后执行（用于 /__control/stop 这类「先回包再自停」的场景）。
 */
data class HttpResponse(
    val status: Int,
    val contentType: String = "application/json; charset=utf-8",
    val body: ByteArray = ByteArray(0),
    val extraHeaders: List<Pair<String, String>> = emptyList(),
    val afterSend: (() -> Unit)? = null,
) {
    companion object {
        fun json(
            status: Int,
            body: String,
            extraHeaders: List<Pair<String, String>> = emptyList(),
            afterSend: (() -> Unit)? = null,
        ): HttpResponse = HttpResponse(
            status = status,
            contentType = "application/json; charset=utf-8",
            body = body.toByteArray(StandardCharsets.UTF_8),
            extraHeaders = extraHeaders,
            afterSend = afterSend,
        )

        fun empty(status: Int, extraHeaders: List<Pair<String, String>> = emptyList()): HttpResponse =
            HttpResponse(status = status, body = ByteArray(0), extraHeaders = extraHeaders)
    }
}

/** 路由与 JSON-RPC 处理入口。 */
interface HttpHandler {
    fun handle(request: HttpRequest): HttpResponse
}

/** 最小化 HTTP/1.1 解析器：只支持 Content-Length 请求体，单请求上限 1 MiB。 */
internal object HttpParser {
    const val MAX_BODY_BYTES = 1024 * 1024
    private const val MAX_LINE = 8192
    private const val MAX_HEADER_BYTES = 64 * 1024
    private const val MAX_HEADERS = 100

    class BadRequest(val status: Int, message: String) : Exception(message)

    /** 读一条请求；连接在请求行之前就关闭返回 null。 */
    fun readRequest(input: InputStream): HttpRequest? {
        val first = readLine(input) ?: return null
        if (first.isEmpty()) return null
        val parts = first.split(' ', limit = 3)
        if (parts.size < 3) throw BadRequest(400, "bad request line")
        val method = parts[0]
        if (method.isEmpty() || method.any { it !in 'A'..'Z' }) throw BadRequest(400, "bad method")
        val path = extractPath(parts[1])
        val headers = LinkedHashMap<String, String>()
        var headerBytes = first.length
        while (true) {
            val line = readLine(input) ?: throw BadRequest(400, "unexpected eof in headers")
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES || headers.size >= MAX_HEADERS) {
                throw BadRequest(431, "request headers too large")
            }
            val at = line.indexOf(':')
            if (at <= 0) throw BadRequest(400, "bad header line")
            val key = line.substring(0, at).trim().lowercase()
            val value = line.substring(at + 1).trim()
            if (key.isNotEmpty() && !headers.containsKey(key)) headers[key] = value
        }
        val te = headers["transfer-encoding"]
        if (te != null && te.lowercase().contains("chunked")) {
            throw BadRequest(411, "chunked transfer encoding is not supported")
        }
        val cl = headers["content-length"]
        var body = ByteArray(0)
        if (cl != null && cl.isNotBlank()) {
            val len = cl.trim().toLongOrNull() ?: throw BadRequest(400, "bad content-length")
            if (len < 0) throw BadRequest(400, "bad content-length")
            if (len > MAX_BODY_BYTES) throw BadRequest(413, "request body too large")
            if (len > 0) {
                val buf = ByteArray(len.toInt())
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n < 0) throw BadRequest(400, "unexpected eof in body")
                    read += n
                }
                body = buf
            }
        }
        return HttpRequest(method, path, headers, body)
    }

    private fun extractPath(target: String): String {
        var t = target
        val scheme = t.indexOf("://")
        if (scheme >= 0) {
            val slash = t.indexOf('/', scheme + 3)
            t = if (slash >= 0) t.substring(slash) else "/"
        }
        val q = t.indexOf('?')
        if (q >= 0) t = t.substring(0, q)
        val hash = t.indexOf('#')
        if (hash >= 0) t = t.substring(0, hash)
        return if (t.startsWith("/")) t else "/$t"
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
            if (sb.length > MAX_LINE) throw BadRequest(431, "request line too long")
        }
    }
}

/**
 * 极简 HTTP/1.1 服务器（ServerSocket + 固定 4 线程池，全部守护线程）。
 *
 * 为什么不用 NanoHTTPD：插件只能带自己模块编译进 dex 的类，第三方库要么自己重新打包
 * 要么引依赖；这里用到的 HTTP 子集很小（短连接、Content-Length、JSON 响应），自己写
 * 一份可控且零依赖。响应固定 `Connection: close`，不支持 keep-alive / chunked。
 */
class McpHttpServer(private val port: Int, private val handler: HttpHandler) {

    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var workers: ExecutorService? = null

    /** 绑定端口并开始接受连接；绑定失败抛异常（调用方给出「端口被占用」等文案）。 */
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
        } catch (t: Throwable) {
            runCatching { socket.close() }
            running.set(false)
            throw t
        }
        serverSocket = socket
        val pool = Executors.newFixedThreadPool(4, object : ThreadFactory {
            private var count = 0
            override fun newThread(r: Runnable): Thread =
                Thread(r, "mcp-http-worker-" + (++count)).apply { isDaemon = true }
        })
        workers = pool
        val thread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: Throwable) {
                    if (!running.get()) break
                    try {
                        Thread.sleep(20)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }
                try {
                    pool.execute { serveClient(client) }
                } catch (_: Throwable) {
                    runCatching { client.close() }
                }
            }
        }, "mcp-http-accept")
        thread.isDaemon = true
        acceptThread = thread
        thread.start()
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        if (!wasRunning) return
        runCatching { acceptThread?.interrupt() }
        acceptThread = null
        runCatching { workers?.shutdownNow() }
        workers = null
    }

    private fun serveClient(socket: Socket) {
        var afterSend: (() -> Unit)? = null
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val request = try {
                HttpParser.readRequest(input)
            } catch (e: HttpParser.BadRequest) {
                writeResponse(output, HttpResponse.json(e.status, "{\"error\":" + org.json.JSONObject.quote(e.message ?: "bad request") + "}"))
                return
            }
            if (request == null) return
            val response = try {
                handler.handle(request)
            } catch (_: Throwable) {
                HttpResponse.json(500, "{\"error\":\"internal error\"}")
            }
            afterSend = response.afterSend
            writeResponse(output, response)
        } catch (_: Throwable) {
            // 对端关闭 / 读超时：忽略，等下一次连接
        } finally {
            runCatching { socket.close() }
            afterSend?.let { callback -> runCatching { callback.invoke() } }
        }
    }

    private fun writeResponse(output: OutputStream, response: HttpResponse) {
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(response.status).append(' ').append(reasonPhrase(response.status)).append("\r\n")
        head.append("Content-Type: ").append(response.contentType).append("\r\n")
        head.append("Content-Length: ").append(response.body.size).append("\r\n")
        head.append("Connection: close\r\n")
        for ((name, value) in response.extraHeaders) {
            head.append(name).append(": ").append(value).append("\r\n")
        }
        head.append("\r\n")
        output.write(head.toString().toByteArray(StandardCharsets.UTF_8))
        if (response.body.isNotEmpty()) output.write(response.body)
        output.flush()
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        204 -> "No Content"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        411 -> "Length Required"
        413 -> "Payload Too Large"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "Status"
    }
}
