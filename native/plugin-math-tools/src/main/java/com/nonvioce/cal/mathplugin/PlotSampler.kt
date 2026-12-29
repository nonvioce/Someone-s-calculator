package com.nonvioce.cal.mathplugin

import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.ToolInputException
import java.math.BigDecimal

/**
 * 绘图采样：变量替换成字面量后走 Giac 求值。
 *
 * 采样点按批拼成一次 `evalf([...], 15)` 调用（每批 [BATCH_SIZE] 个），
 * 单次采样从最多 2000 次串行求值降到几十次以内，避免堵死宿主唯一 Giac 线程；
 * 批量结果解析失败或元素个数对不上时退化为逐点求值。
 * 非数值结果一律 NaN，由 [splitPlotSegments] 抬笔断开。
 * 超时由宿主同步求值机制承担（[PluginEval.evaluateWithTimeout] 不再伪造超时）。
 */
object PlotSampler {

    private const val timeoutMs = 15_000L

    /** 单次 Giac 调用包含的采样点数：足够少次调用，又不至于拼出过长表达式。 */
    private const val BATCH_SIZE = 128

    @Synchronized
    fun sampleExplicit(
        expr: String,
        variable: String,
        from: Double,
        to: Double,
        count: Int,
    ): List<Double> {
        val n = count.coerceIn(2, 2000)
        val xs = List(n) { i -> plotXAt(i, n, from, to) }
        return sampleAt(expr.trim(), variable, xs)
    }

    @Synchronized
    fun sampleAt(expr: String, variable: String, xs: List<Double>): List<Double> {
        if (xs.isEmpty()) return emptyList()
        if (!xs.all { it.isFinite() }) {
            throw ToolInputException("采样点必须是有限数")
        }
        var pointError: Exception? = null
        val ys = evaluateBatched(expr, variable, xs) { pointError = it }
        if (ys.all { it.isNaN() } && pointError != null) {
            throw ToolInputException("采样失败：${pointError!!.message ?: pointError!!.javaClass.simpleName}")
        }
        return ys
    }

    /** 生成变量整词匹配正则（避免误伤 `exp` / `x1` 这类含变量名的标识符）。 */
    private fun variablePattern(variable: String): Regex =
        Regex("(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])")

    private fun substitute(expr: String, pattern: Regex, x: Double): String =
        pattern.replace(expr, "(${fmtLiteral(x)})")

    /**
     * 分批求值：每批拼成一次 `evalf([src1, src2, ...], 15)`；
     * 批量结果无法解析/元素个数不符时该批退化为逐点求值（与原逐点语义一致）。
     */
    private fun evaluateBatched(
        expr: String,
        variable: String,
        xs: List<Double>,
        onError: (Exception) -> Unit,
    ): List<Double> {
        val out = ArrayList<Double>(xs.size)
        val pattern = variablePattern(variable)
        var start = 0
        while (start < xs.size) {
            val end = minOf(start + BATCH_SIZE, xs.size)
            val srcs = (start until end).map { i -> substitute(expr, pattern, xs[i]) }
            val raw = try {
                PluginEval.evaluateWithTimeout(
                    "evalf([${srcs.joinToString(",")}], 15)",
                    timeoutMs,
                )
            } catch (e: Exception) {
                // 批量调用本身失败（宿主超时/引擎异常）：整批记一次错误并按 NaN 处理，
                // 不再退化为逐点重试，避免在唯一 Giac 线程上二次堆积大量任务。
                onError(e)
                out.addAll(List(srcs.size) { Double.NaN })
                start = end
                continue
            }
            // 批次 90：宿主失败/超时/内核卡死时返回的是 "Error: ..." 文本而不是抛异常，
            // 此前会被当成「解析失败」退化成逐点求值，既静默全 NaN 又在唯一内核线程上二次堆积。
            if (isHostError(raw)) {
                onError(IllegalStateException(raw.trim().removePrefix("Error:").trim()))
                out.addAll(List(srcs.size) { Double.NaN })
                start = end
                continue
            }
            val elements = parseBatchElements(raw)
            if (elements != null && elements.size == srcs.size) {
                out.addAll(elements.map { toDoubleOrNaN(it) })
            } else {
                for (src in srcs) {
                    out.add(evaluatePoint(src, onError))
                }
            }
            start = end
        }
        return out
    }

    /** 单点求值（批量不可用时的退化路径）。 */
    private fun evaluatePoint(src: String, onError: (Exception) -> Unit): Double =
        try {
            val raw = PluginEval.evaluateWithTimeout("evalf($src, 15)", timeoutMs)
            if (isHostError(raw)) {
                onError(IllegalStateException(raw.trim().removePrefix("Error:").trim()))
                Double.NaN
            } else {
                toDoubleOrNaN(raw)
            }
        } catch (e: Exception) {
            onError(e)
            Double.NaN
        }

    /** 宿主求值门面失败时返回的文本前缀（不抛异常），需要按错误处理而不是当数值解析。 */
    private fun isHostError(raw: String?): Boolean =
        raw?.trimStart()?.startsWith("Error:") == true

    /**
     * 解析 Giac 返回的批量结果（`[...]` / `list[...]`；`{...}` 是集合不是列表）。
     * 只按顶层逗号切分：括号/方括号/花括号内部与双引号字符串内部的逗号不算，
     * 支持 `\"` 转义；非列表、括号或引号不配对、空元素一律返回 null 触发退化。
     */
    internal fun parseBatchElements(result: String?): List<String>? {
        val t = result?.trim() ?: return null
        val body = when {
            t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            else -> return null
        }
        if (body.isBlank()) return emptyList()
        val out = ArrayList<String>()
        val buf = StringBuilder()
        var depth = 0
        var inString = false
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (inString) {
                buf.append(c)
                if (c == '\\' && i + 1 < body.length) {
                    // 保留转义序列，避免把 \" 误判成字符串结束。
                    buf.append(body[i + 1])
                    i += 2
                    continue
                }
                if (c == '"') inString = false
                i++
                continue
            }
            when (c) {
                '"' -> {
                    inString = true
                    buf.append(c)
                }
                '[', '{', '(' -> {
                    depth++
                    buf.append(c)
                }
                ']', '}', ')' -> {
                    depth--
                    if (depth < 0) return null
                    buf.append(c)
                }
                ',' -> {
                    if (depth == 0) {
                        val item = buf.toString().trim()
                        if (item.isEmpty()) return null
                        out.add(item)
                        buf.setLength(0)
                    } else {
                        buf.append(c)
                    }
                }
                else -> buf.append(c)
            }
            i++
        }
        if (inString || depth != 0) return null
        val last = buf.toString().trim()
        if (last.isEmpty()) return null
        out.add(last)
        return out
    }

    /** 判断结果文本是不是含 [elementCount] 个元素的 Giac 列表（`[...]` / `list[...]`；`{}` 在 Giac 里是集合）。 */
    internal fun isListResult(result: String?, elementCount: Int): Boolean =
        parseBatchElements(result)?.size == elementCount

    private fun fmtLiteral(x: Double): String =
        BigDecimal.valueOf(x).toPlainString()

    private fun toDoubleOrNaN(raw: String): Double {
        val t = raw.trim()
        if (t.isEmpty() || t.contains('i') || t.contains("infinity") ||
            t.contains("Infinity") || t.contains("NaN") || t.contains("undef")
        ) {
            return Double.NaN
        }
        return t.replace(" ", "").toDoubleOrNull() ?: Double.NaN
    }
}
