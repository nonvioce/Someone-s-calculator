package com.nonvioce.cal

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.matheclipse.core.basic.Config
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import org.matheclipse.core.interfaces.IAST
import org.matheclipse.core.interfaces.IExpr
import org.matheclipse.core.interfaces.INum
import org.matheclipse.core.interfaces.ISymbol
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Symja 的唯一入口。字符串进、结构化结果出。
 *
 * ============================ 两条硬约束 ============================
 *
 *  1. ExprEvaluator / EvalEngine **非线程安全**。实测 2 线程 x 20 次并发调用同一个
 *     evaluator 得到 30/40 次异常；4 线程 x 60 次时直接空转卡死（399% CPU，7 分钟不返回）。
 *     => 所有求值必须在**一条专用线程**上串行执行。
 *
 *  2. EvalEngine.set() 写的是 ThreadLocal，所以 evaluator 的构造也放在工作线程上
 *     （`by lazy` 保证"首次访问 == 首次求值 == 在 worker 线程上"）。
 *     注：这条是**预防性**的，BridgeModel 实测没能复现"构造线程不对"导致的失败。
 *
 * ============================ 两个实测踩到的坑 ============================
 *
 *  A. **生成 TeX 不能用 evaluator.evaluate(F.TeXForm(expr))**。
 *     那是一次真实求值，会把 `%` 覆盖成 TeX 字符串 —— 用户渲染完结果再按 Ans
 *     会拿到 `\frac{{x}^{3}}{3}` 这种乱码。实测见 symja-verify/Probe3.java。
 *     => 用 TeXFormFactory 直接转换，零副作用。
 *
 *  B. **任何 eval() 都会污染 `%`**，所以 `%` 不能依赖 Symja 原生行为（内部调用
 *     Names/Clear 之类会把 `%` 顶掉）。保存/还原 $ans 也无效（实测 Probe4 ②）。
 *     => `%` 由我们自己替换（这也是 Ijs 的做法），语义显式可控。
 */
object SymjaBridge {

    private const val TAG = "SymjaBridge"

    /** 结果文本超过这个长度就不生成 TeX（大列表/大矩阵没意义，还慢）。 */
    private const val TEX_MAX_TEXT = 2000

    /** 存档里所有定义加起来的上限，防止异常巨大的定义把文件撑爆。 */
    private const val MAX_SESSION_CHARS = 100_000

    /**
     * 回灌存档时单条定义的超时。
     *
     * 比界面求值（15s）短：回灌是批量操作，一条卡住整批都等着；而存档里的
     * 语句绝大多数是 `a = 5` / `f(x_) := x^2 + 1` 这种秒回的。
     */
    private const val IMPORT_TIMEOUT_MS = 5_000L

    /** 单独出现的 % 才当"上一次结果"；`50%` 这种百分号不受影响。 */
    private val PERCENT = Regex("(?<![A-Za-z0-9_])%(?![A-Za-z0-9_])")

