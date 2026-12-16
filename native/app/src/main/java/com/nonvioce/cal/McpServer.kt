package com.nonvioce.cal

import android.util.Log
import com.nonvioce.cal.tools.McpBackend
import com.nonvioce.cal.tools.McpBindPolicy
import com.nonvioce.cal.tools.McpConcurrencyGate
import com.nonvioce.cal.tools.McpHttpResponse
import com.nonvioce.cal.tools.McpProtocol
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import java.io.IOException
import java.util.UUID

/**
 * MCP (Model Context Protocol) 服务器：NanoHTTPD 监听本地端口，JSON-RPC 2.0 over HTTP。
 *
 * 语义照 Flutter 侧 `McpServer.java`：
 *  · POST JSON-RPC 到 `/`、`/mcp`、`/mcp*`，响应带 `Mcp-Session-Id`；
 *  · OPTIONS CORS 预检；DELETE /mcp 轮换会话；GET /mcp 返回 `{"status":"ok"}`；
 *  · GET / 与 GET /health 健康检查返回 `{"status":"ok","initialized":...}`；
 *  · 请求体上限 1 MiB，Content-Length 非法/越界不抛 Runtime 异常，回 -32700；
 *  · 协议处理全部委托给纯 JVM 的 [McpProtocol]，这里只做 HTTP 映射与求值注入。
 *
 * 仅监听回环地址 127.0.0.1（[McpBindPolicy.BIND_ADDRESS]），CORS 只回显本机来源；
 * 不再对局域网暴露。服务只读 + 求值，无鉴权。
 */
class McpServer(port: Int) : NanoHTTPD(McpBindPolicy.BIND_ADDRESS, port) {

    private val protocol = McpProtocol(
        backend = object : McpBackend {
            override fun evaluate(expression: String): String =
                SymjaEngine.evaluateSync(expression, EVAL_TIMEOUT_MS)

            override fun plot(expression: String): String =
                SymjaEngine.plotSync(expression, EVAL_TIMEOUT_MS)

            override fun variables(): String = SymjaEngine.variablesSync()
        },
        imageRenderer = { plotJson, width, height ->
            PlotImage.renderPngBase64(plotJson, width, height)
        },
        requireInitialized = true,
    )

    private val requestGate = McpConcurrencyGate()

    @Volatile
    private var sessionId: String = UUID.randomUUID().toString()

    fun isInitialized(): Boolean = protocol.isInitialized()

    override fun serve(session: IHTTPSession): Response = try {
        serveInternal(session)
    } catch (t: Throwable) {
        Log.e(TAG, "MCP 请求处理异常", t)
        val r = NanoHTTPD.newFixedLengthResponse(
            Response.Status.INTERNAL_ERROR,
            "application/json",
            "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"Internal error\"}}",
        )
        addCommonHeaders(r, session)
        r
    }

