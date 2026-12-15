package com.nonvioce.cal

import android.util.Log
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.SymjaApproxFormatter
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import org.matheclipse.core.interfaces.IAST
import org.matheclipse.core.interfaces.IExpr
import org.matheclipse.core.interfaces.INum
import org.matheclipse.core.interfaces.ISymbol
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.regex.Matcher

/**
 * Symja 直连层（不再走 MethodChannel）。
 *
 * 两条硬约束沿用 main 的 SymjaBridge：
 *  1. ExprEvaluator / EvalEngine **非线程安全**，所有求值必须在一条专用线程上串行；
 *  2. evaluator 的构造也放在工作线程（`by lazy` 首次访问 == 首次求值 == 在 worker 上）。
 *
 * 批次 0 的已知简化：
 *  · 「近似」直接求 `N[expr, 15]`，而不是 main 的「先精确、仅数值结果再近似」；
 *    符号结果在近似模式下的语义差异记在 docs/ARCHITECTURE.md，批次 1 补齐。
 *  · TeX 只生成字符串、不渲染（渲染在批次 1 的自绘 Canvas）。
 */
object SymjaEngine {

    private const val TAG = "SymjaEngine"
    private const val TIMEOUT_MS = 15_000L
    private const val TEX_MAX_TEXT = 2000

