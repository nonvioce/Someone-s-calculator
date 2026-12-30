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
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 批次 87：MCP 服务器插件入口、协议层、HTTP 层与 manifest 契约。 */
class McpPluginTest {

    private class FakeHost(
        private val evaluator: (String) -> String = { "ok:$it" },
    ) : PluginHost {
        var eInk: Boolean = false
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

    private class MemoryRunStore(var port: Int, var token: String) : RunStateStore {
        var allow = false
        override fun getRunPort(): Int = port
        override fun getRunToken(): String = token
        override fun putRun(port: Int, token: String) {
            this.port = port
            this.token = token
        }

        override fun clearRunIfToken(token: String) {
            if (this.token == token) {
                port = 0
                this.token = ""
            }
        }

        override fun isAllowLan(): Boolean = allow
        override fun setAllowLan(enabled: Boolean) {
            allow = enabled
        }
    }

    private fun api(
        host: FakeHost = FakeHost(),
        token: String = "test-token",
        onStop: () -> Unit = {},
    ): McpApi = McpApi(host, token, onStop)

    private fun auth(token: String): Map<String, String> =
        mapOf("authorization" to "Bearer $token")

    private fun post(
        api: McpApi,
        body: String,
        path: String = "/mcp",
        headers: Map<String, String> = emptyMap(),
        token: String? = "test-token",
    ): HttpResponse {
        val merged = LinkedHashMap<String, String>()
        if (token != null) merged["authorization"] = "Bearer $token"
        merged.putAll(headers)
        return api.handle(HttpRequest("POST", path, merged, body.toByteArray(Charsets.UTF_8)))
    }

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

    private fun pingBody(id: Int = 1): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "ping").toString()

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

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
        assertTrue(manifest.contains("\"version\": \"1.0.2\""))
        assertTrue(manifest.contains("\"apiVersion\": 3"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.1.0\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.mcpplugin.McpServerPlugin\""))
        assertTrue(manifest.contains("\"description\""))
        assertFalse(manifest.contains("\"entry\": \"com.nonvioce.cal\""))
        assertTrue(
            "插件打包版本号与 manifest 同步",
            File("build.gradle.kts").readText(Charsets.UTF_8).contains("val pluginVersion = \"1.0.2\""),
        )
    }

    // ---------------------------------------------------------------- 鉴权与 CORS

    @Test
    fun tokenAuthRejectsMissingOrWrongTokenAndAcceptsBearerOrQuery() {
        val api = api(token = "secret-token")
        val body = pingBody()

        val noToken = api.handle(HttpRequest("POST", "/mcp", emptyMap(), body.toByteArray(Charsets.UTF_8)))
        assertEquals("无 token 必须 401", 401, noToken.status)
        assertTrue(noToken.extraHeaders.any { it.first == "WWW-Authenticate" && it.second == "Bearer" })
        assertFalse("401 响应也不能带 CORS 头", noToken.extraHeaders.any { it.first.startsWith("Access-Control-", ignoreCase = true) })

        assertEquals("错误 Bearer token 401", 401, post(api, body, token = "wrong").status)
        val basic = api.handle(
            HttpRequest("POST", "/mcp", mapOf("authorization" to "Basic secret-token"), body.toByteArray(Charsets.UTF_8)),
        )
        assertEquals("非 Bearer 方案 401", 401, basic.status)
        assertEquals("错误 ?token= 401", 401, api.handle(
            HttpRequest("POST", "/mcp", emptyMap(), body.toByteArray(Charsets.UTF_8), mapOf("token" to "nope")),
        ).status)

        val bearerOk = post(api, body, token = "secret-token")
        assertEquals("正确 Bearer token 放行", 200, bearerOk.status)
        assertFalse("响应不发 CORS 头", bearerOk.extraHeaders.any { it.first.startsWith("Access-Control-", ignoreCase = true) })
        val queryOk = api.handle(
            HttpRequest("POST", "/mcp", emptyMap(), body.toByteArray(Charsets.UTF_8), mapOf("token" to "secret-token")),
        )
        assertEquals("正确 ?token= 放行", 200, queryOk.status)

        assertEquals("GET /mcp 未鉴权 401", 401, api.handle(HttpRequest("GET", "/mcp", emptyMap(), ByteArray(0))).status)
        assertEquals("DELETE /mcp 未鉴权 401", 401, api.handle(HttpRequest("DELETE", "/mcp", emptyMap(), ByteArray(0))).status)
        assertEquals("GET /mcp 带 token 200", 200, api.handle(HttpRequest("GET", "/mcp", auth("secret-token"), ByteArray(0))).status)

        // 未配置 token 时失败关闭：任何请求都拒绝
        val unconfigured = McpApi(FakeHost(), "", {})
        assertEquals(401, unconfigured.handle(HttpRequest("POST", "/mcp", auth("anything"), body.toByteArray(Charsets.UTF_8))).status)

        // /health 不需要 token，但只返回 token 的 SHA-256 指纹，不泄露明文 token
        val health = api.handle(HttpRequest("GET", "/health", emptyMap(), ByteArray(0)))
        assertEquals(200, health.status)
        val healthJson = JSONObject(String(health.body, Charsets.UTF_8))
        assertEquals(McpApi.instanceFingerprint("secret-token"), healthJson.getString("instance"))
        assertFalse(healthJson.getString("instance").contains("secret-token"))
        assertFalse(healthJson.getString("instance").isBlank())
    }

    @Test
    fun controlStopRequiresValidTokenAndSupportsLegacyHeader() {
        var stopped = 0
        val api = api(token = "secret-token", onStop = { stopped++ })

        assertEquals(401, post(api, "", path = "/__control/stop", token = null).status)
        assertEquals(401, post(api, "", path = "/__control/stop", token = "wrong").status)
        assertEquals(401, post(
            api,
            "",
            path = "/__control/stop",
            headers = mapOf("x-mcp-control-token" to "wrong"),
            token = null,
        ).status)
        assertEquals("未通过鉴权不得触发停止回调", 0, stopped)

        val legacy = post(
            api,
            "",
            path = "/__control/stop",
            headers = mapOf("x-mcp-control-token" to "secret-token"),
            token = null,
        )
        assertEquals(200, legacy.status)
        assertNotNull("控制停止回调挂在 afterSend 上", legacy.afterSend)
        legacy.afterSend?.invoke()
        assertEquals(1, stopped)

        val bearer = post(api, "", path = "/__control/stop", token = "secret-token")
        assertEquals("Authorization: Bearer 也可停止", 200, bearer.status)

        val query = api.handle(
            HttpRequest("POST", "/__control/stop", emptyMap(), ByteArray(0), mapOf("token" to "secret-token")),
        )
        assertEquals("?token= 也可停止", 200, query.status)
    }

    @Test
    fun corsHeadersAreRemovedAndPreflightIsRejected() {
        val api = api(token = "secret-token")
        val options = api.handle(HttpRequest("OPTIONS", "/mcp", emptyMap(), ByteArray(0)))
        assertEquals("不放行 OPTIONS 预检", 405, options.status)
        assertFalse(options.extraHeaders.any { it.first.startsWith("Access-Control-", ignoreCase = true) })

        val postResp = post(api, pingBody(), token = "secret-token")
        assertEquals(200, postResp.status)
        assertTrue("POST 响应带会话 id", postResp.extraHeaders.any { it.first == "Mcp-Session-Id" && it.second.isNotBlank() })
        assertFalse("所有响应都不带 Access-Control-Allow-Origin",
            postResp.extraHeaders.any { it.first.equals("Access-Control-Allow-Origin", ignoreCase = true) })
        assertFalse(postResp.extraHeaders.any { it.first.startsWith("Access-Control-", ignoreCase = true) })

        val get = api.handle(HttpRequest("GET", "/mcp", auth("secret-token"), ByteArray(0)))
        assertEquals(200, get.status)
        assertEquals("{\"status\":\"ok\"}", String(get.body, Charsets.UTF_8))
        assertFalse(get.extraHeaders.any { it.first.startsWith("Access-Control-", ignoreCase = true) })

        val del = api.handle(HttpRequest("DELETE", "/mcp", auth("secret-token"), ByteArray(0)))
        assertEquals(200, del.status)

        val missing = api.handle(HttpRequest("GET", "/nope", emptyMap(), ByteArray(0)))
        assertEquals(404, missing.status)

        val put = api.handle(HttpRequest("PUT", "/mcp", auth("secret-token"), ByteArray(0)))
        assertEquals(405, put.status)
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
        assertEquals(McpApi.instanceFingerprint("test-token"), healthJson.getString("instance"))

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

        // 批次 92：只给一个限不再静默按不定积分算（AI 客户端容易把结果误当定积分），改为参数错误。
        // 这里不能用 toolCall：它自己断言「不应返回协议错误」。
        val halfParams = JSONObject().put("name", "integrate")
            .put("arguments", JSONObject().put("expression", "x^2").put("variable", "x").put("lower", "0"))
        val half = call(api, 1, "tools/call", halfParams)
        assertTrue("只给一个限应返回协议错误：$half", half.has("error"))
        assertEquals(-32602, half.getJSONObject("error").getInt("code"))

        // 批次 93：显式 JSON null 不能被当成字符串 "null"（Android 的 optString 对 NULL 返回 "null"）。
        val nullLower = call(
            api,
            1,
            "tools/call",
            JSONObject().put("name", "integrate")
                .put("arguments", JSONObject().put("expression", "x^2").put("variable", "x").put("lower", JSONObject.NULL)),
        )
        assertFalse("显式 null 的下界应按不定积分处理：$nullLower", nullLower.has("error"))
        assertEquals("R[integrate(x^2, x)]", toolText(nullLower.getJSONObject("result")))

        val oneNull = call(
            api,
            1,
            "tools/call",
            JSONObject().put("name", "integrate")
                .put(
                    "arguments",
                    JSONObject().put("expression", "x^2").put("variable", "x")
                        .put("lower", "0").put("upper", JSONObject.NULL),
                ),
        )
        assertTrue("一值一 null 应报参数错误：$oneNull", oneNull.has("error"))

        val solve = toolCall(api, "solve", JSONObject().put("equation", "x^2-5*x+6=0").put("variable", "x"))
        assertEquals("R[solve(x^2-5*x+6=0, x)]", toolText(solve))

        val simplify = toolCall(api, "simplify", JSONObject().put("expression", "sin(x)^2+cos(x)^2"))
        assertEquals("R[simplify(sin(x)^2+cos(x)^2)]", toolText(simplify))

        val numeric = toolCall(api, "numeric", JSONObject().put("expression", "pi"))
        assertEquals("默认 16 位", "R[evalf(pi, 16)]", toolText(numeric))

        val precise = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 30))
        assertEquals("R[evalf(pi, 30)]", toolText(precise))

        val clampedHigh = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 999))
        assertEquals("精度上限 100", "R[evalf(pi, 100)]", toolText(clampedHigh))

        val clampedLow = toolCall(api, "numeric", JSONObject().put("expression", "pi").put("precision", 0))
        assertEquals("精度下限 1", "R[evalf(pi, 1)]", toolText(clampedLow))
    }

    @Test
    fun evaluateErrorsSurfaceAsToolIsError() {
        val host = FakeHost { expr ->
            when (expr) {
                "bad" -> "Error: division by zero"
                "throw" -> throw IllegalStateException("boom")
                else -> "1"
            }
        }
        val api = api(host)
        val bad = toolCall(api, "evaluate", JSONObject().put("expression", "bad"))
        assertTrue(bad.getBoolean("isError"))
        assertEquals("Error: division by zero", toolText(bad))

        val thrown = toolCall(api, "evaluate", JSONObject().put("expression", "throw"))
        assertTrue(thrown.getBoolean("isError"))
        assertTrue(toolText(thrown).startsWith("Error:"))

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

    // ---------------------------------------------------------------- HTTP 解析与传输

    @Test
    fun parserReadsRequestLineHeadersQueryAndBody() {
        val raw = "POST /mcp?x=1&token=abc%20d HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"id\":1234}"
        val req = HttpParser.readRequest(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)))
        assertNotNull(req)
        req!!
        assertEquals("POST", req.method)
        assertEquals("/mcp", req.path)
        assertEquals("1", req.query["x"])
        assertEquals("abc d", req.query["token"])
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
    fun defaultServerBindsLoopbackOnlyAndLanModeStillRequiresToken() {
        assertEquals("默认只绑回环", McpHttpServer.LOOPBACK_HOST, McpServerRuntime.bindHostFor(false))
        assertEquals("开启局域网才绑全网卡", McpHttpServer.WILDCARD_HOST, McpServerRuntime.bindHostFor(true))
        assertEquals("127.0.0.1", McpServerRuntime.bindHostFor(false))
        assertEquals("0.0.0.0", McpServerRuntime.bindHostFor(true))

        val token = McpServerRuntime.generateToken()
        assertTrue("token 为 48 位十六进制随机串", token.matches(Regex("[0-9a-f]{48}")))
        assertTrue("每次生成的 token 不同", token != McpServerRuntime.generateToken())

        val port = freePort()
        val api = api(token = "loop-token")
        val server = McpHttpServer(port, api) // 默认 bindHost：只绑 127.0.0.1
        server.start()
        try {
            val addr = server.boundAddress
            assertNotNull(addr)
            assertTrue("默认应只绑回环地址：$addr", addr!!.isLoopbackAddress)
            assertEquals("127.0.0.1", addr.hostAddress)
            assertTrue("回环 /health 可用", rawGet(port, "/health").startsWith("HTTP/1.1 200 OK"))
            assertTrue("无 token 的简单请求被拒绝", rawPost(port, "/mcp", pingBody()).startsWith("HTTP/1.1 401"))
            assertTrue("正确 Bearer token 放行", rawPost(port, "/mcp", pingBody(), bearer = "loop-token").startsWith("HTTP/1.1 200"))
            assertTrue("正确 ?token= 放行", rawPost(port, "/mcp?token=loop-token", pingBody()).startsWith("HTTP/1.1 200"))
        } finally {
            server.stop()
        }
        assertNull("停止后释放绑定地址", server.boundAddress)

        // 局域网模式：绑 0.0.0.0，且仍强制要求 token
        val lanPort = freePort()
        val lanApi = api(token = "lan-token")
        val lanServer = McpHttpServer(lanPort, lanApi, McpServerRuntime.bindHostFor(true))
        lanServer.start()
        try {
            val lanAddr = lanServer.boundAddress
            assertNotNull(lanAddr)
            assertTrue("局域网模式应绑 0.0.0.0：$lanAddr", lanAddr!!.isAnyLocalAddress)
            assertTrue("局域网模式下无 token 仍 401",
                rawPost(lanPort, "/mcp", pingBody()).startsWith("HTTP/1.1 401"))
            assertTrue("局域网模式下错误 token 仍 401",
                rawPost(lanPort, "/mcp", pingBody(), bearer = "wrong").startsWith("HTTP/1.1 401"))
            assertTrue("局域网模式下正确 token 放行",
                rawPost(lanPort, "/mcp", pingBody(), bearer = "lan-token").startsWith("HTTP/1.1 200"))
        } finally {
            lanServer.stop()
        }
    }

    @Test
    fun httpServerServesInitializeAndHealthEndToEnd() {
        val host = FakeHost { expr -> if (expr == "x+1") "x+1" else "R[$expr]" }
        val api = api(host, token = "e2e-token")
        val port = freePort()
        val server = McpHttpServer(port, api)
        server.start()
        try {
            val initBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 1).put("method", "initialize")
                .put("params", JSONObject().put("protocolVersion", "2025-03-26"))
                .toString()
            assertTrue("未带 token 的 POST /mcp 被拒绝", rawPost(port, "/mcp", initBody).startsWith("HTTP/1.1 401"))
            val initRaw = rawPost(port, "/mcp", initBody, bearer = "e2e-token")
            assertTrue(initRaw.startsWith("HTTP/1.1 200 OK"))
            assertTrue(initRaw.contains("Mcp-Session-Id:"))
            assertFalse("端到端响应不带 CORS 头", initRaw.contains("Access-Control-Allow-Origin"))
            val initJson = JSONObject(bodyOf(initRaw))
            assertEquals(1, initJson.getInt("id"))
            assertEquals("cal-mcp", initJson.getJSONObject("result").getJSONObject("serverInfo").getString("name"))

            val callBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 2).put("method", "tools/call")
                .put("params", JSONObject().put("name", "evaluate").put("arguments", JSONObject().put("expression", "x+1")))
                .toString()
            val callJson = JSONObject(bodyOf(rawPost(port, "/mcp", callBody, bearer = "e2e-token")))
            assertEquals("x+1", callJson.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))

            val healthRaw = rawGet(port, "/health")
            assertTrue(healthRaw.startsWith("HTTP/1.1 200 OK"))
            val healthJson = JSONObject(bodyOf(healthRaw))
            assertEquals(McpApi.instanceFingerprint("e2e-token"), healthJson.getString("instance"))

            assertTrue("GET /mcp 未鉴权 401", rawGet(port, "/mcp").startsWith("HTTP/1.1 401"))
            val healthApi = JSONObject(bodyOf(rawGet(port, "/mcp", bearer = "e2e-token")))
            assertEquals("ok", healthApi.getString("status"))

            val badRaw = rawPost(port, "/mcp", "{bad", bearer = "e2e-token")
            assertTrue(badRaw.startsWith("HTTP/1.1 400 Bad Request"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun healthProbeIsNotBlockedByBusyToolWorkers() {
        val started = CountDownLatch(4)
        val release = CountDownLatch(1)
        val host = FakeHost { expr ->
            if (expr == "block") {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            "R[$expr]"
        }
        val api = api(host, token = "busy-token")
        val port = freePort()
        val server = McpHttpServer(port, api)
        server.start()
        val callers = (0 until 4).map {
            Thread {
                val body = JSONObject()
                    .put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
                    .put(
                        "params",
                        JSONObject().put("name", "evaluate")
                            .put("arguments", JSONObject().put("expression", "block")),
                    ).toString()
                rawPost(port, "/mcp", body, bearer = "busy-token")
            }.apply {
                isDaemon = true
                start()
            }
        }
        try {
            assertTrue("4 个工具 worker 都应进入长调用", started.await(3, TimeUnit.SECONDS))
            val begin = System.currentTimeMillis()
            val healthRaw = rawGet(port, "/health")
            val elapsed = System.currentTimeMillis() - begin
            assertTrue("健康检查应立即返回：$healthRaw", healthRaw.startsWith("HTTP/1.1 200 OK"))
            assertTrue("健康检查不应排在 4 线程工具池之后（耗时 ${elapsed}ms）", elapsed < 1000)
        } finally {
            release.countDown()
            callers.forEach { it.join(2000) }
            server.stop()
        }
    }

    @Test
    fun httpServerReportsBindFailureForBusyPort() {
        val port = freePort()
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

    // ---------------------------------------------------------------- 运行时探测与生命周期

    @Test
    fun healthProbeSingleFailureKeepsRunStateAndConsecutiveFailuresClearIt() {
        val store = MemoryRunStore(8734, "run-token")
        var alive = false
        val gate = RemoteProbeGate(store, { _, _ -> alive }, failureThreshold = 3)

        assertNull(gate.detect())
        assertEquals("单次失败不清理 run_port", 8734, store.getRunPort())
        assertEquals("单次失败不清理 run_token", "run-token", store.getRunToken())
        assertEquals(1, gate.consecutiveFailures())

        assertNull(gate.detect())
        assertEquals("第二次失败仍保留运行状态（暂时不可达）", 8734, store.getRunPort())
        assertEquals("run-token", store.getRunToken())
        assertEquals(2, gate.consecutiveFailures())

        assertNull(gate.detect())
        assertEquals("连续失败 3 次才清理 run_port", 0, store.getRunPort())
        assertEquals("连续失败 3 次才清理 run_token", "", store.getRunToken())

        // 成功探测重置连续失败计数：两次失败 + 一次成功 + 两次失败 仍不清
        store.putRun(9000, "token-2")
        alive = false
        assertNull(gate.detect())
        assertNull(gate.detect())
        alive = true
        assertEquals(9000 to "token-2", gate.detect())
        alive = false
        assertNull(gate.detect())
        assertNull(gate.detect())
        assertEquals("成功一次后失败计数已重置", "token-2", store.getRunToken())
        assertNull(gate.detect())
        assertEquals("", store.getRunToken())
    }

    @Test
    fun runtimeStopsExecutorSafelyAfterServiceStops() {
        val host = FakeHost()
        McpServerRuntime.io.reopen()
        val latch = CountDownLatch(1)
        McpServerRuntime.refreshStatusAsync(host) { latch.countDown() }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        val execBefore = McpServerRuntime.io.executorOrNull()
        assertNotNull("运行时应有后台单线程执行器", execBefore)
        assertFalse(McpServerRuntime.io.isClosed)

        McpServerRuntime.stopOwnForTest()
        assertTrue("停止服务后运行时标记已关闭", McpServerRuntime.io.isClosed)
        assertNull("停止服务后执行器引用应释放", McpServerRuntime.io.executorOrNull())
        assertTrue("停止服务后后台执行器应已 shutdown", execBefore!!.isShutdown)

        // 关闭后 API 安全返回，不抛 RejectedExecutionException，也不重建线程
        val statusLatch = CountDownLatch(1)
        var status: McpServerRuntime.Status? = null
        McpServerRuntime.refreshStatusAsync(host) {
            status = it
            statusLatch.countDown()
        }
        assertTrue(statusLatch.await(2, TimeUnit.SECONDS))
        assertEquals(false, status?.running)
        assertNull("关闭后刷新状态不应重建执行器", McpServerRuntime.io.executorOrNull())
        assertTrue(McpServerRuntime.io.isClosed)

        var stopErr: String? = "unset"
        McpServerRuntime.stopAsync(host) { stopErr = it }
        assertNull("关闭后 stopAsync 安全返回", stopErr)

        // 同一次插件加载内再次启动：允许重新打开执行器（FakeHost 无 Context，返回可读错误但不抛）
        val startErr = arrayOfNulls<String>(1)
        val startLatch = CountDownLatch(1)
        McpServerRuntime.startAsync(host, 0) {
            startErr[0] = it
            startLatch.countDown()
        }
        assertTrue(startLatch.await(3, TimeUnit.SECONDS))
        assertNotNull("无效启动安全返回错误", startErr[0])
        assertFalse("startAsync 会重新打开执行器", McpServerRuntime.io.isClosed)
        McpServerRuntime.stopOwnForTest()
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

    private fun rawPost(port: Int, path: String, body: String, bearer: String? = null): String {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val authLine = if (bearer != null) "Authorization: Bearer $bearer\r\n" else ""
        val request = "POST $path HTTP/1.1\r\n" +
            "Host: 127.0.0.1\r\n" +
            authLine +
            "Content-Type: application/json\r\n" +
            "Accept: application/json, text/event-stream\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n" + body
        return rawRequest(port, request)
    }

    private fun rawGet(port: Int, path: String, bearer: String? = null): String {
        val authLine = if (bearer != null) "Authorization: Bearer $bearer\r\n" else ""
        return rawRequest(
            port,
            "GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\n$authLine" + "Connection: close\r\n\r\n",
        )
    }

    private fun bodyOf(raw: String): String = raw.substringAfter("\r\n\r\n", "")
}
