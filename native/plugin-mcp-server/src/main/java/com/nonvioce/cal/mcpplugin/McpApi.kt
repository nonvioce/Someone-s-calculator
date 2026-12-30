package com.nonvioce.cal.mcpplugin

import com.nonvioce.cal.plugin.PluginHost
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** JSON-RPC / MCP 协议层错误（带 JSON-RPC 错误码）。 */
internal class RpcException(val code: Int, message: String) : Exception(message)

/**
 * MCP 协议实现：Streamable HTTP 路由 + JSON-RPC 2.0 + 工具 / 资源。
 *
 * 只通过插件 API 3 已有的 [PluginHost.evaluate] / [PluginHost.isEInk] 与宿主交互，
 * 不依赖宿主内部类；求值全部交给宿主计算引擎（Giac 语法）。
 *
 * 暴露 6 个只读/求值工具：
 *  · evaluate          直接求值一个 Giac 表达式；
 *  · differentiate     求导 diff(expr, var)；
 *  · integrate         不定积分 / 定积分 integrate(expr, var[, lower, upper])；
 *  · solve             解方程 solve(equation, var)；
 *  · simplify          化简 simplify(expr)；
 *  · numeric           数值近似 evalf(expr, precision)。
 * 资源：history://recent（本进程内经 MCP evaluate 求值过的最近 100 条记录）。
 *
 * 鉴权：所有 /mcp 请求与控制面 POST /__control/stop 都要求 token（启动时生成的随机令牌），
 * 通过 `Authorization: Bearer <token>` 或查询参数 `?token=<token>` 提供；控制面同时兼容
 * 旧请求头 `X-Mcp-Control-Token`。比对使用 MessageDigest.isEqual（常量时间）。
 * /health 不要求 token，但只返回 token 的 SHA-256 指纹（instance），不泄露令牌本身。
 */