    private fun serveInternal(session: IHTTPSession): Response {
        val method = session.method.name
        val uri = session.uri

        // 准入控制：Host 必须是回环地址，存在 Origin 时必须是本机来源。
        // CORS 头只能阻止浏览器读响应，挡不住 text/plain 简单请求驱动 Symja 求值；
        // Host 校验同时防 DNS rebinding。
        val headerMap = session.headers.entries.associate { it.key.lowercase() to it.value }
        if (!McpBindPolicy.isAllowedHost(headerMap["host"])) {
            return forbiddenResponse(session, "forbidden host")
        }
        val origin = headerMap["origin"]
        if (origin != null && McpBindPolicy.corsOrigin(origin) == null) {
            return forbiddenResponse(session, "forbidden origin")
        }

        // CORS preflight
        if ("OPTIONS" == method) {
            val r = NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/json", "{}")
            addCommonHeaders(r, session)
            return r
        }

        // MCP Streamable HTTP: POST JSON-RPC
        if ("POST" == method && ("/" == uri || "/mcp" == uri || uri.startsWith("/mcp"))) {
            val contentType = headerMap["content-type"].orEmpty()
            if (contentType.isNotEmpty() &&
                !contentType.startsWith("application/json", ignoreCase = true)
            ) {
                val r = NanoHTTPD.newFixedLengthResponse(
                    Response.Status.UNSUPPORTED_MEDIA_TYPE,
                    "application/json",
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,\"message\":\"Content-Type must be application/json\"}}",
                )
                addCommonHeaders(r, session)
                return r
            }
            val body = try {
                readBody(session)
            } catch (e: IOException) {
                Log.w(TAG, "读取请求体失败", e)
                null
            }
            if (!requestGate.tryEnter()) {
                val busy = NanoHTTPD.newFixedLengthResponse(
                    Response.Status.INTERNAL_ERROR,
                    "application/json",
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"Server busy\"}}",
                )
                addCommonHeaders(busy, session)
                return busy
            }
            val response = try {
                protocol.handle(body)
            } finally {
                requestGate.exit()
            }
            val r = toResponse(response)
            addCommonHeaders(r, session)
            r.addHeader("Mcp-Session-Id", sessionId)
            return r
        }

        // DELETE /mcp terminates session
        if ("DELETE" == method && "/mcp" == uri) {
            sessionId = UUID.randomUUID().toString()
            val r = NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/json", "{}")
            addCommonHeaders(r, session)
            return r
        }

        // GET /mcp — Streamable HTTP server check
        if ("GET" == method && "/mcp" == uri) {
            val r = NanoHTTPD.newFixedLengthResponse(
                Response.Status.OK,
                "application/json",
                "{\"status\":\"ok\"}",
            )
            addCommonHeaders(r, session)
            return r
        }

        // GET / 与 /health 健康检查（/ 带上 initialized，等价 Flutter 的 /health）
        if ("GET" == method && ("/" == uri || "/health" == uri)) {
            val r = NanoHTTPD.newFixedLengthResponse(
                Response.Status.OK,
                "application/json",
                protocol.healthJson(),
            )
            addCommonHeaders(r, session)
            return r
        }

        val notFound = NanoHTTPD.newFixedLengthResponse(
            Response.Status.NOT_FOUND,
            "application/json",
            "{\"error\":\"not found\"}",
        )
        addCommonHeaders(notFound, session)
        return notFound
    }

    private fun forbiddenResponse(session: IHTTPSession, message: String): Response {
        val r = NanoHTTPD.newFixedLengthResponse(
            Response.Status.FORBIDDEN,
            "application/json",
            "{\"error\":\"$message\"}",
        )
        addCommonHeaders(r, session)
        return r
    }

    private fun addCommonHeaders(r: Response, session: IHTTPSession) {
        val origin = session.headers.entries
            .firstOrNull { it.key.equals("origin", ignoreCase = true) }
            ?.value
        McpBindPolicy.corsOrigin(origin)?.let {
            r.addHeader("Access-Control-Allow-Origin", it)
            r.addHeader("Vary", "Origin")
        }
        r.addHeader("Access-Control-Allow-Methods", "POST, GET, DELETE, OPTIONS")
        r.addHeader("Access-Control-Allow-Headers", "Content-Type, Accept, Mcp-Session-Id")
        r.addHeader("Access-Control-Expose-Headers", "Mcp-Session-Id")
    }

    private fun toResponse(res: McpHttpResponse): Response {
        val status = when (res.status) {
            200 -> Response.Status.OK
            204 -> Response.Status.NO_CONTENT
            400 -> Response.Status.BAD_REQUEST
            404 -> Response.Status.NOT_FOUND
            else -> Response.Status.INTERNAL_ERROR
        }
        return NanoHTTPD.newFixedLengthResponse(status, "application/json", res.body ?: "")
    }

    /**
     * 读 POST 请求体。Content-Length 客户端可控：非数字、负数、超过 1 MiB 一律返回
     * null（上层回 -32700），不把 NumberFormatException / OOM 漏到 NanoHTTPD 线程外。
     */
    private fun readBody(session: IHTTPSession): String? {
        val contentLength = session.headers["content-length"] ?: return null
        val len = try {
            contentLength.trim().toInt()
        } catch (e: NumberFormatException) {
            Log.w(TAG, "Content-Length 不是合法整数: $contentLength")
            return null
        }
        if (len <= 0 || len > MAX_BODY_BYTES) {
            Log.w(TAG, "Content-Length 超出允许范围 (1..$MAX_BODY_BYTES): $len")
            return null
        }

        val buf = ByteArray(len)
        var total = 0
        while (total < len) {
            val r = session.inputStream.read(buf, total, len - total)
            if (r == -1) break
            total += r
        }
        if (total < len) return null
        return String(buf, 0, total, Charsets.UTF_8)
    }

    /** 停服：重置初始化状态并关闭监听套接字（释放端口）。 */
    fun stopServer() {
        protocol.resetInitialized()
        stop()
    }

    companion object {
        private const val TAG = "McpServer"
        private const val EVAL_TIMEOUT_MS = 15_000L
        private const val MAX_BODY_BYTES = 1024 * 1024
    }
}
