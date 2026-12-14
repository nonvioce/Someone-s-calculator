package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 批次 7：MCP JSON-RPC 契约测试（纯 JVM，不依赖 Android / nanohttpd）。
 *
 * 工具清单来自 Dart golden 的 `mcp` 段：`parity/bin/generate_golden.dart`
 * 在生成 golden 时直接解析 Flutter 侧 McpServer.java / MainActivity.kt，不手抄。
 */
class McpProtocolTest {

    private lateinit var golden: JSONObject

    @Before
    fun loadGolden() {
        val path = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val file = File(path)
        assertTrue(
            "golden 文件不存在：$path（先在 parity/ 下执行 dart run bin/generate_golden.dart）",
            file.isFile,
        )
        golden = JSONObject(file.readText(Charsets.UTF_8)).getJSONObject("mcp")
    }

    private class FakeBackend : McpBackend {
        val calls = mutableListOf<String>()
        var text = "4"
        var plotJson = "{\"type\":\"plot\",\"elements\":[]}"
        var variablesText = "a = 5"

        override fun evaluate(expression: String): String {
            calls.add(expression)
            return text
        }

        override fun plot(expression: String): String {
            calls.add(expression)
            return plotJson
        }

        override fun variables(): String {
            calls.add("variables")
            return variablesText
        }
    }

    private fun call(
        protocol: McpProtocol,
        method: String,
        params: JSONObject? = null,
        id: Any = 1,
    ): JSONObject {
        val request = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
        if (params != null) request.put("params", params)
        val res = protocol.handle(request.toString())
        assertNotNull("响应必须有 body", res.body)
        return JSONObject(res.body!!)
    }

    private fun toolCall(
        protocol: McpProtocol,
        name: String,
        arguments: JSONObject,
    ): JSONObject {
        val params = JSONObject()
            .put("name", name)
            .put("arguments", arguments)
        return call(protocol, "tools/call", params)
    }

    private fun assertError(json: JSONObject, code: Int) {
        assertTrue("响应里应有 error：$json", json.has("error"))
        val error = json.getJSONObject("error")
        assertEquals(code, error.getInt("code"))
        assertTrue(error.getString("message").isNotBlank())
    }

    // ── initialize / handshake ────────────────────────────────────

    @Test
    fun initializeReturnsProtocolVersionAndServerInfo() {
        val protocol = McpProtocol(FakeBackend())
        val json = call(protocol, "initialize", JSONObject(), id = 7)
        assertEquals("2.0", json.getString("jsonrpc"))
        assertEquals(7, json.getInt("id"))
        val result = json.getJSONObject("result")
        assertEquals(golden.getString("protocolVersion"), result.getString("protocolVersion"))
        assertEquals("2025-03-26", result.getString("protocolVersion"))
        val info = result.getJSONObject("serverInfo")
        assertEquals(golden.getString("serverName"), info.getString("name"))
        assertEquals("cal-mcp", info.getString("name"))
        assertEquals(golden.getString("serverVersion"), info.getString("version"))
        assertEquals("1.0", info.getString("version"))
        val caps = result.getJSONObject("capabilities")
        assertTrue(caps.has("tools"))
        assertTrue(caps.has("resources"))
    }