class McpApi(
    private val host: PluginHost,
    private val controlToken: String = "",
    private val onControlStop: () -> Unit = {},
) : HttpHandler {

    private var sessionId: String = UUID.randomUUID().toString()
    private val history = ArrayList<String>()
    private val historyLock = Any()

    @Volatile
    private var initialized = false

    override fun handle(request: HttpRequest): HttpResponse = route(request)

    private fun route(request: HttpRequest): HttpResponse = when (request.method) {
        // 不提供 CORS / 预检放行：浏览器页面不应该跨域调用本地 MCP 服务
        "OPTIONS" -> methodNotAllowed()
        "POST" -> when {
            request.path == CONTROL_STOP_PATH -> handleControlStop(request)
            isMcpPath(request.path) -> if (isAuthorized(request)) handleJsonRpcPost(request) else unauthorized()
            else -> notFound()
        }
        "GET" -> when {
            // /health 只暴露状态与 token 指纹，不回传明文 token，供本机运行时探测使用
            request.path == "/health" -> HttpResponse.json(200, healthJson().toString())
            isMcpPath(request.path) -> if (isAuthorized(request)) {
                HttpResponse.json(200, "{\"status\":\"ok\"}")
            } else {
                unauthorized()
            }
            else -> notFound()
        }
        "DELETE" -> if (request.path == "/mcp") {
            if (isAuthorized(request)) {
                sessionId = UUID.randomUUID().toString()
                HttpResponse.json(200, "{}")
            } else {
                unauthorized()
            }
        } else {
            notFound()
        }
        else -> methodNotAllowed()
    }

    private fun isMcpPath(path: String): Boolean =
        path == "/" || path == "/mcp" || path.startsWith("/mcp/")

    private fun notFound(): HttpResponse = HttpResponse.json(404, "{\"error\":\"not found\"}")

    private fun methodNotAllowed(): HttpResponse =
        HttpResponse.json(405, "{\"error\":\"method not allowed\"}")

    private fun unauthorized(): HttpResponse =
        HttpResponse.json(
            401,
            "{\"error\":\"unauthorized\"}",
            listOf("WWW-Authenticate" to "Bearer"),
        )

    /** 从 Authorization: Bearer、X-Mcp-Control-Token 或 ?token= 提取调用方令牌。 */
    private fun suppliedToken(request: HttpRequest): String {
        val auth = request.headers["authorization"].orEmpty().trim()
        if (auth.isNotEmpty()) {
            val parts = auth.split(' ', limit = 2)
            if (parts.size == 2 && parts[0].equals("Bearer", ignoreCase = true)) {
                return parts[1].trim()
            }
        }
        val control = request.headers["x-mcp-control-token"].orEmpty().trim()
        if (control.isNotEmpty()) return control
        return request.query["token"].orEmpty().trim()
    }

    /** 常量时间比较令牌，未配置 token（空）时一律拒绝。 */
    private fun isAuthorized(request: HttpRequest): Boolean {
        val supplied = suppliedToken(request)
        if (controlToken.isEmpty() || supplied.isEmpty()) return false
        return MessageDigest.isEqual(
            controlToken.toByteArray(Charsets.UTF_8),
            supplied.toByteArray(Charsets.UTF_8),
        )
    }

    private fun handleControlStop(request: HttpRequest): HttpResponse {
        if (!isAuthorized(request)) return unauthorized()
        return HttpResponse.json(
            200,
            "{\"status\":\"stopping\"}",
            afterSend = { onControlStop() },
        )
    }

    private fun healthJson(): JSONObject = JSONObject()
        .put("status", "ok")
        .put("initialized", initialized)
        .put("server", SERVER_NAME)
        .put("version", SERVER_VERSION)
        .put("instance", instanceFingerprint(controlToken))

    // ── JSON-RPC over POST /mcp ──────────────────────────────────

    private fun handleJsonRpcPost(request: HttpRequest): HttpResponse {
        val text = request.bodyText.trim()
        if (text.isEmpty()) return rpcHttpError(null, -32700, "Parse error: empty body")
        return try {
            if (text.startsWith("[")) handleBatch(text) else handleSingle(text)
        } catch (_: JSONException) {
            rpcHttpError(null, -32700, "Parse error: invalid JSON")
        }
    }

    private fun handleSingle(text: String): HttpResponse {
        val obj = JSONObject(text)
        val response = processObject(obj)
            ?: return HttpResponse.empty(202, listOf("Mcp-Session-Id" to sessionId))
        return HttpResponse.json(
            errorHttpStatus(response),
            response.toString(),
            listOf("Mcp-Session-Id" to sessionId),
        )
    }

    private fun handleBatch(text: String): HttpResponse {
        val arr = JSONArray(text)
        if (arr.length() == 0) return rpcHttpError(null, -32600, "Invalid Request: empty batch")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
            if (item == null) {
                out.put(errorResponse(null, -32600, "Invalid Request"))
            } else {
                processObject(item)?.let { out.put(it) }
            }
        }
        if (out.length() == 0) {
            return HttpResponse.empty(202, listOf("Mcp-Session-Id" to sessionId))
        }
        return HttpResponse.json(200, out.toString(), listOf("Mcp-Session-Id" to sessionId))
    }

    private fun errorHttpStatus(response: JSONObject): Int {
        val err = response.optJSONObject("error") ?: return 200
        val code = err.optInt("code", 0)
        return if (code == -32700 || code == -32600) 400 else 200
    }

    private fun rpcHttpError(id: Any?, code: Int, message: String): HttpResponse =
        HttpResponse.json(
            400,
            errorResponse(id, code, message).toString(),
            listOf("Mcp-Session-Id" to sessionId),
        )

    /** 处理单个 JSON-RPC 对象；通知（无 id）返回 null。 */
    private fun processObject(obj: JSONObject): JSONObject? {
        val hasId = obj.has("id") && !obj.isNull("id")
        val id: Any? = if (hasId) obj.get("id") else null
        if (obj.optString("jsonrpc") != "2.0") {
            return errorResponse(id, -32600, "Invalid Request: jsonrpc must be 2.0")
        }
        val method = obj.optString("method")
        if (method.isEmpty()) {
            return errorResponse(id, -32600, "Invalid Request: missing method")
        }
        if (!hasId) {
            if (method == "notifications/initialized") initialized = true
            return null
        }
        return try {
            val params = obj.optJSONObject("params") ?: JSONObject()
            val result = dispatch(method, params)
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        } catch (e: RpcException) {
            errorResponse(id, e.code, e.message ?: "error")
        } catch (e: JSONException) {
            errorResponse(id, -32603, "Internal error: " + (e.message ?: "JSON"))
        }
    }

    private fun errorResponse(id: Any?, code: Int, message: String): JSONObject {
        val err = JSONObject().put("code", code).put("message", message)
        val response = JSONObject().put("jsonrpc", "2.0").put("error", err)
        if (id == null) response.put("id", JSONObject.NULL) else response.put("id", id)
        return response
    }

    // ── MCP 方法 ────────────────────────────────────────────────

    private fun dispatch(method: String, params: JSONObject): Any = when (method) {
        "initialize" -> handleInitialize(params)
        "ping" -> JSONObject()
        "tools/list" -> JSONObject().put("tools", toolsJson())
        "tools/call" -> handleToolsCall(params)
        "resources/list" -> JSONObject().put("resources", resourcesJson())
        "resources/read" -> handleResourcesRead(params)
        else -> throw RpcException(-32601, "Method not found: $method")
    }

    private fun handleInitialize(params: JSONObject): JSONObject {
        val requested = params.optString("protocolVersion")
        val version = if (requested in SUPPORTED_PROTOCOL_VERSIONS) requested else DEFAULT_PROTOCOL_VERSION
        val capabilities = JSONObject()
            .put("tools", JSONObject())
            .put("resources", JSONObject())
        val serverInfo = JSONObject()
            .put("name", SERVER_NAME)
            .put("version", SERVER_VERSION)
        return JSONObject()
            .put("protocolVersion", version)
            .put("capabilities", capabilities)
            .put("serverInfo", serverInfo)
            .put("instructions", INSTRUCTIONS)
    }

    private fun tool(name: String, description: String, schema: JSONObject): JSONObject =
        JSONObject().put("name", name).put("description", description).put("inputSchema", schema)

    private fun schema(required: List<String>, vararg props: Pair<String, JSONObject>): JSONObject {
        val properties = JSONObject()
        for ((key, value) in props) properties.put(key, value)
        val req = JSONArray()
        for (item in required) req.put(item)
        return JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", req)
    }

    private fun stringProp(description: String): JSONObject =
        JSONObject().put("type", "string").put("description", description)

    private fun integerProp(description: String): JSONObject =
        JSONObject().put("type", "integer").put("description", description)

    private fun toolsJson(): JSONArray {
        val tools = JSONArray()
        tools.put(
            tool(
                "evaluate",
                "Evaluate a Giac mathematical expression (calculus, algebra, linear algebra, " +
                    "number theory, special functions and more). Use Giac syntax: function calls with " +
                    "parentheses, e.g. integrate(x^2, x), solve(x^2-5*x+6=0, x), det([[1,2],[3,4]]), evalf(pi, 20).",
                schema(
                    listOf("expression"),
                    "expression" to stringProp("The Giac expression to evaluate"),
                ),
            ),
        )
        tools.put(
            tool(
                "differentiate",
                "Differentiate an expression with respect to a variable (Giac diff).",
                schema(
                    listOf("expression", "variable"),
                    "expression" to stringProp("Expression to differentiate, e.g. x^3*sin(x)"),
                    "variable" to stringProp("Variable of differentiation, e.g. x"),
                ),
            ),
        )
        tools.put(
            tool(
                "integrate",
                "Integrate an expression. Omit lower and upper for an indefinite integral; " +
                    "provide both for a definite integral (Giac integrate).",
                schema(
                    listOf("expression", "variable"),
                    "expression" to stringProp("Expression to integrate, e.g. x^2"),
                    "variable" to stringProp("Variable of integration, e.g. x"),
                    "lower" to stringProp("Lower bound (optional; omit for indefinite integral)"),
                    "upper" to stringProp("Upper bound (optional; omit for indefinite integral)"),
                ),
            ),
        )
        tools.put(
            tool(
                "solve",
                "Solve an equation or system of equations symbolically (Giac solve). " +
                    "Use = for equations, e.g. x^2-5*x+6=0.",
                schema(
                    listOf("equation", "variable"),
                    "equation" to stringProp("Equation to solve, e.g. x^2-5*x+6=0"),
                    "variable" to stringProp("Variable to solve for, e.g. x"),
                ),
            ),
        )
        tools.put(
            tool(
                "simplify",
                "Simplify a mathematical expression algebraically (Giac simplify).",
                schema(
                    listOf("expression"),
                    "expression" to stringProp("Expression to simplify, e.g. sin(x)^2+cos(x)^2"),
                ),
            ),
        )
        tools.put(
            tool(
                "numeric",
                "Evaluate an expression numerically to the given number of significant digits (Giac evalf).",
                schema(
                    listOf("expression"),
                    "expression" to stringProp("Expression to compute numerically, e.g. pi"),
                    "precision" to integerProp("Number of significant digits (1..100, default 16)"),
                ),
            ),
        )
        return tools
    }

    private fun resourcesJson(): JSONArray {
        val resources = JSONArray()
        resources.put(
            JSONObject()
                .put("uri", "history://recent")
                .put("name", "Recent MCP Evaluations")
                .put("mimeType", "application/json")
                .put("description", "最近通过 MCP evaluate 求值的表达式与结果（最多 100 条）"),
        )
        return resources
    }

    private fun handleResourcesRead(params: JSONObject): JSONObject {
        val uri = params.optString("uri")
        val contents = JSONArray()
        when (uri) {
            "history://recent" -> {
                val arr = JSONArray()
                synchronized(historyLock) {
                    for (entry in history) arr.put(entry)
                }
                contents.put(
                    JSONObject()
                        .put("uri", uri)
                        .put("mimeType", "application/json")
                        .put("text", arr.toString(2)),
                )
            }
            else -> throw RpcException(-32602, "Unknown resource URI: $uri")
        }
        return JSONObject().put("contents", contents)
    }

    // ── 工具调用 ────────────────────────────────────────────────

    private data class ToolOutcome(val text: String, val isError: Boolean)

    private fun handleToolsCall(params: JSONObject): JSONObject {
        val name = params.optString("name")
        if (name !in TOOL_NAMES) throw RpcException(-32602, "Unknown tool: $name")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        val outcome = try {
            runTool(name, args)
        } catch (e: RpcException) {
            throw e
        } catch (t: Throwable) {
            ToolOutcome("Error: " + (t.message ?: t.javaClass.simpleName), true)
        }
        val content = JSONArray()
        content.put(JSONObject().put("type", "text").put("text", outcome.text))
        val result = JSONObject().put("content", content)
        if (outcome.isError) result.put("isError", true)
        return result
    }

    private fun requiredString(args: JSONObject, key: String): String {
        if (!args.has(key) || args.isNull(key)) {
            throw RpcException(-32602, "Missing required argument: $key")
        }
        val raw = args.get(key)
        val text = when (raw) {
            is String -> raw
            JSONObject.NULL -> throw RpcException(-32602, "Missing required argument: $key")
            else -> raw.toString()
        }.trim()
        if (text.isEmpty()) throw RpcException(-32602, "Argument $key must not be empty")
        return text
    }

    private fun outcome(text: String): ToolOutcome =
        ToolOutcome(text, text.startsWith("Error:") || text.startsWith("错误:"))

    private fun evalRaw(command: String): String = try {
        val out = host.evaluate(command)
        if (out.isBlank()) "Error: empty result" else out
    } catch (t: Throwable) {
        "Error: " + (t.message ?: t.javaClass.simpleName)
    }

    private fun evalWithHistory(expression: String): String {
        val out = evalRaw(expression)
        synchronized(historyLock) {
            if (history.size >= HISTORY_LIMIT) history.removeAt(0)
            history.add("$expression → $out")
        }
        return out
    }

    private fun runTool(name: String, args: JSONObject): ToolOutcome = when (name) {
        "evaluate" -> {
            val expr = requiredString(args, "expression")
            outcome(evalWithHistory(expr))
        }
        "differentiate" -> {
            val expr = requiredString(args, "expression")
            val variable = requiredString(args, "variable")
            outcome(evalRaw("diff($expr, $variable)"))
        }
        "integrate" -> {
            val expr = requiredString(args, "expression")
            val variable = requiredString(args, "variable")
            // 批次 93：Android 的 optString 对 JSONObject.NULL 返回字符串 "null"（JVM org.json 才返回 fallback），
            // 显式 null 的可选参数必须先 isNull 判掉，否则会拼出 integrate(..., null, null)。
            val lower = if (args.isNull("lower")) "" else args.optString("lower", "").trim()
            val upper = if (args.isNull("upper")) "" else args.optString("upper", "").trim()
            // 批次 92：只给一个限会静默按不定积分算，AI 客户端容易误当定积分结果。
            if (lower.isNotEmpty() != upper.isNotEmpty()) {
                throw RpcException(-32602, "lower 和 upper 必须同时提供（定积分）或都不提供（不定积分）")
            }
            val command = if (lower.isNotEmpty() && upper.isNotEmpty()) {
                "integrate($expr, $variable, $lower, $upper)"
            } else {
                "integrate($expr, $variable)"
            }
            outcome(evalRaw(command))
        }
        "solve" -> {
            val equation = requiredString(args, "equation")
            val variable = requiredString(args, "variable")
            outcome(evalRaw("solve($equation, $variable)"))
        }
        "simplify" -> {
            val expr = requiredString(args, "expression")
            outcome(evalRaw("simplify($expr)"))
        }
        "numeric" -> {
            val expr = requiredString(args, "expression")
            val precision = args.optInt("precision", 16).coerceIn(1, 100)
            outcome(evalRaw("evalf($expr, $precision)"))
        }
        else -> throw RpcException(-32602, "Unknown tool: $name")
    }

    companion object {
        const val SERVER_NAME = "cal-mcp"
        const val SERVER_VERSION = "1.0.2"
        const val DEFAULT_PROTOCOL_VERSION = "2025-03-26"
        const val CONTROL_STOP_PATH = "/__control/stop"
        private const val HISTORY_LIMIT = 100

        /** 健康检查里的实例指纹：token 的 SHA-256（十六进制），避免 /health 泄露明文 token。 */
        internal fun instanceFingerprint(token: String): String {
            if (token.isEmpty()) return ""
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(token.toByteArray(Charsets.UTF_8))
            val hex = "0123456789abcdef"
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                sb.append(hex[v ushr 4]).append(hex[v and 0x0F])
            }
            return sb.toString()
        }

        val SUPPORTED_PROTOCOL_VERSIONS: Set<String> = setOf("2024-11-05", "2025-03-26", "2025-06-18")
        val TOOL_NAMES: List<String> = listOf(
            "evaluate",
            "differentiate",
            "integrate",
            "solve",
            "simplify",
            "numeric",
        )

        private const val INSTRUCTIONS =
            "计算器 MCP 服务器：只读 + 求值。表达式使用 Giac 语法，例如 integrate(x^2, x)、" +
                "solve(x^2-5*x+6=0, x)、evalf(pi, 20)。工具：evaluate / differentiate / integrate / " +
                "solve / simplify / numeric；资源：history://recent。"
    }
}
