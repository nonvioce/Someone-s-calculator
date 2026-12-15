package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 批次 7：MCP JSON-RPC 协议层（纯 JVM，不依赖 Android / Context / nanohttpd）。
 *
 * 语义从 Flutter 侧 `android/app/src/main/java/com/nonvioce/cal/McpServer.java`
 * 完整搬入：同样的协议版本、serverInfo、11 个工具及参数 schema、resources、
 * `##TEXFORM##` 前缀、绘图附加 PNG 内容块、isError 判定、evalHistory 100 条上限。
 *
 * 与 Flutter 版有意收紧的两处（JSON-RPC 2.0 规范要求）：
 *  · 未知方法 → -32601（Flutter 版抛 JSONException 被外层兜成 -32603）；
 *  · 未知工具 / 缺参数 / 未知资源 URI → -32602（Flutter 版同样是 -32603）。
 * 这样契约测试能按规范断言错误码，客户端也能区分「方法不支持」与「参数错」。
 *
 * 参数类型按 schema 严格校验：字符串参数必须是 JSON String、precision 必须是 1..1000
 * 的整数（与 schema 一致，见 McpProtocolTest.numericPrecisionRejectsMalformed...）。
 */

/**
 * MCP 网络边界（老板 2026-12-15 决定）：只监听回环地址 127.0.0.1，
 * CORS 只放行本机来源，不再发 `Access-Control-Allow-Origin: *`。
 * 纯 JVM 策略对象，端口校验与 JSON-RPC 行为保持不变。
 */
object McpBindPolicy {
    const val BIND_ADDRESS = "127.0.0.1"

    fun isLoopbackHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase() ?: return false
        return h == "127.0.0.1" || h == "localhost" || h == "::1" || h == "[::1]"
    }

    /** Host 头必须是回环地址（含端口），防 DNS rebinding / 非本机虚拟主机访问。 */
    fun isAllowedHost(hostHeader: String?): Boolean {
        val raw = hostHeader?.trim()?.lowercase() ?: return false
        if (raw.isEmpty()) return false
        val host = when {
            raw.startsWith("[") -> {
                val end = raw.indexOf(']')
                if (end < 0) return false
                raw.substring(0, end + 1)
            }
            raw.count { it == ':' } == 1 -> raw.substringBefore(':')
            else -> raw
        }
        return isLoopbackHost(host)
    }

    /** 仅当 Origin 是本机 http(s) 来源时返回该 Origin；否则返回 null（不下发 CORS 允许头）。 */
    fun corsOrigin(origin: String?): String? {
        val raw = origin?.trim() ?: return null
        if (raw.isEmpty() || raw == "null") return null
        return try {
            val uri = java.net.URI(raw)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            if (uri.host == null || !isLoopbackHost(uri.host)) return null
            raw
        } catch (_: Exception) {
            null
        }
    }
}

/** 设置页 / 服务统一复用的端口口径，与 Dart `lib/settings.dart` 一致。 */
object McpPortPolicy {
    const val DEFAULT_PORT = 8734
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val RANGE_MESSAGE = "端口要在 $MIN_PORT~$MAX_PORT 之间"

    /** 合法返回 null，非法返回给用户看的明确文案。 */
    fun validate(port: Int?): String? =
        if (port != null && port in MIN_PORT..MAX_PORT) null else RANGE_MESSAGE

    /** 启动失败的统一文案：端口被占用（BindException）与其它异常分开说清楚。 */
    fun startFailureMessage(port: Int, error: Throwable): String =
        if (error is java.net.BindException) {
            "端口 $port 已被占用，无法启动 MCP 服务"
        } else {
            "启动 MCP 服务失败：${error.javaClass.simpleName}: ${error.message}"
        }
}

/** 单次求值的回调：输入 Symja 表达式，返回结果文本（失败以 "Error: " 开头）。 */
fun interface EvalFn {
    fun eval(expression: String): String
}

/** 协议层需要的后端能力；测试可用 lambda 或匿名对象替换。 */
interface McpBackend {
    fun evaluate(expression: String): String
    fun plot(expression: String): String = evaluate(expression)
    fun variables(): String = ""
}

/** 纯协议处理结果：HTTP 层只负责映射状态码与响应头。body 为 null 表示 204 无响应体。 */
data class McpHttpResponse(
    val status: Int,
    val body: String?,
)