    /** 近似位数默认值与 Dart `AppSettings.defaultApproxDigits` 一致（10）。 */
    private const val APPROX_DIGITS = AppSettings.DEFAULT_APPROX_DIGITS

    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "symja-worker") }

    /**
     * 求值器只在 worker 线程访问。超时后旧求值可能仍占着脏状态，[evalOnce] 会把它置空，
     * 下一次访问重建一个干净的 ExprEvaluator，保证后续任务不会叠在超时计算上。
     */
    @Volatile
    private var evaluatorRef: ExprEvaluator? = null
    private fun evaluator(): ExprEvaluator =
        evaluatorRef ?: ExprEvaluator(false, 100.toShort()).also { evaluatorRef = it }
    private fun resetEvaluator() {
        evaluatorRef = null
        Thread.interrupted()
    }

    private val integerLiteral = Regex("^-?\\d+$")
    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /** 上一次「用户可见」的求值结果，供 `%`（ANS）使用。只在 worker 线程读写。 */
    private var lastOutput: String? = null

    private val percent = Regex("(?<![A-Za-z0-9_])%(?![A-Za-z0-9_])")

    data class Result(
        val ok: Boolean,
        val text: String? = null,
        val tex: String? = null,
        val error: String? = null,
        val elapsedMs: Long = 0,
    )

    /**
     * 异步求值；[callback] 在 **worker 线程**回调，调用方自行 post 到主线程。
     * [preview] 为 true 时不更新 `%`（实时预览不该顶掉 ANS）。
     */
    fun evaluateAsync(
        expr: String,
        approximate: Boolean,
        preview: Boolean,
        approxDigits: Int = APPROX_DIGITS,
        callback: (Result) -> Unit,
    ) {
        worker.execute {
            Thread.interrupted()
            val result = try {
                evaluateBlocking(expr, approximate, preview, approxDigits)
            } catch (t: Throwable) {
                failure(t)
            }
            invokeCallback(callback, result)
        }
    }

    /** 回调运行在 worker 线程；回调自身抛出不能击杀进程。 */
    private inline fun <T> invokeCallback(callback: (T) -> Unit, value: T) {
        try {
            callback(value)
        } catch (t: Throwable) {
            Log.e(TAG, "回调失败", t)
        }
    }

    private fun evaluateBlocking(
        expr: String,
        approximate: Boolean,
        preview: Boolean,
        approxDigits: Int = APPROX_DIGITS,
    ): Result {
        val prepared = lastOutput?.let {
            percent.replace(expr, Matcher.quoteReplacement("($it)"))
        } ?: expr

        val t0 = System.nanoTime()
        val exact = evalOnce(prepared)

        // 两段式（与 Dart 版 SymjaSession._evalWithMode 对齐）：
        //   · 精确结果先拿到；
        //   · 只有「开了近似 + 无赋值 + 结果是纯数值」才发起第二段；
        //   · 第二段失败/非 ok 时保留精确结果 —— 近似不能把算对的结果弄丢。
        var result = exact
        if (exact.ok &&
            SymjaMode.shouldApplyApproximation(prepared, approximate) &&
            SymjaMode.isApproximableResultText(exact.text.orEmpty()) &&
            !integerLiteral.matches(exact.text.orEmpty().trim())
        ) {
            val second = try {
                evalOnce(
                    SymjaMode.approximateResultExpr(exact.text.orEmpty(), approxDigits),
                    approxDigits,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "近似第二段失败，保留精确结果", t)
                null
            }
            // 第二段只有真正落到纯数值才采用，防止符号结果被 N[Round[...]] 改坏。
            if (second != null && second.ok &&
                SymjaMode.isNumericResultText(second.text.orEmpty())
            ) {
                result = second
            }
        }

        if (!preview && result.text != null) lastOutput = result.text
        val elapsed = (System.nanoTime() - t0) / 1_000_000
        return result.copy(elapsedMs = elapsed)
    }

    /**
     * 跑一次表达式，只算 Result（不更新 `%`、不计时）。
     * [approxDigits] 非空时按该小数位格式化数值结果：Symja 的 `toString()` 只给
     * 约 6 位有效数字（实测 `N[Round[Log[9], …]]` 显示 `2.19722`），近似模式必须
     * 用 `INum.doubleValue()` 再按 `BigDecimal` 截位，才能兑现设置里的位数。
     */
    private fun evalOnce(command: String, approxDigits: Int? = null): Result {
        val value: IExpr? = evaluator().evaluateWithTimeout(
            command, TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null,
        )
        if (value == null) {
            // 超时/取消后旧引擎可能仍在变异共享状态，重建求值器并清掉中断标记。
            resetEvaluator()
            return Result(
                ok = false,
                error = "求值超时或被取消（${TIMEOUT_MS}ms）",
            )
        }
        val formatted = if (approxDigits != null) SymjaApproxFormatter.format(value, approxDigits) else null
        val text = formatted ?: value.toString()
        return Result(
            ok = true,
            text = text,
            // 近似结果用格式化后的文本展示：Symja 对同一 IExpr 生成的 TeX 仍是
            // 6 位短文本，若继续渲染 TeX 会把已补足的小数位数盖掉。
            tex = if (formatted != null || text.length > TEX_MAX_TEXT) null else toTex(value),
        )
    }

    /** 用 TeXFormFactory 直接转换，零副作用（不要用 evaluate(TeXForm[..])，会覆盖 `%`）。 */
    private fun toTex(expr: IExpr): String? = try {
        val sb = StringBuilder()
        if (texFactory.convert(sb, expr)) sb.toString() else null
    } catch (t: Throwable) {
        Log.w(TAG, "TeX 生成失败，退回纯文本", t)
        null
    }

    private fun failure(t: Throwable): Result {
        Log.e(TAG, "Symja 求值失败", t)
        val sb = StringBuilder()
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth < 6) {
            if (depth > 0) sb.append("\n   ⟵ ")
            sb.append(c.javaClass.simpleName)
            c.message?.let { sb.append(": ").append(it) }
            c = c.cause
            depth++
        }
        var root: Throwable? = t
        while (root?.cause != null) root = root.cause
        root?.stackTrace?.firstOrNull {
            it.className.startsWith("org.matheclipse") || it.className.startsWith("org.apache")
        }?.let { sb.append("\n   at ").append(it) }
        return Result(ok = false, error = sb.toString())
    }

    // ------------------------------------------------------------------ 控制台支持（批次 5）

    /** 删除单个变量（`Clear[name]`）。同样在 worker 线程串行执行。 */
    fun clearVariableAsync(name: String, callback: (Result) -> Unit) {
        worker.execute {
            Thread.interrupted()
            val result = try {
                val r = evaluateBlocking("Clear[$name]", approximate = false, preview = true)
                if (r.ok) Result(ok = true, text = null, tex = null, elapsedMs = r.elapsedMs) else r
            } catch (t: Throwable) {
                failure(t)
            }
            invokeCallback(callback, result)
        }
    }

    /** 清空全部用户变量 + 重置 `%`（控制台 reset）。 */
    fun clearAllAsync(callback: (Result) -> Unit) {
        worker.execute {
            Thread.interrupted()
            val result = try {
                // 真机上 ClearAll["Global`*"] 会报参数不是 symbol；只清有赋值的用户符号
                // （过滤掉符号表里没有值的占位符号与内置符号），逐个 Clear[name]。
                val ctx = evaluator().evalEngine.context
                val symbols = ctx.entrySet()
                    .filter { !it.key.startsWith("$") && it.value.hasAssignedSymbolValue() }
                    .map { it.key to it.value }
                for ((name, sym) in symbols) {
                    try {
                        sym.clearValue()
                        evaluator().evaluate("Clear[$name]")
                    } catch (t: Throwable) {
                        Log.w(TAG, "清除符号 $name 失败", t)
                    }
                }
                Result(ok = true)
            } catch (t: Throwable) {
                failure(t)
            }
            if (result.ok) lastOutput = null
            invokeCallback(callback, result)
        }
    }

    /**
     * 列出当前全局变量与值（控制台 vars）。
     * 枚举符号表（同 Flutter SymjaBridge.variables）；不用 Names["Global`*"]，
     * 该 builtin 在真机上原样返回未求值。失败时回退为空列表，绝不崩溃。
     */
    fun variablesAsync(callback: (List<Pair<String, String>>) -> Unit) {
        worker.execute {
            Thread.interrupted()
            val out = try {
                // 与 variablesSync / Flutter SymjaBridge.variables 同源：枚举符号表。
                // Names["Global`*"] 在真机上原样返回未求值，不能用。
                globalSymbols()
                    .map { (name, sym) -> name to sym.assignedValue().toString() }
                    .sortedBy { it.first }
            } catch (t: Throwable) {
                Log.w(TAG, "读取变量列表失败，按空处理", t)
                emptyList()
            }
            invokeCallback(callback, out)
        }
    }

    // ------------------------------------------------------------------ 同步入口（MCP 服务器，批次 7）

    /**
     * 同步求值：字符串进、字符串出，给 MCP 服务器（NanoHTTPD 线程）阻塞调用。
     * 与 Flutter `SymjaBridge.evaluateSync` 语义一致：**不更新 lastOutput**，
     * MCP 调用不会顶掉用户在界面上按 ANS 得到的结果。
     */
    fun evaluateSync(expr: String, timeoutMs: Long = TIMEOUT_MS): String {
        val f = worker.submit<String> {
            Thread.interrupted()
            try {
                val r = evaluator().evaluateWithTimeout(
                    expr, timeoutMs, TimeUnit.MILLISECONDS, true, null,
                )
                if (r == null) {
                    resetEvaluator()
                    "Error: 求值超时（${timeoutMs}ms）或被取消"
                } else {
                    r.toString()
                }
            } catch (t: Throwable) {
                "Error: " + (failure(t).error ?: t.toString())
            }
        }
        return try {
            f.get(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            // 不中断共享 worker：内层 evaluateWithTimeout 已限时，中断会污染后续求值。
            "Error: " + t.javaClass.simpleName
        }
    }

    /**
     * 求值一个绘图表达式，并把 Symja 返回的 `Graphics` 表达式树转成 JSON：
     * `{"type":"plot","elements":[...],"options":{...}}`。
     * 不是 Graphics 就原样返回（与 Flutter `SymjaBridge.plotSync` 一致）。
     */
    fun plotSync(expr: String, timeoutMs: Long = TIMEOUT_MS): String {
        val f = worker.submit<String> {
            Thread.interrupted()
            try {
                val r = evaluator().evaluateWithTimeout(
                    expr, timeoutMs, TimeUnit.MILLISECONDS, true, null,
                )
                if (r == null) {
                    resetEvaluator()
                    "Error: 绘图超时（${timeoutMs}ms）或被取消"
                } else {
                    graphicsToJson(r) ?: r.toString()
                }
            } catch (t: Throwable) {
                "Error: " + (failure(t).error ?: t.toString())
            }
        }
        return try {
            f.get(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            "Error: " + t.javaClass.simpleName
        }
    }

    /** 同步取当前全局变量文本，一行一个 `名字 = 值`。 */
    fun variablesSync(): String {
        val f = worker.submit<String> {
            Thread.interrupted()
            try {
                globalSymbols().joinToString("\n") { (n, s) -> "$n = ${s.assignedValue()}" }
            } catch (t: Throwable) {
                "Error: " + (failure(t).error ?: t.toString())
            }
        }
        return try {
            f.get(10, TimeUnit.SECONDS)
        } catch (t: Throwable) {
            "Error: " + t.javaClass.simpleName
        }
    }

    /**
     * 枚举 Global` 上下文里有值的符号。
     * 沿用 Flutter SymjaBridge 的实测结论：Names 属于 IOFunctions，真机上可能原样
     * 返回未求值；直接读 Context.entrySet() 零求值、不依赖 builtin、不污染 `%`。
     */
    private fun globalSymbols(): List<Pair<String, ISymbol>> {
        val out = ArrayList<Pair<String, ISymbol>>()
        val ctx = evaluator().evalEngine.context
        for (entry in ctx.entrySet()) {
            val name = entry.key
            if (name.startsWith("$")) continue
            val sym = entry.value
            if (sym.hasAssignedSymbolValue()) out.add(name to sym)
        }
        return out
    }

    /** 把 `Graphics(...)` 表达式树转成 JSON；不是 Graphics 返回 null。 */
    private fun graphicsToJson(g: IExpr): String? {
        if (g !is IAST || !g.head().toString().equals("Graphics", ignoreCase = true)) return null
        if (g.size() < 2) return null
        val primitives = g.get(1)
        if (primitives !is IAST) return null

        var color: String? = null
        val elements = JSONArray()
        for (p in primitives) {
            if (p !is IAST) continue
            when (p.head().toString()) {
                "RGBColor" -> color = rgbToHex(p)

                "Line" -> pointsOf(p)?.let {
                    elements.put(
                        JSONObject()
                            .put("type", "line")
                            .put("color", color ?: "#000000")
                            .put("points", it),
                    )
                }

                "Point" -> pointsOf(p)?.let {
                    elements.put(
                        JSONObject()
                            .put("type", "point")
                            .put("color", color ?: "#000000")
                            .put("points", it),
                    )
                }
            }
        }

        val options = JSONObject()
        for (i in 2 until g.size()) {
            val rule = g.get(i)
            if (rule is IAST && rule.head().toString() == "Rule" && rule.size() >= 3) {
                options.put(rule.get(1).toString(), rule.get(2).toString())
            }
        }

        return JSONObject()
            .put("type", "plot")
            .put("elements", elements)
            .put("options", options)
            .toString()
    }

    /** `Line[{{x,y},...}]` / `Point[{...}]` 里的坐标列表。 */
    private fun pointsOf(prim: IAST): JSONArray? {
        if (prim.size() < 2) return null
        val list = prim.get(1)
        if (list !is IAST) return null
        val out = JSONArray()
        for (pt in list) {
            if (pt !is IAST || pt.size() < 3) continue
            val x = pt.get(1).asDouble() ?: continue
            val y = pt.get(2).asDouble() ?: continue
            out.put(JSONArray().put(x).put(y))
        }
        return if (out.length() == 0) null else out
    }

    private fun rgbToHex(c: IAST): String? {
        if (c.size() < 4) return null
        val r = c.get(1).asDouble() ?: return null
        val g = c.get(2).asDouble() ?: return null
        val b = c.get(3).asDouble() ?: return null
        return String.format(
            Locale.US,
            "#%02X%02X%02X",
            (r * 255).toInt().coerceIn(0, 255),
            (g * 255).toInt().coerceIn(0, 255),
            (b * 255).toInt().coerceIn(0, 255),
        )
    }

    /** 数值表达式转 double；非数值（ComplexInfinity、符号等）返回 null。 */
    private fun IExpr.asDouble(): Double? = try {
        if (this is INum) doubleValue() else toString().toDoubleOrNull()
    } catch (t: Throwable) {
        null
    }
}