    init {
        Config.FILESYSTEM_ENABLED = true   // Save/Get 需要
    }

    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "symja-worker") }
    private val main = Handler(Looper.getMainLooper())
    private val running = ConcurrentHashMap<Long, Future<*>>()

    private val evaluator: ExprEvaluator by lazy { ExprEvaluator(false, 100.toShort()) }
    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /** 上一次「用户可见」的求值结果，供 `%` 使用。只在 worker 线程上读写。 */
    private var lastOutput: String? = null

    // ------------------------------------------------------------------ 调度

    /**
     * 所有对外操作都走这里：单线程串行 + 结果回主线程。
     *
     * 在 [done]（主线程）里移除 running 项是安全的：dispatch 只在主线程被
     * MethodChannel 调用，而 main.post 的回调必然在当前调用栈展开之后才执行，
     * 所以此时 `running[taskId] = f` 一定已经执行过了。
     */
    private fun dispatch(
        taskId: Long,
        work: () -> Map<String, Any?>,
        done: (Map<String, Any?>) -> Unit,
    ) {
        val f = worker.submit {
            val result = try {
                work()
            } catch (t: Throwable) {
                failure(t)
            }
            main.post {
                running.remove(taskId)
                done(result)
            }
        }
        running[taskId] = f
    }

    fun cancel(taskId: Long) {
        running.remove(taskId)?.cancel(true)
    }

    // ------------------------------------------------------------------ 求值

    /**
     * 求值。
     *
     * [preview] 为 true 时**不更新 [lastOutput]** —— 计算器的「实时预览」走这条路，
     * 否则用户在输入过程中每敲一个字就会把 `%`（上一次结果）顶掉。
     */
    fun evaluate(
        taskId: Long,
        expr: String,
        timeoutMs: Long,
        wantTeX: Boolean,
        preview: Boolean,
        done: (Map<String, Any?>) -> Unit,
    ) = dispatch(taskId, {
        // `%` 由我们替换成上一次的用户可见结果。
        // lastOutput 是任意求值结果，可能含 `$` / `\`（比如 TeX 里的 \frac、
        // 或者结果本身带 $），直接塞进 Regex 的**替换串**会被当成分组引用 /
        // 转义，轻则替换结果错乱、重则抛 IllegalArgumentException。
        // quoteReplacement 把这两个字符转义掉，替换串才按字面量处理。
        val prepared = lastOutput?.let {
            PERCENT.replace(expr, java.util.regex.Matcher.quoteReplacement("($it)"))
        } ?: expr

        val t0 = System.nanoTime()
        val r = evaluator.evaluateWithTimeout(prepared, timeoutMs, TimeUnit.MILLISECONDS, true, null)
        val ms = (System.nanoTime() - t0) / 1_000_000

        if (r == null) {
            mapOf("ok" to false, "error" to "超时或被取消（${timeoutMs}ms）", "ms" to ms)
        } else {
            val text = r.toString()
            if (!preview) lastOutput = text
            val tex = if (wantTeX && text.length <= TEX_MAX_TEXT) toTeX(r) else null
            mapOf("ok" to true, "text" to text, "tex" to tex, "ms" to ms)
        }
    }, done)

    /**
     * 生成 TeX。**不要**改用 evaluator.evaluate(F.TeXForm(...))，理由见类注释坑 A。
     */
    private fun toTeX(expr: IExpr): String? = try {
        val sb = StringBuilder()
        if (texFactory.convert(sb, expr)) sb.toString() else null
    } catch (t: Throwable) {
        Log.w(TAG, "TeXForm 生成失败，退回纯文本", t)
        null
    }

    // ------------------------------------------------------------------ 批量采样（绘图用）

    /**
     * 在 [from, to] 上均匀取 [count] 个点求值，返回 y 数组。
     * 非数值结果（断点处的 ComplexInfinity / Indeterminate 等）返回 NaN，前端按断点处理。
     */
    fun sample(
        taskId: Long,
        expr: String,
        variable: String,
        from: Double,
        to: Double,
        count: Int,
        timeoutMs: Long,
        done: (Map<String, Any?>) -> Unit,
    ) = dispatch(taskId, {
        val n = count.coerceIn(2, 2000)
        val step = (to - from) / (n - 1)
        val cmd = "Table[N[$expr], {$variable, $from, $to, $step}]"

        val t0 = System.nanoTime()
        val r = evaluator.evaluateWithTimeout(cmd, timeoutMs, TimeUnit.MILLISECONDS, true, null)
        val ms = (System.nanoTime() - t0) / 1_000_000

        if (r == null) {
            mapOf("ok" to false, "error" to "采样超时（${timeoutMs}ms）", "ms" to ms)
        } else {
            val ys = ArrayList<Double>(n)
            if (r is IAST) {
                for (e in r) {
                    ys.add(
                        if (e is INum) e.doubleValue()
                        else e.toString().toDoubleOrNull() ?: Double.NaN
                    )
                }
            }
            mapOf("ok" to true, "ys" to ys, "ms" to ms)
        }
    }, done)

    // ------------------------------------------------------------------ 变量

    /**
     * 取出 Global` 上下文里有值的符号（已过滤 $ans 等系统符号）。
     *
     * 为什么不用 Symja 的 Names(...)：**实测在真机上它原样返回未求值**（返回字符串
     * "Names(Global`*)而 不是列表），而同样的代码在 JVM 上正常。Names 属于
     * IOFunctions，行为受运行环境影响。改为直接走 Context.entrySet() 枚举符号表：
     * 零求值、不依赖任何 builtin、也天然不会污染 `%`。
     */
    private fun globalSymbols(): List<Pair<String, ISymbol>> {
        val out = ArrayList<Pair<String, ISymbol>>()
        val ctx = evaluator.evalEngine.context
        for (entry in ctx.entrySet()) {
            val name = entry.key
            if (name.startsWith("$")) continue
            val sym = entry.value
            if (sym.hasAssignedSymbolValue()) out.add(name to sym)
        }
        return out
    }

    fun variables(taskId: Long, done: (Map<String, Any?>) -> Unit) = dispatch(taskId, {
        val out = globalSymbols().map {
            mapOf<String, Any?>("name" to it.first, "value" to it.second.assignedValue().toString())
        }
        mapOf("ok" to true, "vars" to out)
    }, done)

    fun clearVariable(taskId: Long, name: String, done: (Map<String, Any?>) -> Unit) =
        dispatch(taskId, {
            evaluator.evaluate("Clear[$name]")
            mapOf("ok" to true)
        }, done)

    /**
     * 清空所有全局变量与函数定义。
     *
     * 注意 `ClearAll["Global`*"]` **不能用** —— 实测报
     * "ClearAll: Argument Global`* at position 1 is expected to be a symbol"。
     * 改为遍历符号表对每个用户符号执行 `Clear[name]`（同时清 OwnValue/DownValues 等），
     * 再调 clearValue() 兜底。
     */
    fun clearAll(taskId: Long, done: (Map<String, Any?>) -> Unit) = dispatch(taskId, {
        val ctx = evaluator.evalEngine.context
        val symbols = ctx.entrySet()
            .filter { !it.key.startsWith("$") }
            .map { it.key to it.value }
        for ((name, sym) in symbols) {
            try {
                evaluator.evaluate("Clear[$name]")
                sym.clearValue()
            } catch (t: Throwable) {
                Log.w("SymjaBridge", "清除符号 $name 失败", t)
            }
        }
        lastOutput = null
        mapOf("ok" to true)
    }, done)

    // ------------------------------------------------------------------ 同步入口（MCP 服务器用）

    /**
     * 同步求值，字符串进、字符串出。
     *
     * 给 MCP 服务器用：它跑在 NanoHTTPD 自己的线程上，需要阻塞等结果。
     * **不更新 [lastOutput]** —— MCP 的调用不该顶掉用户在界面上按 ANS 拿到的东西。
     */
    fun evaluateSync(expr: String, timeoutMs: Long): String {
        val f = worker.submit<String> {
            try {
                val r = evaluator.evaluateWithTimeout(
                    expr, timeoutMs, TimeUnit.MILLISECONDS, true, null
                )
                if (r == null) "Error: 求值超时（${timeoutMs}ms）或被取消" else r.toString()
            } catch (t: Throwable) {
                "Error: " + (failure(t)["error"] ?: t.toString())
            }
        }
        return try {
            f.get(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            f.cancel(true)
            "Error: " + t.javaClass.simpleName
        }
    }

    /**
     * 求值一个绘图表达式，并把 Symja 返回的 `Graphics` **表达式树**转成 JSON。
     *
     * 返回形如：
     * `{"type":"plot","elements":[{"type":"line","color":"#5E81B5","points":[[x,y],...]}],
     *   "options":{"Axes":"True", ...}}`
     *
     * 刻意**不移植** Ijs 那套 829 行的 `parseGraphicsToJson` —— 它是扫描 `Graphics(...)`
     * 文本，脆且难维护。这里直接走表达式树：
     *   `Graphics( {RGBColor[...], Line[{{x,y},...]}, Point[{...}], ...}, Rule[...], ... )`
     * 遍历时记住最近一个 RGBColor，作为其后图元的颜色。
     */
    fun plotSync(expr: String, timeoutMs: Long): String {
        val f = worker.submit<String> {
            try {
                val r = evaluator.evaluateWithTimeout(
                    expr, timeoutMs, TimeUnit.MILLISECONDS, true, null
                )
                if (r == null) {
                    "Error: 绘图超时（${timeoutMs}ms）或被取消"
                } else {
                    graphicsToJson(r) ?: r.toString()   // 不是 Graphics 就原样返回
                }
            } catch (t: Throwable) {
                "Error: " + (failure(t)["error"] ?: t.toString())
            }
        }
        return try {
            f.get(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            f.cancel(true)
            "Error: " + t.javaClass.simpleName
        }
    }

    /** 把 `Graphics(...)` 表达式树转成 JSON；不是 Graphics 就返回 null。 */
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
                            .put("points", it)
                    )
                }

                "Point" -> pointsOf(p)?.let {
                    elements.put(
                        JSONObject()
                            .put("type", "point")
                            .put("color", color ?: "#000000")
                            .put("points", it)
                    )
                }
            }
        }

        // Graphics 的第 2 个参数起是 Rule 形式的选项（Axes->True 之类）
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

    /** 同步取当前全局变量的 `名字 = 值` 文本，一行一个。 */
    fun variablesSync(): String {
        val f = worker.submit<String> {
            try {
                globalSymbols().joinToString("\n") { (n, s) -> "$n = ${s.assignedValue()}" }
            } catch (t: Throwable) {
                "Error: " + (failure(t)["error"] ?: t.toString())
            }
        }
        return try {
            f.get(10, TimeUnit.SECONDS)
        } catch (t: Throwable) {
            f.cancel(true)
            "Error: " + t.javaClass.simpleName
        }
    }

    // ------------------------------------------------------------------ 会话持久化

    /**
     * 导出可持久化的会话定义。每个字符串都是一条能回灌的 Symja 语句。
     *
     * 用 [ISymbol.fullDefinitionToString] 而不是 assignedValue()：前者**一个调用就同时
     * 覆盖** `a = 5` 这类赋值和 `f(x_) := x^2 + 1` 这类函数定义（后者 assignedValue 是空的）。
     * 实测回灌可完整还原，包括 f[3] -> 10。（symja-verify/Probe8.java）
     *
     * 刻意**不用 Save/Get** —— 它们属于 IOFunctions，和真机上失效的 Names 同族。
     */
    fun exportSession(taskId: Long, done: (Map<String, Any?>) -> Unit) = dispatch(taskId, {
        val defs = ArrayList<String>()
        var total = 0
        for (entry in evaluator.evalEngine.context.entrySet()) {
            if (entry.key.startsWith("$")) continue
            val d = try {
                entry.value.fullDefinitionToString()
            } catch (t: Throwable) {
                null
            }?.trim() ?: continue
            if (d.isEmpty()) continue                        // 纯符号（如 x）的定义是空串
            if (total + d.length > MAX_SESSION_CHARS) continue
            total += d.length
            defs.add(d)
        }
        mapOf("ok" to true, "defs" to defs)
    }, done)

    /**
     * 回灌会话定义。返回成功条数与失败明细。
     *
     * 单条失败不影响其它条 —— 旧存档里的语句可能在新版 Symja 上不再合法，
     * 这时宁可少恢复一个变量，也不该让整个会话恢复失败。
     *
     * 每条都走 [evaluateWithTimeout]：存档内容不可信，一条跑不出来的定义
     * （比如一个难解的积分）会**永久占住那条唯一的工作线程**，之后所有求值
     * 都在队列里饿死。超时按超时记进 failed，语义上和"这条语句不合法"一致。
     */
    fun importSession(
        taskId: Long,
        defs: List<String>,
        done: (Map<String, Any?>) -> Unit,
    ) = dispatch(taskId, {
        var applied = 0
        val failed = ArrayList<String>()
        for (d in defs) {
            try {
                val r = evaluator.evaluateWithTimeout(
                    d, IMPORT_TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null
                )
                if (r == null) {
                    failed.add("$d  ⟵ 超时（${IMPORT_TIMEOUT_MS}ms）")
                } else {
                    applied++
                }
            } catch (t: Throwable) {
                failed.add("$d  ⟵ ${t.javaClass.simpleName}")
            }
        }
        Log.w(TAG, "importSession: 成功 $applied/${defs.size}，失败 ${failed.size}")
        mapOf("ok" to true, "applied" to applied, "failed" to failed)
    }, done)

    // ------------------------------------------------------------------ 错误

    /**
     * 把异常链完整展开。
     *
     * 为什么需要：ExceptionInInitializerError 的 message 是 null，只打印 message
     * 会让真机屏幕只显示一行空的错误、完全无法定位（第一版就是这样踩的）。
     */
    private fun failure(t: Throwable): Map<String, Any?> {
        Log.e(TAG, "Symja 操作失败", t)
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
        return mapOf("ok" to false, "error" to sb.toString())
    }
}
