package com.nonvioce.cal.tools

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 精确值 + 近似值双输出（批次 52 改为 SymEngine 字符串门面）。
 *
 * 精确串来自 SymEngine `str()`；近似串来自 JNI `evalf` 后按设置位数格式化。
 * TeX 由 SymEngine latex 生成；失败/过长时保持 null，结果区退回纯文本。
 */
data class ExactApprox(val exact: String, val approx: String, val tex: String? = null)

object ExactApproxFormatter {
    private const val TEX_MAX_TEXT = 2000
    private const val TIMEOUT_MS = 15_000L

    private fun boundedEval(expr: String): String =
        SymjaEvalPool.evaluate(expr, TIMEOUT_MS)

    fun sameValue(a: String, b: String): Boolean {
        val x0 = a.trim()
        val y0 = b.trim()
        if (x0 == y0) return true
        val x = x0.toDoubleOrNull() ?: return false
        val y = y0.toDoubleOrNull() ?: return false
        if (!x.isFinite() || !y.isFinite()) return false
        return kotlin.math.abs(x - y) <= 1e-9 * (1 + kotlin.math.abs(x))
    }

    fun richRowsFor(label: String, expr: String, digits: Int = 15): List<ToolRow> {
        val r = evaluate(expr, digits)
        return if (sameValue(r.exact, r.approx)) {
            listOf(ToolRow(label, r.exact, r.tex))
        } else {
            listOf(
                ToolRow(label, r.exact, r.tex),
                ToolRow("$label（近似）", r.approx, approxTex(r.approx)),
            )
        }
    }

    fun rowsFor(label: String, expr: String, digits: Int = 15): List<Pair<String, String>> =
        richRowsFor(label, expr, digits).map { it.label to it.text }

    /** 批次 54：精确值已在 Kotlin/SymEngine 中算出时，直接组装精确 + 近似双行。 */
    fun richRowsForExact(label: String, exact: String, digits: Int = 15): List<ToolRow> {
        val exactText = exact.trim()
        val approx = runCatching {
            SymjaEvalPool.evaluateApprox(exactText, digits, TIMEOUT_MS)
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: rationalDecimal(exactText, digits)
            ?: exactText
        val tex = toTex(exactText)
        return if (sameValue(exactText, approx)) {
            listOf(ToolRow(label, exactText, tex))
        } else {
            listOf(
                ToolRow(label, exactText, tex),
                ToolRow("$label（近似）", approx, approxTex(approx)),
            )
        }
    }

    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val exact = try {
            boundedEval(expr).trim()
        } catch (e: Exception) {
            throw IllegalStateException("无法对 $expr 求值：${e.message ?: e.javaClass.simpleName}", e)
        }
        val approx = runCatching {
            SymjaEvalPool.evaluateApprox(expr, digits, TIMEOUT_MS)
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: rationalDecimal(exact, digits)
            ?: throw IllegalStateException("无法对 $expr 求近似值")
        return ExactApprox(exact, approx, toTex(exact))
    }

    fun exactApproxList(expr: String, digits: Int = 15): List<ExactApprox> =
        exactApproxListOf(expr, digits)

    fun exactApproxListOf(exactExpr: String, digits: Int = 15): List<ExactApprox> {
        val raw = boundedEval(exactExpr).trim()
        val items = parseTopLevelList(raw)
        return items.map { rawItem ->
            val item = rationalizeItem(rawItem)
            val approx = runCatching {
                SymjaEvalPool.evaluateApprox(item, digits, TIMEOUT_MS)
            }.getOrNull() ?: rationalDecimal(item, digits) ?: item
            ExactApprox(item, approx)
        }
    }

    private fun rationalizeItem(raw: String): String {
        val item = raw.trim().substringBefore('`').trim()
        if (item.isEmpty()) return item
        if (Regex("^-?\\d+(/\\d+)?$").matches(item)) return item
        return runCatching {
            boundedEval("Rationalize[$item]").trim().substringBefore('`').trim()
        }.getOrDefault(item)
    }

    fun withApprox(exact: String, approx: String): String {
        val a = approx.trim()
        if (a.isEmpty()) return exact
        return if (sameValue(exact.trim(), a)) exact else "$exact ≈ $a"
    }

    /** 批次 54：把单个精确表达式字符串转成 SymEngine 近似文本（失败回落精确串）。 */
    fun approxText(exact: String, digits: Int): String {
        val t = exact.trim()
        if (t.isEmpty()) return t
        return runCatching {
            SymjaEvalPool.evaluateApprox(t, digits, TIMEOUT_MS)
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: rationalDecimal(t, digits)
            ?: t
    }

    private fun approxTex(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > TEX_MAX_TEXT) return null
        val sci = Regex("^(-?[0-9.]+)[eE]([+-]?\\d+)$").matchEntire(t)
        return if (sci != null) {
            "${sci.groupValues[1]} \\times 10^{${sci.groupValues[2]}}"
        } else {
            t
        }
    }

    private fun toTex(expr: String): String? = try {
        if (expr.length > TEX_MAX_TEXT) null else SymjaEvalPool.latexOf(expr, TIMEOUT_MS)
    } catch (t: Throwable) {
        null
    }

    /** `{a, b, {c, d}}` → `["a", "b", "{c, d}"]`（只拆顶层，嵌套整段保留）。 */
    fun parseTopLevelList(raw: String): List<String> {
        val t = raw.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return listOf(t)
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var depth = 0
        for (i in 1 until t.length - 1) {
            val c = t[i]
            when (c) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> depth--
            }
            if (c == ',' && depth == 0) {
                out.add(buf.toString().trim())
                buf.setLength(0)
                continue
            }
            buf.append(c)
        }
        if (buf.isNotEmpty()) out.add(buf.toString().trim())
        return out
    }

    fun decimal(value: Double, digits: Int): String =
        if (value.isFinite()) formatDecimal(value, digits) else value.toString()

    private fun formatDecimal(value: Double, digits: Int): String {
        require(value.isFinite()) { "数值不是有限实数" }
        val d = BigDecimal.valueOf(value)
            .setScale(digits, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }

    private fun rationalDecimal(exact: String, digits: Int): String? {
        val m = Regex("^(-?\\d+)/(\\d+)$").matchEntire(exact) ?: return null
        val num = BigDecimal(m.groupValues[1])
        val den = BigDecimal(m.groupValues[2])
        if (den.signum() == 0) return null
        val d = num.divide(den, digits, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }
}