data class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JSONObject,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("description", description)
        .put("inputSchema", inputSchema)
}

class McpProtocol(
    private val backend: McpBackend,
    private val imageRenderer: (plotJson: String, width: Int, height: Int) -> String? =
        { _, _, _ -> null },
    /** 生产（HTTP 服务）开启：tools/call 必须先完成 initialize 握手；协议单测默认关闭保持旧契约。 */
    private val requireInitialized: Boolean = false,
) {
    constructor(eval: EvalFn) : this(object : McpBackend {
        override fun evaluate(expression: String): String = eval.eval(expression)
    })

    @Volatile
    private var initialized = false

    private val evalHistory = ArrayList<String>()

    fun isInitialized(): Boolean = initialized

    fun resetInitialized() {
        initialized = false
    }

    fun healthJson(): String = JSONObject()
        .put("status", "ok")
        .put("initialized", initialized)
        .toString()

    /** 处理一条 JSON-RPC 请求体；null 表示 HTTP 层读体失败（含 Content-Length 非法）。 */
    fun handle(json: String?): McpHttpResponse {
        if (json == null) {
            return errorResponse(null, -32700, "Parse error: cannot read body")
        }
        if (json.trim().isEmpty()) {
            return errorResponse(null, -32700, "Parse error: empty body")
        }

        val request = try {
            JSONObject(json)
        } catch (e: JSONException) {
            return errorResponse(null, -32700, "Parse error: invalid JSON")
        }

        var id: Any? = null
        try {
            val jsonrpc = request.optString("jsonrpc")
            if (jsonrpc != "2.0") {
                return errorResponse(null, -32600, "Invalid Request: jsonrpc must be 2.0")
            }
            val method = request.optString("method")
            id = if (request.isNull("id")) null else request.get("id")
            if (method.isEmpty()) {
                return errorResponse(id, -32600, "Invalid Request: missing method")
            }

            // Notification（无 id）：只处理握手，不回响应体。
            if (id == null) {
                handleNotification(method)
                return McpHttpResponse(204, null)
            }

            if (requireInitialized && method == "tools/call" && !initialized) {
                throw McpInvalidParamsException("Invalid Request: server not initialized")
            }
            val params = request.optJSONObject("params") ?: JSONObject()
            val result = dispatch(method, params)
            return jsonResponse(id, result)
        } catch (e: McpMethodNotFoundException) {
            return errorResponse(id, -32601, e.message ?: "Method not found")
        } catch (e: McpInvalidParamsException) {
            return errorResponse(id, -32602, e.message ?: "Invalid params")
        } catch (e: JSONException) {
            return errorResponse(id, -32603, "Internal error: ${e.message}")
        } catch (e: Exception) {
            return errorResponse(
                id,
                -32603,
                "Internal error: ${e.javaClass.simpleName}: ${e.message}",
            )
        }
    }

    private fun handleNotification(method: String) {
        if (method == "notifications/initialized") {
            initialized = true
        }
    }

    private fun dispatch(method: String, params: JSONObject): JSONObject = when (method) {
        "initialize" -> handleInitialize()
        "tools/list" -> handleToolsList()
        "tools/call" -> handleToolsCall(params)
        "resources/list" -> handleResourcesList()
        "resources/read" -> handleResourcesRead(params)
        else -> throw McpMethodNotFoundException("Method not found: $method")
    }

    // ── initialize ────────────────────────────────────────────────

    private fun handleInitialize(): JSONObject {
        val capabilities = JSONObject()
            .put("tools", JSONObject())
            .put("resources", JSONObject())
        val serverInfo = JSONObject()
            .put("name", SERVER_NAME)
            .put("version", SERVER_VERSION)
        return JSONObject()
            .put("protocolVersion", PROTOCOL_VERSION)
            .put("capabilities", capabilities)
            .put("serverInfo", serverInfo)
    }

    // ── tools/list ────────────────────────────────────────────────

    fun handleToolsList(): JSONObject {
        val tools = JSONArray()
        for (tool in TOOLS) tools.put(tool.toJson())
        return JSONObject().put("tools", tools)
    }

    // ── tools/call ────────────────────────────────────────────────

    private fun handleToolsCall(params: JSONObject): JSONObject {
        val name = requireString(params, "name")
        val arguments = params.optJSONObject("arguments") ?: JSONObject()
        val textResult = executeTool(name, arguments)

        val content = JSONArray()
        content.put(
            JSONObject()
                .put("type", "text")
                .put("text", textResult),
        )

        // 绘图工具额外附一张 PNG；渲染失败就只回坐标，不影响调用成功。
        if (name in PLOT_TOOLS && textResult.startsWith("{")) {
            val png = try {
                imageRenderer(textResult, 640, 400)
            } catch (_: Throwable) {
                null
            }
            if (png != null) {
                content.put(
                    JSONObject()
                        .put("type", "image")
                        .put("data", png)
                        .put("mimeType", "image/png"),
                )
            }
        }

        val result = JSONObject().put("content", content)
        if (textResult.startsWith("Error:") || textResult.startsWith("错误:")) {
            result.put("isError", true)
        }
        return result
    }

    private fun executeTool(name: String, arguments: JSONObject): String = when (name) {
        "evaluate" -> {
            val expression = requireString(arguments, "expression")
            val result = backend.evaluate(expression)
            recordHistory(expression, result)
            result
        }

        "differentiate" -> {
            val expression = requireString(arguments, "expression")
            val variable = requireString(arguments, "variable")
            backend.evaluate("D[$expression, $variable]")
        }

        "integrate" -> {
            val expression = requireString(arguments, "expression")
            val variable = requireString(arguments, "variable")
            val lower = optionalString(arguments, "lower")
            val upper = optionalString(arguments, "upper")
            val expr = if (!lower.isNullOrEmpty() && !upper.isNullOrEmpty()) {
                "Integrate[$expression, {$variable, $lower, $upper}]"
            } else {
                "Integrate[$expression, $variable]"
            }
            backend.evaluate(expr)
        }

        "solve" -> {
            val equation = requireString(arguments, "equation")
            val variable = requireString(arguments, "variable")
            backend.evaluate("Solve[$equation, $variable]")
        }

        "simplify" -> {
            val expression = requireString(arguments, "expression")
            backend.evaluate("Simplify[$expression]")
        }

        "numeric" -> {
            val expression = requireString(arguments, "expression")
            val precision = parsePrecision(arguments)
            backend.evaluate("N[$expression, $precision]")
        }

        "to_latex" -> {
            val expression = requireString(arguments, "expression")
            "##TEXFORM##" + backend.evaluate("TeXForm[$expression]")
        }

        "session_variables" -> backend.variables()

        "plot" -> {
            val function = requireString(arguments, "function")
            val variable = requireString(arguments, "variable")
            val xMin = requireString(arguments, "x_min")
            val xMax = requireString(arguments, "x_max")
            backend.plot("Plot[$function, {$variable, $xMin, $xMax}]")
        }

        "parametric_plot" -> {
            val xFunc = requireString(arguments, "x_func")
            val yFunc = requireString(arguments, "y_func")
            val tVar = requireString(arguments, "t_var")
            val tMin = requireString(arguments, "t_min")
            val tMax = requireString(arguments, "t_max")
            backend.plot("ParametricPlot[{$xFunc, $yFunc}, {$tVar, $tMin, $tMax}]")
        }

        "list_plot" -> {
            val points = requireString(arguments, "points")
            backend.plot("ListPlot[$points]")
        }

        else -> throw McpInvalidParamsException("Invalid params: Unknown tool: $name")
    }

    private fun recordHistory(expression: String, result: String) {
        val entry = "${expression.take(500)} → ${result.take(2000)}"
        synchronized(evalHistory) {
            if (evalHistory.size >= 100) evalHistory.removeAt(0)
            evalHistory.add(entry)
        }
    }

    // ── resources/list ────────────────────────────────────────────

    private fun handleResourcesList(): JSONObject {
        val resources = JSONArray()
        resources.put(
            resource(
                "variables://current",
                "Defined Variables",
                "text/plain",
                "Currently defined variables and their values in the Symja session",
            ),
        )
        resources.put(
            resource(
                "history://recent",
                "Recent MCP Evaluations",
                "application/json",
                "Recent expressions evaluated via MCP and their results",
            ),
        )
        return JSONObject().put("resources", resources)
    }

    // ── resources/read ────────────────────────────────────────────

    private fun handleResourcesRead(params: JSONObject): JSONObject {
        val uri = requireString(params, "uri")
        val contents = JSONArray()
        when (uri) {
            "variables://current" -> {
                contents.put(resourceContent(uri, "text/plain", backend.variables()))
            }

            "history://recent" -> {
                val historyJson = JSONArray()
                synchronized(evalHistory) {
                    for (entry in evalHistory) historyJson.put(entry)
                }
                contents.put(
                    resourceContent(uri, "application/json", historyJson.toString(2)),
                )
            }

            else -> throw McpInvalidParamsException(
                "Invalid params: Unknown resource URI: $uri",
            )
        }
        return JSONObject().put("contents", contents)
    }

    // ── 参数校验 / JSON 构造 ──────────────────────────────────────

    private fun requireString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) {
            throw McpInvalidParamsException("Invalid params: Missing required argument: $key")
        }
        val value = obj.opt(key)
        if (value !is String) {
            throw McpInvalidParamsException("Invalid params: Argument '$key' must be a string")
        }
        return value
    }

    /**
     * 校验 numeric 工具的 precision：必须是 1..1000 的整数。
     * 不用 `optInt` —— 它会把 true 当 1、字符串回退默认值、越界 Long 截断成 Int
     * （例如 4294967312 被截成 16 从而绕过范围校验）。
     */
    private fun parsePrecision(obj: JSONObject): Int {
        if (!obj.has("precision") || obj.isNull("precision")) return 16
        val raw = obj.opt("precision")
        val value = if (raw is Number) {
            val d = raw.toDouble()
            if (d.isFinite() && d == Math.rint(d) && d >= 1.0 && d <= 1000.0) {
                d.toInt()
            } else {
                -1
            }
        } else {
            -1
        }
        if (value !in 1..1000) {
            throw McpInvalidParamsException(
                "Invalid params: precision must be an integer between 1 and 1000",
            )
        }
        return value
    }

    private fun optionalString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.opt(key)?.toString()
    }

    private fun resource(
        uri: String,
        name: String,
        mimeType: String,
        description: String,
    ): JSONObject = JSONObject()
        .put("uri", uri)
        .put("name", name)
        .put("mimeType", mimeType)
        .put("description", description)

    private fun resourceContent(uri: String, mimeType: String, text: String): JSONObject =
        JSONObject()
            .put("uri", uri)
            .put("mimeType", mimeType)
            .put("text", text)

    private fun jsonResponse(id: Any?, result: JSONObject): McpHttpResponse {
        val resp = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("result", result)
        return McpHttpResponse(200, resp.toString())
    }

    private fun errorResponse(id: Any?, code: Int, message: String): McpHttpResponse {
        val err = JSONObject()
            .put("code", code)
            .put("message", message)
        val resp = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("error", err)
        val status = if (code == -32700) 400 else 500
        return McpHttpResponse(status, resp.toString())
    }

    private class McpMethodNotFoundException(message: String) : Exception(message)
    private class McpInvalidParamsException(message: String) : Exception(message)

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        const val SERVER_NAME = "cal-mcp"
        const val SERVER_VERSION = "1.0"

        private val PLOT_TOOLS = setOf("plot", "parametric_plot", "list_plot")

        private fun schema(properties: JSONObject, vararg required: String): JSONObject {
            val req = JSONArray()
            for (r in required) req.put(r)
            return JSONObject()
                .put("type", "object")
                .put("properties", properties)
                .put("required", req)
        }

        private fun stringProp(description: String): JSONObject =
            JSONObject().put("type", "string").put("description", description)

        private fun integerProp(description: String): JSONObject =
            JSONObject().put("type", "integer").put("description", description)

        /** 与 Flutter McpServer.handleToolsList 注册的工具顺序、名称、schema 一致。 */
        val TOOLS: List<McpTool> = listOf(
            McpTool(
                "evaluate",
                "Evaluate a Symja mathematical expression. Supports calculus, algebra, " +
                    "linear algebra, number theory, special functions, transforms, and more. " +
                    "Uses Wolfram/Mathematica-like syntax with square brackets for function calls, " +
                    "e.g. Integrate[x^2, x], Solve[x^2-5*x+6==0, x], Det[{{1,2},{3,4}}].",
                schema(
                    JSONObject().put(
                        "expression",
                        stringProp("The Symja expression to evaluate"),
                    ),
                    "expression",
                ),
            ),
            McpTool(
                "differentiate",
                "Differentiate an expression with respect to a variable.",
                schema(
                    JSONObject()
                        .put(
                            "expression",
                            stringProp("Expression to differentiate, e.g. x^3*Sin[x]"),
                        )
                        .put("variable", stringProp("Variable of differentiation, e.g. x")),
                    "expression",
                    "variable",
                ),
            ),
            McpTool(
                "integrate",
                "Integrate an expression. Omit bounds for indefinite integration; " +
                    "provide both lower and upper for definite integration.",
                schema(
                    JSONObject()
                        .put("expression", stringProp("Expression to integrate"))
                        .put("variable", stringProp("Variable of integration"))
                        .put(
                            "lower",
                            stringProp("Lower bound (optional, omit for indefinite integral)"),
                        )
                        .put(
                            "upper",
                            stringProp("Upper bound (optional, omit for indefinite integral)"),
                        ),
                    "expression",
                    "variable",
                ),
            ),
            McpTool(
                "solve",
                "Solve an equation or system of equations symbolically.",
                schema(
                    JSONObject()
                        .put(
                            "equation",
                            stringProp("Equation to solve, e.g. x^2-5*x+6==0"),
                        )
                        .put("variable", stringProp("Variable to solve for, e.g. x")),
                    "equation",
                    "variable",
                ),
            ),
            McpTool(
                "simplify",
                "Simplify a mathematical expression algebraically.",
                schema(
                    JSONObject().put(
                        "expression",
                        stringProp("Expression to simplify, e.g. Sin[x]^2+Cos[x]^2"),
                    ),
                    "expression",
                ),
            ),
            McpTool(
                "numeric",
                "Evaluate an expression numerically with specified precision.",
                schema(
                    JSONObject()
                        .put(
                            "expression",
                            stringProp("Expression to compute numerically, e.g. Pi"),
                        )
                        .put(
                            "precision",
                            integerProp("Number of significant digits (default: 16)")
                                .put("minimum", 1)
                                .put("maximum", 1000),
                        ),
                    "expression",
                ),
            ),
            McpTool(
                "to_latex",
                "Convert a mathematical expression to LaTeX format string.",
                schema(
                    JSONObject().put(
                        "expression",
                        stringProp("Expression to convert to LaTeX"),
                    ),
                    "expression",
                ),
            ),
            McpTool(
                "session_variables",
                "List the currently defined global variables and their values.",
                schema(JSONObject()),
            ),
            McpTool(
                "plot",
                "Plot a function f[x] over a range. Returns BOTH: (1) a text block with " +
                    "structured plot data as JSON {type:'plot', elements:[{type:'line'|'point', " +
                    "color:'#RRGGBB', points:[[x,y],...]}], options:{...}}, and (2) an image block " +
                    "with the rendered curve as a PNG, so you can see the plot directly. " +
                    "Use Symja math syntax.",
                schema(
                    JSONObject()
                        .put("function", stringProp("Function expression, e.g. Sin[x] or x^2"))
                        .put("variable", stringProp("Variable name (usually x)"))
                        .put("x_min", stringProp("Lower bound"))
                        .put("x_max", stringProp("Upper bound")),
                    "function",
                    "variable",
                    "x_min",
                    "x_max",
                ),
            ),
            McpTool(
                "parametric_plot",
                "Plot a parametric curve (x(t), y(t)). Returns structured plot data as JSON " +
                    "plus a rendered PNG image (same shape as the plot tool).",
                schema(
                    JSONObject()
                        .put("x_func", stringProp("x(t) expression, e.g. Sin[t]"))
                        .put("y_func", stringProp("y(t) expression, e.g. Cos[t]"))
                        .put("t_var", stringProp("Parameter variable (usually t)"))
                        .put("t_min", stringProp("Lower bound for t"))
                        .put("t_max", stringProp("Upper bound for t")),
                    "x_func",
                    "y_func",
                    "t_var",
                    "t_min",
                    "t_max",
                ),
            ),
            McpTool(
                "list_plot",
                "Plot a list of points as a scatter plot. Returns structured plot data as JSON " +
                    "plus a rendered PNG image (elements are of type 'point').",
                schema(
                    JSONObject().put(
                        "points",
                        stringProp("Point list in Symja format: {{x1,y1},{x2,y2},...}"),
                    ),
                    "points",
                ),
            ),
        )
    }
}