    @Test
    fun initializedNotificationHasNoResponseAndSetsHealthFlag() {
        val protocol = McpProtocol(FakeBackend())
        assertFalse(protocol.isInitialized())
        assertEquals(false, JSONObject(protocol.healthJson()).getBoolean("initialized"))

        val res = protocol.handle(
            """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
        )
        assertEquals(204, res.status)
        assertNull(res.body)
        assertTrue(protocol.isInitialized())
        val health = JSONObject(protocol.healthJson())
        assertEquals("ok", health.getString("status"))
        assertEquals(true, health.getBoolean("initialized"))

        protocol.resetInitialized()
        assertFalse(protocol.isInitialized())
    }

    // ── tools/list ────────────────────────────────────────────────

    @Test
    fun toolsListCountAndNamesMatchFlutterSourceGolden() {
        val protocol = McpProtocol(FakeBackend())
        val json = call(protocol, "tools/list", id = "list-1")
        assertEquals("list-1", json.getString("id"))
        val tools: JSONArray = json.getJSONObject("result").getJSONArray("tools")
        val expected: JSONArray = golden.getJSONArray("tools")
        assertTrue("golden 工具清单不能为空", expected.length() > 0)
        assertEquals("工具数量必须与 Flutter 源码一致", expected.length(), tools.length())

        val expectedNames = List(expected.length()) { expected.getString(it) }
        val actualNames = List(tools.length()) { tools.getJSONObject(it).getString("name") }
        assertEquals(expectedNames, actualNames)
        assertEquals(expectedNames.toSet(), actualNames.toSet())
        assertEquals(expectedNames, McpProtocol.TOOLS.map { it.name })

        for (i in 0 until tools.length()) {
            val tool = tools.getJSONObject(i)
            assertTrue(tool.getString("description").isNotBlank())
            val schema = tool.getJSONObject("inputSchema")
            assertEquals("object", schema.getString("type"))
            assertTrue(schema.has("properties"))
            assertTrue(schema.get("properties") is JSONObject)
            assertTrue(schema.get("required") is JSONArray)
        }

        // 钉住几个关键 schema，防止名称对但参数表漂移。
        val byName = (0 until tools.length()).associate {
            val t = tools.getJSONObject(it)
            t.getString("name") to t.getJSONObject("inputSchema")
        }
        assertEquals(
            listOf("expression"),
            byName.getValue("evaluate").getJSONArray("required").toStringList(),
        )
        assertEquals(
            listOf("expression", "variable"),
            byName.getValue("integrate").getJSONArray("required").toStringList(),
        )
        assertEquals(
            listOf("function", "variable", "x_min", "x_max"),
            byName.getValue("plot").getJSONArray("required").toStringList(),
        )
        assertEquals(
            listOf(
                "x_func", "y_func", "t_var", "t_min", "t_max",
            ),
            byName.getValue("parametric_plot").getJSONArray("required").toStringList(),
        )
        assertEquals(
            listOf("points"),
            byName.getValue("list_plot").getJSONArray("required").toStringList(),
        )
        assertEquals(0, byName.getValue("session_variables").getJSONArray("required").length())
        assertTrue(
            byName.getValue("numeric").getJSONObject("properties").has("precision"),
        )
        val precisionSchema =
            byName.getValue("numeric").getJSONObject("properties").getJSONObject("precision")
        assertEquals(1, precisionSchema.getInt("minimum"))
        assertEquals(1000, precisionSchema.getInt("maximum"))
    }

    // ── tools/call ────────────────────────────────────────────────

    @Test
    fun toolsCallEvaluateReturnsTextContent() {
        val backend = FakeBackend().apply { text = "4" }
        val protocol = McpProtocol(backend)
        val json = toolCall(
            protocol,
            "evaluate",
            JSONObject().put("expression", "2+2"),
        )
        val result = json.getJSONObject("result")
        val content = result.getJSONArray("content")
        assertEquals(1, content.length())
        val item = content.getJSONObject(0)
        assertEquals("text", item.getString("type"))
        assertEquals("4", item.getString("text"))
        assertFalse(result.optBoolean("isError", false))
        assertEquals(listOf("2+2"), backend.calls)
    }

    @Test
    fun numericPrecisionRejectsMalformedAndOutOfRangeValues() {
        val protocol = McpProtocol(FakeBackend())
        val badValues = listOf<Any>(
            0,
            1001,
            -1,
            true,
            "16",
            4294967312L,
            16.5,
        )
        for (bad in badValues) {
            val json = toolCall(
                protocol,
                "numeric",
                JSONObject().put("expression", "Pi").put("precision", bad),
            )
            assertError(json, -32602)
            assertTrue(
                "precision=$bad 的错误消息应说明范围：" +
                    json.getJSONObject("error").getString("message"),
                json.getJSONObject("error").getString("message").contains("precision"),
            )
        }
        val ok = toolCall(
            protocol,
            "numeric",
            JSONObject().put("expression", "Pi").put("precision", 16),
        )
        assertFalse(ok.has("error"))
    }

    @Test
    fun toolsCallUnknownToolReturnsInvalidParams() {
        val protocol = McpProtocol(FakeBackend())
        val request = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 9)
            .put(
                "method",
                "tools/call",
            )
            .put(
                "params",
                JSONObject()
                    .put("name", "rm_rf")
                    .put("arguments", JSONObject()),
            )
        val res = protocol.handle(request.toString())
        assertEquals(500, res.status)
        val json = JSONObject(res.body!!)
        assertEquals(9, json.getInt("id"))
        assertError(json, -32602)
        assertTrue(json.getJSONObject("error").getString("message").contains("Unknown tool"))
    }

    @Test
    fun toolsCallMissingArgumentsReturnInvalidParams() {
        val protocol = McpProtocol(FakeBackend())

        // 缺 name
        val request = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put("params", JSONObject())
        assertError(JSONObject(protocol.handle(request.toString()).body!!), -32602)

        // evaluate 缺 expression
        assertError(
            toolCall(protocol, "evaluate", JSONObject()),
            -32602,
        )
        // plot 缺 x_max
        assertError(
            toolCall(
                protocol,
                "plot",
                JSONObject()
                    .put("function", "Sin[x]")
                    .put("variable", "x")
                    .put("x_min", "-1"),
            ),
            -32602,
        )
        // 参数类型不对
        assertError(
            toolCall(protocol, "evaluate", JSONObject().put("expression", 123)),
            -32602,
        )
        // resources/read 缺 uri
        assertError(call(protocol, "resources/read", JSONObject()), -32602)
    }

    @Test
    fun toolCommandsMatchFlutterSemantics() {
        val backend = FakeBackend().apply { text = "6 x" }
        val protocol = McpProtocol(backend)

        toolCall(
            protocol,
            "differentiate",
            JSONObject().put("expression", "x^3*Sin[x]").put("variable", "x"),
        )
        assertEquals("D[x^3*Sin[x], x]", backend.calls.last())

        toolCall(
            protocol,
            "integrate",
            JSONObject().put("expression", "x^2").put("variable", "x"),
        )
        assertEquals("Integrate[x^2, x]", backend.calls.last())

        toolCall(
            protocol,
            "integrate",
            JSONObject()
                .put("expression", "x^2")
                .put("variable", "x")
                .put("lower", "0")
                .put("upper", "1"),
        )
        assertEquals("Integrate[x^2, {x, 0, 1}]", backend.calls.last())

        // 只给了一侧边界时按不定积分（与 Flutter 条件一致）。
        toolCall(
            protocol,
            "integrate",
            JSONObject()
                .put("expression", "x^2")
                .put("variable", "x")
                .put("lower", "0"),
        )
        assertEquals("Integrate[x^2, x]", backend.calls.last())

        toolCall(
            protocol,
            "solve",
            JSONObject().put("equation", "x^2-5*x+6==0").put("variable", "x"),
        )
        assertEquals("Solve[x^2-5*x+6==0, x]", backend.calls.last())

        toolCall(
            protocol,
            "simplify",
            JSONObject().put("expression", "Sin[x]^2+Cos[x]^2"),
        )
        assertEquals("Simplify[Sin[x]^2+Cos[x]^2]", backend.calls.last())

        toolCall(protocol, "numeric", JSONObject().put("expression", "Pi"))
        assertEquals("N[Pi, 16]", backend.calls.last())
        toolCall(
            protocol,
            "numeric",
            JSONObject().put("expression", "Pi").put("precision", 30),
        )
        assertEquals("N[Pi, 30]", backend.calls.last())

        backend.text = "x^2"
        val latex = toolCall(
            protocol,
            "to_latex",
            JSONObject().put("expression", "x^2"),
        )
        assertEquals("TeXForm[x^2]", backend.calls.last())
        assertEquals(
            "##TEXFORM##x^2",
            latex.getJSONObject("result")
                .getJSONArray("content")
                .getJSONObject(0)
                .getString("text"),
        )

        backend.variablesText = "a = 5"
        val vars = toolCall(protocol, "session_variables", JSONObject())
        assertEquals("variables", backend.calls.last())
        assertEquals(
            "a = 5",
            vars.getJSONObject("result")
                .getJSONArray("content")
                .getJSONObject(0)
                .getString("text"),
        )

        backend.text = "5"
        val result = toolCall(
            protocol,
            "evaluate",
            JSONObject().put("expression", "2+3"),
        )
        assertFalse(result.getJSONObject("result").optBoolean("isError", false))
        assertEquals(
            "5",
            result.getJSONObject("result")
                .getJSONArray("content")
                .getJSONObject(0)
                .getString("text"),
        )
    }

    @Test
    fun plotToolsReturnImageBlockWhenRendererSucceeds() {
        val backend = FakeBackend()
        backend.plotJson = """{"type":"plot","elements":[{"type":"line","color":"#000000","points":[[0,0],[1,1]]}]}"""
        val rendered = mutableListOf<Triple<String, Int, Int>>()
        val protocol = McpProtocol(
            backend,
            imageRenderer = { json, w, h ->
                rendered.add(Triple(json, w, h))
                "BASE64PNG"
            },
        )

        val json = toolCall(
            protocol,
            "plot",
            JSONObject()
                .put("function", "Sin[x]")
                .put("variable", "x")
                .put("x_min", "-6.28")
                .put("x_max", "6.28"),
        )
        assertEquals("Plot[Sin[x], {x, -6.28, 6.28}]", backend.calls.last())
        val content = json.getJSONObject("result").getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals(backend.plotJson, content.getJSONObject(0).getString("text"))
        val img = content.getJSONObject(1)
        assertEquals("image", img.getString("type"))
        assertEquals("BASE64PNG", img.getString("data"))
        assertEquals("image/png", img.getString("mimeType"))
        assertEquals(1, rendered.size)
        assertEquals(640, rendered[0].second)
        assertEquals(400, rendered[0].third)

        toolCall(
            protocol,
            "parametric_plot",
            JSONObject()
                .put("x_func", "Sin[t]")
                .put("y_func", "Cos[t]")
                .put("t_var", "t")
                .put("t_min", "0")
                .put("t_max", "6.28"),
        )
        assertEquals("ParametricPlot[{Sin[t], Cos[t]}, {t, 0, 6.28}]", backend.calls.last())

        toolCall(
            protocol,
            "list_plot",
            JSONObject().put("points", "{{1,2},{3,4}}"),
        )
        assertEquals("ListPlot[{{1,2},{3,4}}]", backend.calls.last())
    }

    @Test
    fun plotRendererFailureAndErrorPrefixAreHandled() {
        val backend = FakeBackend()
        backend.plotJson = "{}"
        val noImage = McpProtocol(backend, imageRenderer = { _, _, _ -> null })
        val json = toolCall(
            noImage,
            "plot",
            JSONObject()
                .put("function", "x")
                .put("variable", "x")
                .put("x_min", "0")
                .put("x_max", "1"),
        )
        assertEquals(
            1,
            json.getJSONObject("result").getJSONArray("content").length(),
        )

        backend.text = "Error: 求值超时（15000ms）或被取消"
        val error = toolCall(
            McpProtocol(backend),
            "evaluate",
            JSONObject().put("expression", "Integrate[1/x, x]"),
        )
        assertTrue(error.getJSONObject("result").getBoolean("isError"))

        backend.text = "错误: 未知错误"
        val error2 = toolCall(
            McpProtocol(backend),
            "evaluate",
            JSONObject().put("expression", "x"),
        )
        assertTrue(error2.getJSONObject("result").getBoolean("isError"))
    }

    // ── resources ─────────────────────────────────────────────────

    @Test
    fun resourcesListAndReadMatchFlutterSemantics() {
        val backend = FakeBackend().apply {
            text = "4"
            variablesText = "a = 5"
        }
        val protocol = McpProtocol(backend)

        val list = call(protocol, "resources/list")
        val resources = list.getJSONObject("result").getJSONArray("resources")
        assertEquals(2, resources.length())
        assertEquals("variables://current", resources.getJSONObject(0).getString("uri"))
        assertEquals("history://recent", resources.getJSONObject(1).getString("uri"))

        val vars = call(
            protocol,
            "resources/read",
            JSONObject().put("uri", "variables://current"),
        )
        val varsContent = vars.getJSONObject("result").getJSONArray("contents")
        assertEquals(1, varsContent.length())
        assertEquals("text/plain", varsContent.getJSONObject(0).getString("mimeType"))
        assertEquals("a = 5", varsContent.getJSONObject(0).getString("text"))

        toolCall(protocol, "evaluate", JSONObject().put("expression", "2+2"))
        val history = call(
            protocol,
            "resources/read",
            JSONObject().put("uri", "history://recent"),
        )
        val historyContent = history.getJSONObject("result").getJSONArray("contents")
        assertEquals("application/json", historyContent.getJSONObject(0).getString("mimeType"))
        val parsedHistory = JSONArray(historyContent.getJSONObject(0).getString("text"))
        assertEquals(1, parsedHistory.length())
        assertEquals("2+2 → 4", parsedHistory.getString(0))

        val unknown = call(
            protocol,
            "resources/read",
            JSONObject().put("uri", "file:///etc/passwd"),
        )
        assertError(unknown, -32602)
    }

    @Test
    fun historyEntriesTruncateLongExpressionAndResult() {
        val backend = FakeBackend()
        val longExpr = "x".repeat(600)
        backend.text = "y".repeat(2500)
        val protocol = McpProtocol(backend)
        toolCall(protocol, "evaluate", JSONObject().put("expression", longExpr))

        val history = call(
            protocol,
            "resources/read",
            JSONObject().put("uri", "history://recent"),
        )
        val text = history.getJSONObject("result")
            .getJSONArray("contents")
            .getJSONObject(0)
            .getString("text")
        val arr = JSONArray(text)
        assertEquals(1, arr.length())
        val entry = arr.getString(0)
        assertEquals(500 + 3 + 2000, entry.length)
        assertTrue(entry.startsWith("x".repeat(500) + " → "))
        assertTrue(entry.endsWith("y".repeat(2000)))
    }

    // ── 错误码 / 非法输入 ─────────────────────────────────────────

    @Test
    fun invalidJsonReturnsParseErrorMinus32700() {
        val protocol = McpProtocol(FakeBackend())

        val bad = protocol.handle("{not json")
        assertEquals(400, bad.status)
        val badJson = JSONObject(bad.body!!)
        assertTrue(badJson.isNull("id"))
        assertError(badJson, -32700)

        val empty = protocol.handle("   ")
        assertEquals(400, empty.status)
        assertError(JSONObject(empty.body!!), -32700)

        val unreadable = protocol.handle(null)
        assertEquals(400, unreadable.status)
        assertError(JSONObject(unreadable.body!!), -32700)
    }

    @Test
    fun unknownMethodReturnsMethodNotFoundMinus32601() {
        val protocol = McpProtocol(FakeBackend())
        val json = call(protocol, "prompts/list", id = 3)
        assertEquals(3, json.getInt("id"))
        assertError(json, -32601)
        assertTrue(json.getJSONObject("error").getString("message").contains("Method not found"))
    }

    @Test
    fun invalidRequestReturnsMinus32600() {
        val protocol = McpProtocol(FakeBackend())

        val wrongVersion = protocol.handle(
            """{"jsonrpc":"1.0","id":1,"method":"initialize"}""",
        )
        assertEquals(500, wrongVersion.status)
        assertError(JSONObject(wrongVersion.body!!), -32600)

        val missingMethod = protocol.handle(
            """{"jsonrpc":"2.0","id":2}""",
        )
        val json = JSONObject(missingMethod.body!!)
        assertEquals(2, json.getInt("id"))
        assertError(json, -32600)
    }

    // ── 端口校验（批次 7 要求：非法端口有明确文案）──────────────────

    @Test
    fun portPolicyRejectsInvalidPortsWithClearMessage() {
        assertEquals(1024, McpPortPolicy.MIN_PORT)
        assertEquals(65535, McpPortPolicy.MAX_PORT)
        assertEquals(8734, McpPortPolicy.DEFAULT_PORT)

        assertNull(McpPortPolicy.validate(1024))
        assertNull(McpPortPolicy.validate(8734))
        assertNull(McpPortPolicy.validate(65535))

        for (invalid in listOf(null, -1, 0, 80, 1023, 65536, 100000)) {
            assertEquals(
                "端口要在 1024~65535 之间",
                McpPortPolicy.validate(invalid),
            )
        }

        val conflict = McpPortPolicy.startFailureMessage(
            4321,
            java.net.BindException("Address already in use"),
        )
        assertEquals("端口 4321 已被占用，无法启动 MCP 服务", conflict)
        val other = McpPortPolicy.startFailureMessage(
            4321,
            java.io.IOException("boom"),
        )
        assertTrue(other.startsWith("启动 MCP 服务失败："))
        assertTrue(other.contains("IOException"))
        assertTrue(other.contains("boom"))
    }
}

private fun JSONArray.toStringList(): List<String> = List(length()) { getString(it) }
