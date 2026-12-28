package com.nonvioce.cal.mcpplugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.plugin.PluginTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.Socket

/** 批次 87：MCP 服务器插件入口、协议层、HTTP 层与 manifest 契约。 */
class McpPluginTest {

    private class FakeHost(
        private val evaluator: (String) -> String = { "ok:$it" },
        private val eInk: Boolean = false,
    ) : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("JVM 单测不访问 Android Context")

        val pages = mutableListOf<Triple<String, String, String>>()
        val commands = mutableListOf<Pair<String, String>>()
        val themes = mutableListOf<PluginTheme>()
        val evaluated = mutableListOf<String>()

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(Triple(id, name, description))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
            commands.add(name to help)
        }

        override fun evaluate(expr: String): String {
            evaluated.add(expr)
            return evaluator(expr)
        }

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("MCP 插件不创建公式 View")

        override fun approxDigits(): Int = 10

        override fun isEInk(): Boolean = eInk

        override fun registerTheme(theme: PluginTheme) {
            themes.add(theme)
        }
    }

    private fun api(
        host: FakeHost = FakeHost(),
        token: String = "test-token",
        onStop: () -> Unit = {},
    ): McpApi = McpApi(host, token, onStop)

    private fun post(api: McpApi, body: String, path: String = "/mcp", headers: Map<String, String> = emptyMap()): HttpResponse =
        api.handle(HttpRequest("POST", path, headers, body.toByteArray(Charsets.UTF_8)))

    private fun rpc(api: McpApi, json: String): JSONObject {
        val resp = post(api, json)
        assertEquals(200, resp.status)
        return JSONObject(String(resp.body, Charsets.UTF_8))
    }

    private fun call(api: McpApi, id: Int, method: String, params: JSONObject): JSONObject =
        rpc(api, JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString())

    private fun toolCall(api: McpApi, name: String, args: JSONObject): JSONObject {
        val params = JSONObject().put("name", name).put("arguments", args)
        val obj = call(api, 1, "tools/call", params)
        assertFalse("tools/call 不应返回协议错误：$obj", obj.has("error"))
        return obj.getJSONObject("result")
    }

    private fun toolText(result: JSONObject): String =
        result.getJSONArray("content").getJSONObject(0).getString("text")

    // ---------------------------------------------------------------- 插件入口与清单

    @Test
    fun registersToolPageAndConsoleCommand() {
        val host = FakeHost()
        McpServerPlugin().onCreate(host)
        assertEquals(1, host.pages.size)
        val (id, name, desc) = host.pages.single()
        assertEquals("mcp-server", id)
        assertEquals("MCP 服务器", name)
        assertTrue(desc.isNotBlank())
        assertEquals(1, host.commands.size)
        assertEquals("mcp", host.commands.single().first)
        assertTrue(host.commands.single().second.isNotBlank())
        assertTrue("不注册主题", host.themes.isEmpty())
        assertTrue("注册阶段不求值", host.evaluated.isEmpty())
        assertEquals(McpServerPlugin.TOOL_PAGE_ID, id)
    }

    @Test
    fun manifestMatchesPluginEntryAndApiVersion() {
        val manifest = File("src/main/assets/manifest.json").readText(Charsets.UTF_8)
        assertTrue(manifest.contains("\"id\": \"mcp-server\""))
        assertTrue(manifest.contains("\"name\": \"MCP 服务器\""))
        assertTrue(manifest.contains("\"version\": \"1.0.0\""))
        assertTrue(manifest.contains("\"apiVersion\": 3"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.1.0\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.mcpplugin.McpServerPlugin\""))
        assertTrue(manifest.contains("\"description\""))
        assertFalse(manifest.contains("\"entry\": \"com.nonvioce.cal\""))
        assertTrue(
            "插件打包版本号与 manifest 同步",
            File("build.gradle.kts").readText(Charsets.UTF_8).contains("val pluginVersion = \"1.0.0\""),
        )
    }

    // ---------------------------------------------------------------- JSON-RPC / MCP 协议

    @Test
    fun initializeNegotiatesProtocolVersionAndCapabilities() {
        val api = api()
        val modern = JSONObject().put("protocolVersion", "2025-06-18")
        val r = call(api, 1, "initialize", modern).getJSONObject("result")
        assertEquals("2025-06-18", r.getString("protocolVersion"))
        assertEquals(McpApi.SERVER_NAME, r.getJSONObject("serverInfo").getString("name"))
        assertEquals(McpApi.SERVER_VERSION, r.getJSONObject("serverInfo").getString("version"))
        assertTrue(r.getJSONObject("capabilities").has("tools"))
        assertTrue(r.getJSONObject("capabilities").has("resources"))
        assertTrue(r.getString("instructions").contains("Giac"))

        val old = JSONObject().put("protocolVersion", "2024-11-05")
        assertEquals("2024-11-05", call(api, 2, "initialize", old).getJSONObject("result").getString("protocolVersion"))

        val unknown = JSONObject().put("protocolVersion", "2099-01-01")
        assertEquals(
            McpApi.DEFAULT_PROTOCOL_VERSION,
            call(api, 3, "initialize", unknown).getJSONObject("result").getString("protocolVersion"),
        )
    }

    @Test
    fun notificationsReturn202AndPingReturnsEmptyResult() {
        val api = api()
        val note = JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized").toString()
        val resp = post(api, note)
        assertEquals(202, resp.status)
        assertEquals(0, resp.body.size)
        val health = api.handle(HttpRequest("GET", "/health", emptyMap(), ByteArray(0)))
        assertEquals(200, health.status)
        val healthJson = JSONObject(String(health.body, Charsets.UTF_8))
        assertTrue(healthJson.getBoolean("initialized"))
        assertEquals("test-token", healthJson.getString("instance"))

        val pong = rpc(api, JSONObject().put("jsonrpc", "2.0").put("id", 9).put("method", "ping").toString())
        assertEquals("2.0", pong.getString("jsonrpc"))
        assertEquals(9, pong.getInt("id"))
        assertTrue(pong.getJSONObject("result").length() == 0)
    }

    @Test
    fun toolsListExposesSixReadOnlyToolsWithSchemas() {
        val tools = call(api(), 1, "tools/list", JSONObject()).getJSONObject("result").getJSONArray("tools")
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }
        assertEquals(McpApi.TOOL_NAMES, names)
        assertEquals(6, names.size)
        for (i in 0 until tools.length()) {
            val t = tools.getJSONObject(i)
            assertTrue(t.getString("description").isNotBlank())
            val schema = t.getJSONObject("inputSchema")
            assertEquals("object", schema.getString("type"))
            assertTrue(schema.getJSONObject("properties").length() > 0)
            assertTrue(schema.getJSONArray("required").length() > 0)
        }
        val byName = (0 until tools.length()).associate { tools.getJSONObject(it).getString("name") to tools.getJSONObject(it) }
        val evalReq = byName.getValue("evaluate").getJSONObject("inputSchema").getJSONArray("required")
        assertEquals("expression", evalReq.getString(0))
        val numericProps = byName.getValue("numeric").getJSONObject("inputSchema").getJSONObject("properties")
        assertEquals("integer", numericProps.getJSONObject("precision").getString("type"))
    }

    @Test
    fun toolCallsBuildGiacCommands() {
        val host = FakeHost { expr -> "R[$expr]" }
        val api = api(host)

        val eval = toolCall(api, "evaluate", JSONObject().put("expression", "x^2+1"))
        assertEquals("R[x^2+1]", toolText(eval))
        assertFalse(eval.optBoolean("isError", false))

        val diff = toolCall(api, "differentiate", JSONObject().put("expression", "x^3").put("variable", "x"))
        assertEquals("R[diff(x^3, x)]", toolText(diff))

        val indef = toolCall(api, "integrate", JSONObject().put("expression", "x^2").put("variable", "x"))
        assertEquals("R[integrate(x^2, x)]", toolText(indef))

        val def = toolCall(
            api,
            "integrate",
            JSONObject().put("expression", "x^2").put("variable", "x").put("lower", "0").put("upper", "1"),
        )
        assertEquals("R[integrate(x^2, x, 0, 1)]", toolText(def))

        val half = toolCall(
            api,
            "integrate",
            JSONObject().put("expression", "x^2").put("variable", "x").put("lower", "0"),
        )
        assertEquals("只给下界按不定积分处理", "R[integrate(x^2, x)]", toolText(half))

        val solve = toolCall(api, "solve", JSONObject().put("equation", "x^2-5*x+6=0").put("variable", "x"))
        assertEquals("R[solve(x^2-5*x+6=0, x)]", toolText(solve))

        val simplify = toolCall(api, "simplify", JSONObject().put("expression", "sin(x)^2+cos(x)^2"))
        assertEquals("R[simplify(sin(x)^2+cos(x)^2)]", toolText(simplify))

        val numeric = toolCall(api, "numeric", JSONObject().put("expression", "pi"))
        assertEquals("默认 16 位", "R[evalf(pi, 16)]", toolText(numeric))

        val precise = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 30))
        assertEquals("R[evalf(pi, 30)]", toolText(precise))

        val clamped = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 9999))
        assertEquals("精度上限 100", "R[evalf(pi, 100)]", toolText(clamped))

        val clampedLow = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 0))
        assertEquals("精度下限 1", "R[evalf(pi, 1)]", toolText(clampedLow))
    }

    @Test
    fun evaluateErrorsSurfaceAsToolIsError() {
        val host = FakeHost { expr -> if (expr == "bad") "Error: division by zero" else "1" }
        val api = api(host)
        val bad = toolCall(api, "evaluate", JSONObject().put("expression", "bad"))
        assertTrue(bad.getBoolean("isError"))
        assertEquals("Error: division by zero", toolText(bad))

        val ok = toolCall(api, "evaluate", JSONObject().put("expression", "1+1"))
        assertFalse(ok.has("isError"))
        assertEquals("1", toolText(ok))
    }

    @Test
    fun evaluateHistoryIsRecordedAndReadableAsResource() {
        val api = api(FakeHost { expr -> "R[$expr]" })
        toolCall(api, "evaluate", JSONObject().put("expression", "x^2+1"))
        val resources = call(api, 1, "resources/list", JSONObject()).getJSONObject("result").getJSONArray("resources")
        assertEquals(1, resources.length())
        assertEquals("history://recent", resources.getJSONObject(0).getString("uri"))
        assertEquals("application/json", resources.getJSONObject(0).getString("mimeType"))

        val read = call(api, 2, "resources/read", JSONObject().put("uri", "history://recent"))
            .getJSONObject("result").getJSONArray("contents").getJSONObject(0)
        assertEquals("history://recent", read.getString("uri"))
        val entries = JSONArray(read.getString("text"))
        assertEquals(1, entries.length())
        assertEquals("x^2+1 → R[x^2+1]", entries.getString(0))
    }

    @Test
    fun invalidRequestsMapToJsonRpcErrors() {
        val api = api()

        val unknownMethod = call(api, 5, "tools/unknown", JSONObject())
        assertEquals(-32601, unknownMethod.getJSONObject("error").getInt("code"))
        assertEquals(5, unknownMethod.getInt("id"))

        val unknownTool = rpc(
            api,
            JSONObject()
                .put("jsonrpc", "2.0").put("id", 6)
                .put("method", "tools/call")
                .put("params", JSONObject().put("name", "nope").put("arguments", JSONObject()))
                .toString(),
        )
        assertEquals(-32602, unknownTool.getJSONObject("error").getInt("code"))
        assertTrue(unknownTool.getJSONObject("error").getString("message").contains("Unknown tool"))

        val missingArg = rpc(
            api,
            JSONObject()
                .put("jsonrpc", "2.0").put("id", 7)
                .put("method", "tools/call")
                .put("params", JSONObject().put("name", "evaluate").put("arguments", JSONObject()))
                .toString(),
        )
        assertEquals(-32602, missingArg.getJSONObject("error").getInt("code"))
        assertTrue(missingArg.getJSONObject("error").getString("message").contains("expression"))

        val badJson = post(api, "{not json")
        assertEquals(400, badJson.status)
        val badJsonObj = JSONObject(String(badJson.body, Charsets.UTF_8))
        assertEquals(-32700, badJsonObj.getJSONObject("error").getInt("code"))
        assertTrue(badJsonObj.isNull("id"))

        val badVersion = post(api, JSONObject().put("jsonrpc", "1.0").put("id", 1).put("method", "ping").toString())
        assertEquals(400, badVersion.status)
        assertEquals(-32600, JSONObject(String(badVersion.body, Charsets.UTF_8)).getJSONObject("error").getInt("code"))

        val unknownResource = call(api, 8, "resources/read", JSONObject().put("uri", "variables://current"))
        assertEquals(-32602, unknownResource.getJSONObject("error").getInt("code"))
    }

    @Test
    fun batchRequestsReturnArrayAndMixedNotificationsAreSkipped() {
        val api = api()
        val batch = JSONArray()
            .put(JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "ping"))
            .put(JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized"))
            .put(JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list"))
        val resp = post(api, batch.toString())
        assertEquals(200, resp.status)
        val arr = JSONArray(String(resp.body, Charsets.UTF_8))
        assertEquals(2, arr.length())
        assertEquals(1, arr.getJSONObject(0).getInt("id"))
        assertEquals(2, arr.getJSONObject(1).getInt("id"))

        val onlyNotification = JSONArray()
            .put(JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized"))
        val accepted = post(api, onlyNotification.toString())
        assertEquals(202, accepted.status)

        val empty = post(api, "[]")
        assertEquals(400, empty.status)
        assertEquals(-32600, JSONObject(String(empty.body, Charsets.UTF_8)).getJSONObject("error").getInt("code"))
    }

    @Test
    fun httpRoutesCorsAndControlEndpoint() {
        val api = api(token = "secret-token")
        val options = api.handle(HttpRequest("OPTIONS", "/mcp", emptyMap(), ByteArray(0)))
        assertEquals(200, options.status)
        assertTrue(options.extraHeaders.any { it.first == "Access-Control-Allow-Origin" && it.second == "*" })
        assertTrue(options.extraHeaders.any { it.first == "Access-Control-Allow-Headers" })

        val postResp = post(
            api,
            JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "ping").toString(),
        )
        assertTrue("POST 响应带会话 id", postResp.extraHeaders.any { it.first == "Mcp-Session-Id" && it.second.isNotBlank() })

        val get = api.handle(HttpRequest("GET", "/mcp", emptyMap(), ByteArray(0)))
        assertEquals(200, get.status)
        assertEquals("{\"status\":\"ok\"}", String(get.body, Charsets.UTF_8))

        val del = api.handle(HttpRequest("DELETE", "/mcp", emptyMap(), ByteArray(0)))
        assertEquals(200, del.status)

        val missing = api.handle(HttpRequest("GET", "/nope", emptyMap(), ByteArray(0)))
        assertEquals(404, missing.status)

        val put = api.handle(HttpRequest("PUT", "/mcp", emptyMap(), ByteArray(0)))
        assertEquals(405, put.status)

        var stopped = false
        val controlApi = api(token = "secret-token", onStop = { stopped = true })
        val forbidden = post(controlApi, "", path = "/__control/stop", headers = mapOf("x-mcp-control-token" to "wrong"))
        assertEquals(403, forbidden.status)
        assertFalse(stopped)

        val okStop = post(controlApi, "", path = "/__control/stop", headers = mapOf("x-mcp-control-token" to "secret-token"))
        assertEquals(200, okStop.status)
        assertNotNull("控制停止回调挂在 afterSend 上", okStop.afterSend)
        okStop.afterSend?.invoke()
        assertTrue(stopped)
    }

    // ---------------------------------------------------------------- HTTP 解析与传输

    @Test
    fun parserReadsRequestLineHeadersAndBody() {
        val raw = "POST /mcp?x=1 HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"id\":1234}"
        val req = HttpParser.readRequest(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)))
        assertNotNull(req)
        req!!
        assertEquals("POST", req.method)
        assertEquals("/mcp", req.path)
        assertEquals("application/json", req.headers["content-type"])
        assertEquals("{\"id\":1234}", req.bodyText)
    }

    @Test
    fun parserRejectsOversizedBodyAndChunkedEncoding() {
        val huge = "POST /mcp HTTP/1.1\r\nContent-Length: ${HttpParser.MAX_BODY_BYTES + 1}\r\n\r\n"
        val err1 = runCatching {
            HttpParser.readRequest(ByteArrayInputStream(huge.toByteArray(Charsets.UTF_8)))
        }.exceptionOrNull()
        assertTrue(err1 is HttpParser.BadRequest)
        assertEquals(413, (err1 as HttpParser.BadRequest).status)

        val chunked = "POST /mcp HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"
        val err2 = runCatching {
            HttpParser.readRequest(ByteArrayInputStream(chunked.toByteArray(Charsets.UTF_8)))
        }.exceptionOrNull()
        assertTrue(err2 is HttpParser.BadRequest)
        assertEquals(411, (err2 as HttpParser.BadRequest).status)

        val badLen = "POST /mcp HTTP/1.1\r\nContent-Length: abc\r\n\r\n"
        val err3 = runCatching {
            HttpParser.readRequest(ByteArrayInputStream(badLen.toByteArray(Charsets.UTF_8)))
        }.exceptionOrNull()
        assertTrue(err3 is HttpParser.BadRequest)
        assertEquals(400, (err3 as HttpParser.BadRequest).status)

        assertNull("空连接返回 null", HttpParser.readRequest(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun httpServerServesInitializeAndHealthEndToEnd() {
        val host = FakeHost { expr -> if (expr == "x+1") "x+1" else "R[$expr]" }
        val api = api(host, token = "e2e-token")
        val port = java.net.ServerSocket(0).use { it.localPort }
        val server = McpHttpServer(port, api)
        server.start()
        try {
            val initBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 1).put("method", "initialize")
                .put("params", JSONObject().put("protocolVersion", "2025-03-26"))
                .toString()
            val initRaw = rawPost(port, "/mcp", initBody)
            assertTrue(initRaw.startsWith("HTTP/1.1 200 OK"))
            assertTrue(initRaw.contains("Mcp-Session-Id:"))
            val initJson = JSONObject(bodyOf(initRaw))
            assertEquals(1, initJson.getInt("id"))
            assertEquals("cal-mcp", initJson.getJSONObject("result").getJSONObject("serverInfo").getString("name"))

            val callBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 2).put("method", "tools/call")
                .put("params", JSONObject().put("name", "evaluate").put("arguments", JSONObject().put("expression", "x+1")))
                .toString()
            val callJson = JSONObject(bodyOf(rawPost(port, "/mcp", callBody)))
            assertEquals("x+1", callJson.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))

            val healthRaw = rawGet(port, "/health")
            assertTrue(healthRaw.startsWith("HTTP/1.1 200 OK"))
            val healthJson = JSONObject(bodyOf(healthRaw))
            assertEquals("e2e-token", healthJson.getString("instance"))

            val healthApi = JSONObject(bodyOf(rawGet(port, "/mcp")))
            assertEquals("ok", healthApi.getString("status"))

            val badRaw = rawPost(port, "/mcp", "{bad")
            assertTrue(badRaw.startsWith("HTTP/1.1 400 Bad Request"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun httpServerReportsBindFailureForBusyPort() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        val first = McpHttpServer(port, api())
        first.start()
        try {
            val second = McpHttpServer(port, api())
            val err = runCatching { second.start() }.exceptionOrNull()
            assertNotNull("同端口二次绑定应失败", err)
            second.stop()
        } finally {
            first.stop()
        }
    }

    private fun rawRequest(port: Int, request: String): String {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            out.write(request.toByteArray(Charsets.UTF_8))
            out.flush()
            val input = socket.getInputStream()
            val bytes = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(2048)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                bytes.write(chunk, 0, n)
            }
            return String(bytes.toByteArray(), Charsets.UTF_8)
        }
    }

    private fun rawPost(port: Int, path: String, body: String): String {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val request = "POST $path HTTP/1.1\r\n" +
            "Host: 127.0.0.1\r\n" +
            "Content-Type: application/json\r\n" +
            "Accept: application/json, text/event-stream\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n" + body
        return rawRequest(port, request)
    }

    private fun rawGet(port: Int, path: String): String =
        rawRequest(port, "GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")

    private fun bodyOf(raw: String): String = raw.substringAfter("\r\n\r\n", "")
}
