package com.nonvioce.cal

import android.util.Log
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.SymjaApproxFormatter
import com.nonvioce.cal.parity.SymjaScientific
import com.nonvioce.cal.parity.preserveImaginaryPowerInTex
import com.nonvioce.cal.parity.preserveNegativeSignInTex
import com.nonvioce.cal.tools.SymjaEvalPool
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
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
    private const val PREVIEW_TIMEOUT_MS = 3_000L
    private const val IMPORT_TIMEOUT_MS = 5_000L
    private const val MAX_SESSION_CHARS = 1_000_000
    private const val TEX_MAX_TEXT = 2000

    /** 近似位数默认值与 Dart `AppSettings.defaultApproxDigits` 一致（10）。 */
    private const val APPROX_DIGITS = AppSettings.DEFAULT_APPROX_DIGITS

    /** 批次 32：与工具层共用 [SymjaEvalPool] 的唯一 worker 线程与 ExprEvaluator。 */
    private val worker: ExecutorService get() = SymjaEvalPool.kernelExecutor

    /**
     * 求值器只在共享 worker 线程访问。超时后旧求值可能仍占着脏状态，
     * [resetEvaluator] 会委托共享池置空，下一次访问重建一个干净的 ExprEvaluator。
     */
    private fun evaluator(): ExprEvaluator = SymjaEvalPool.kernelEvaluator()
    private fun resetEvaluator() {
        SymjaEvalPool.resetKernelEvaluator()
        Thread.interrupted()
    }

    private val integerLiteral = Regex("^-?\\d+$")
    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /** 上一次「用户可见」的求值结果，供 `%`（ANS）使用。只在 worker 线程读写。 */
    private var lastOutput: String? = null

    /** 预览请求令牌：只跑最新一次预览，非预览请求会作废排队中的旧预览。 */
    private val previewToken = AtomicLong(0L)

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
        val token = previewToken.incrementAndGet()
        worker.execute {
            if (preview && token != previewToken.get()) return@execute
            Thread.interrupted()
            val timeoutMs = if (preview) PREVIEW_TIMEOUT_MS else TIMEOUT_MS
            val result = try {
                evaluateBlocking(expr, approximate, preview, approxDigits, timeoutMs)
            } catch (t: Throwable) {
                failure(t)
            }
            // 运行期间若已有更新的预览/正式求值提交，旧预览结果直接丢弃不回调。
            if (preview && token != previewToken.get()) return@execute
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
        timeoutMs: Long = TIMEOUT_MS,
    ): Result {
        val prepared = SymjaScientific.normalize(
            lastOutput?.let {
                percent.replace(expr, Matcher.quoteReplacement("($it)"))
            } ?: expr,
        )

        val t0 = System.nanoTime()
        val exact = evalOnce(prepared, timeoutMs = timeoutMs)

        // 两段式统一走 SymjaMode.twoStage（与 Dart 版 SymjaSession._evalWithMode 同口径）：
        // 精确结果先拿到；只有「开了近似 + 无赋值 + 结果是纯数值」才发起第二段；
        // 第二段失败/非 ok 时保留精确结果。整数值直接跳过，避免 2 变成 2.0。
        val result = if (exact.ok && !integerLiteral.matches(exact.text.orEmpty().trim())) {
            SymjaMode.twoStage(
                expr = prepared,
                approximate = approximate,
                digits = approxDigits,
                evalExact = { exact },
                evalApprox = { command ->
                    val second = evalOnce(command, approxDigits, timeoutMs)
                    if (second.ok) {
                        second
                    } else {
                        throw IllegalStateException(second.error ?: "近似第二段失败")
                    }
                },
                textOf = { it.text.orEmpty() },
            )
        } else {
            exact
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
    private fun evalOnce(
        command: String,
        approxDigits: Int? = null,
        timeoutMs: Long = TIMEOUT_MS,
    ): Result {
        val value: IExpr? = evaluator().evaluateWithTimeout(
            command, timeoutMs, TimeUnit.MILLISECONDS, true, null,
        )
        // Symja 3.2.0 的真实超时返回 S.$Aborted（不是 null）；两者都按超时处理。
        if (value == null || value.toString() == "\$Aborted") {
            // 超时/取消后旧引擎可能仍在变异共享状态，重建求值器并清掉中断标记。
            resetEvaluator()
            return Result(
                ok = false,
                error = "求值超时或被取消（${timeoutMs}ms）",
            )
        }
        val formatted = if (approxDigits != null) SymjaApproxFormatter.format(value, approxDigits) else null
        val text = formatted ?: value.toString()
        return Result(
            ok = true,
            text = text,
            // 近似结果用格式化后的文本展示：Symja 对同一 IExpr 生成的 TeX 仍是
            // 6 位短文本，若继续渲染 TeX 会把已补足的小数位数盖掉。
            tex = if (formatted != null || text.length > TEX_MAX_TEXT) {
                null
            } else {
                preserveImaginaryPowerInTex(text, preserveNegativeSignInTex(text, toTex(value)))
            },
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
        previewToken.incrementAndGet()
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
        previewToken.incrementAndGet()
        worker.execute {
            Thread.interrupted()
            val result = try {
                // 真机上 ClearAll["Global`*"] 会报参数不是 symbol；只清有赋值的用户符号
                // （过滤掉符号表里没有值的占位符号与内置符号），逐个 Clear[name]。
                val ctx = evaluator().evalEngine.context
                val symbols = ctx.entrySet()
                    .filter { !it.key.startsWith("$") && it.value.hasAssignedSymbolValue() }
                    .map { it.key to it.value }
                val failures = ArrayList<String>()
                for ((name, sym) in symbols) {
                    try {
                        sym.clearValue()
                        // 旧实现直接 evaluator().evaluate("Clear[$name]") 无超时，已改为带超时求值。
                        val cleared = evaluator().evaluateWithTimeout(
                            "Clear[$name]", TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null,
                        )
                        if (cleared == null || cleared.toString() == "\$Aborted") {
                            resetEvaluator()
                            failures.add("$name 超时（${TIMEOUT_MS}ms）")
                            break
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "清除符号 $name 失败", t)
                        failures.add("$name: ${t.javaClass.simpleName}")
                    }
                }
                if (failures.isEmpty()) {
                    Result(ok = true)
                } else {
                    Result(ok = false, error = "清除变量失败：" + failures.joinToString("; "))
                }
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
                    SymjaScientific.normalize(expr), timeoutMs, TimeUnit.MILLISECONDS, true, null,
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
                    SymjaScientific.normalize(expr), timeoutMs, TimeUnit.MILLISECONDS, true, null,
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

    // ------------------------------------------------------------------ 会话 defs 导出 / 恢复（批次 32）

    /**
     * 导出当前会话里的赋值与函数定义（每条都能重新求值回灌）。
     * 与旧 Flutter SymjaBridge 同口径：用 ISymbol.fullDefinitionToString() 覆盖
     * `a = 5` 与 `f[x_] := x^2`；不用 Save/Get（真机上失效的 IOFunctions 同族）。
     */
    fun exportDefsSync(): List<String> {
        val future = try {
            worker.submit<List<String>> {
                Thread.interrupted()
                val out = ArrayList<String>()
                var total = 0
                for (entry in evaluator().evalEngine.context.entrySet()) {
                    if (entry.key.startsWith("$")) continue
                    val d = try {
                        entry.value.fullDefinitionToString()
                    } catch (t: Throwable) {
                        null
                    }?.trim() ?: continue
                    if (d.isEmpty()) continue
                    if (total + d.length > MAX_SESSION_CHARS) continue
                    total += d.length
                    out.add(d)
                }
                out
            }
        } catch (t: Throwable) {
            Log.w(TAG, "导出会话定义失败", t)
            return emptyList()
        }
        return try {
            future.get(10, TimeUnit.SECONDS)
        } catch (t: Throwable) {
            future.cancel(false)
            Log.w(TAG, "等待会话定义导出超时", t)
            emptyList()
        }
    }

    /**
     * 回灌会话定义：单条失败/超时不影响其它条，返回（成功条数, 失败明细）。
     * 每条都走 evaluateWithTimeout，存档内容不可信，避免一条卡死占住共享 worker。
     */
    fun importDefsSync(defs: List<String>): Pair<Int, List<String>> {
        if (defs.isEmpty()) return 0 to emptyList()
        val future = try {
            worker.submit<Pair<Int, List<String>>> {
                Thread.interrupted()
                var applied = 0
                val failed = ArrayList<String>()
                for (d in defs) {
                    try {
                        val r = evaluator().evaluateWithTimeout(
                            d, IMPORT_TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null,
                        )
                        if (r == null || r.toString() == "\$Aborted") {
                            resetEvaluator()
                            failed.add("$d  ⟵ 超时（${IMPORT_TIMEOUT_MS}ms）")
                        } else {
                            applied++
                        }
                    } catch (t: Throwable) {
                        failed.add("$d  ⟵ ${t.javaClass.simpleName}")
                    }
                }
                applied to failed
            }
        } catch (t: Throwable) {
            Log.w(TAG, "提交会话定义恢复失败", t)
            return 0 to defs.map { "$it  ⟵ ${t.javaClass.simpleName}" }
        }
        return try {
            future.get()
        } catch (t: Throwable) {
            future.cancel(false)
            Log.w(TAG, "等待会话定义恢复失败", t)
            0 to defs.map { "$it  ⟵ ${t.javaClass.simpleName}" }
        }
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
