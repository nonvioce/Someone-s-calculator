package com.nonvioce.cal.mcpplugin

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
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
    /** 查询参数（已做 URL 解码；?token=... 鉴权用）。 */
    val query: Map<String, String> = emptyMap(),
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
        val (path, query) = parseTarget(parts[1])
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
        return HttpRequest(method, path, headers, body, query)
    }

    private fun parseTarget(target: String): Pair<String, Map<String, String>> {
        var t = target
        val scheme = t.indexOf("://")
        if (scheme >= 0) {
            val slash = t.indexOf('/', scheme + 3)
            t = if (slash >= 0) t.substring(slash) else "/"
        }
        var rawQuery = ""
        val q = t.indexOf('?')
        if (q >= 0) {
            rawQuery = t.substring(q + 1)
            t = t.substring(0, q)
        }
        val hash = t.indexOf('#')
        if (hash >= 0) t = t.substring(0, hash)
        val hashQ = rawQuery.indexOf('#')
        if (hashQ >= 0) rawQuery = rawQuery.substring(0, hashQ)
        val query = LinkedHashMap<String, String>()
        if (rawQuery.isNotEmpty()) {
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
                val rawValue = if (eq >= 0) pair.substring(eq + 1) else ""
                val key = decodeQueryComponent(rawKey)
                if (key.isNotEmpty() && !query.containsKey(key)) query[key] = decodeQueryComponent(rawValue)
            }
        }
        val path = if (t.startsWith("/")) t else "/$t"
        return path to query
    }

    private fun decodeQueryComponent(raw: String): String {
        if ('%' !in raw && '+' !in raw) return raw
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '+') {
                out.write(' '.code)
                i++
            } else if (c == '%' && i + 2 < raw.length) {
                val hi = Character.digit(raw[i + 1], 16)
                val lo = Character.digit(raw[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                } else {
                    out.write(c.code)
                    i++
                }
            } else {
                val bytes = c.toString().toByteArray(StandardCharsets.UTF_8)
                out.write(bytes, 0, bytes.size)
                i++
            }
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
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
 * 极简 HTTP/1.1 服务器（ServerSocket + 固定 4 线程工具池 + 独立连接读取/健康探测通道，全部守护线程）。
 *
 * 为什么不用 NanoHTTPD：插件只能带自己模块编译进 dex 的类，第三方库要么自己重新打包
 * 要么引依赖；这里用到的 HTTP 子集很小（短连接、Content-Length、JSON 响应），自己写
 * 一份可控且零依赖。响应固定 `Connection: close`，不支持 keep-alive / chunked。
 *
 * 绑定地址默认只监听回环 127.0.0.1；只有用户显式允许局域网时才传入 [WILDCARD_HOST]。
 * /health 在连接读取线程里直接响应，不进入 4 线程工具池：即使 4 个 worker 都在跑长工具
 * 调用，健康探测也不会排队超时。
 */
class McpHttpServer(
    private val port: Int,
    private val handler: HttpHandler,
    private val bindHost: String = LOOPBACK_HOST,
) {

    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var workers: ExecutorService? = null
    @Volatile private var readers: ExecutorService? = null

    /**
     * 批次 90：并发连接闸门。reader 池是无界 cached pool，每条连接在鉴权之前就要占一个线程
     * 阻塞读请求头；开启局域网后任意主机都能靠海量空连接把线程/内存耗尽。超过上限直接关连接。
     */
    private val connectionGate = Semaphore(MAX_READER_CONNECTIONS)

    /**
     * 批次 92：进入 4 线程工具池的排队上限。池本身是无界队列，排队中的请求各占一条 socket
     * 与最多 1 MiB body；只限「同时读请求」挡不住靠海量短连接把队列堆满。
     */
    private val pendingGate = Semaphore(MAX_PENDING_REQUESTS)

    /** 当前实际绑定的本地地址（未启动时为 null），供诊断 / 单测确认只绑回环。 */
    val boundAddress: InetAddress? get() = serverSocket?.inetAddress

    /** 绑定端口并开始接受连接；绑定失败抛异常（调用方给出「端口被占用」等文案）。 */
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(bindHost, port))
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
        val readerPool = Executors.newCachedThreadPool(object : ThreadFactory {
            private var count = 0
            override fun newThread(r: Runnable): Thread =
                Thread(r, "mcp-http-reader-" + (++count)).apply { isDaemon = true }
        })
        readers = readerPool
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
                if (!connectionGate.tryAcquire()) {
                    // 超过并发上限：直接关连接，不给线程，也不排队。
                    runCatching { client.close() }
                    continue
                }
                try {
                    readerPool.execute {
                        try {
                            readClient(client, pool)
                        } finally {
                            connectionGate.release()
                        }
                    }
                } catch (_: Throwable) {
                    connectionGate.release()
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
        runCatching { readers?.shutdownNow() }
        readers = null
        runCatching { workers?.shutdownNow() }
        workers = null
    }

    /** 连接读取阶段：解析请求后把 /health 就地处理，其余请求交给 4 线程工具池。 */
    private fun readClient(socket: Socket, pool: ExecutorService) {
        try {
            socket.soTimeout = HEADER_READ_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val request = try {
                HttpParser.readRequest(input)
            } catch (e: HttpParser.BadRequest) {
                writeResponse(
                    output,
                    HttpResponse.json(
                        e.status,
                        "{\"error\":" + org.json.JSONObject.quote(e.message ?: "bad request") + "}",
                    ),
                )
                runCatching { socket.close() }
                return
            }
            if (request == null) {
                runCatching { socket.close() }
                return
            }
            if (request.method == "GET" && request.path == "/health") {
                serveRequest(socket, output, request)
                return
            }
            if (!pendingGate.tryAcquire()) {
                runCatching {
                    writeResponse(output, HttpResponse.json(503, "{\"error\":\"service unavailable\"}"))
                }
                runCatching { socket.close() }
                return
            }
            try {
                pool.execute {
                    try {
                        serveRequest(socket, output, request)
                    } finally {
                        pendingGate.release()
                    }
                }
            } catch (_: Throwable) {
                pendingGate.release()
                runCatching {
                    writeResponse(output, HttpResponse.json(503, "{\"error\":\"service unavailable\"}"))
                }
                runCatching { socket.close() }
            }
        } catch (_: Throwable) {
            // 对端关闭 / 读超时：忽略，等下一次连接
            runCatching { socket.close() }
        }
    }

    private fun serveRequest(socket: Socket, output: OutputStream, request: HttpRequest) {
        var afterSend: (() -> Unit)? = null
        try {
            val response = try {
                handler.handle(request)
            } catch (_: Throwable) {
                HttpResponse.json(500, "{\"error\":\"internal error\"}")
            }
            afterSend = response.afterSend
            writeResponse(output, response)
        } catch (_: Throwable) {
            // 对端关闭 / 写失败：忽略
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
        401 -> "Unauthorized"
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

    companion object {
        /** 默认只绑回环，拒绝来自其他网卡 / 局域网的连接。 */
        /** 批次 92：进入工具池排队的请求上限（含正在执行的 4 条）。 */
        const val MAX_PENDING_REQUESTS = 64

        /** 批次 90：同时最多处理多少条连接（含尚未鉴权的空连接）。 */
        const val MAX_READER_CONNECTIONS = 32

        /** 批次 90：读请求头的超时（原 15s）；鉴权前就阻塞，缩短以降低空连接占用。 */
        const val HEADER_READ_TIMEOUT_MS = 5_000

        const val LOOPBACK_HOST = "127.0.0.1"
        /** 仅在用户显式开启「允许局域网访问」时使用。 */
        const val WILDCARD_HOST = "0.0.0.0"
    }
}
