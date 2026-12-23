package com.nonvioce.cal.tools

import com.nonvioce.cal.parity.SymjaApproxFormatter
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 批次 60：精确值 + 近似值双输出（引擎换 Giac；工具层行为下一轮再细调）。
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

    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val exact = boundedEval(expr).trim()
        // 有理数精确结果直接用 BigDecimal 按设置位数取近似，避免 evalf 有效数字位数差异。
        val approx = rationalDecimal(exact, digits) ?: runCatching {
            val raw = boundedEval("evalf($exact, $digits)")
            SymjaApproxFormatter.format(raw, digits) ?: raw
        }.getOrNull() ?: runCatching {
            val d = exact.toDoubleOrNull()
            if (d != null && d.isFinite()) formatDecimal(d, digits) else null
        }.getOrNull() ?: throw IllegalStateException("无法对 $expr 求近似值")
        val tex = if (exact.length > TEX_MAX_TEXT) null else SymjaEvalPool.latex(exact)
        return ExactApprox(exact, approx, tex)
    }

    fun exactApproxList(expr: String, digits: Int = 15): List<ExactApprox> =
        exactApproxListOf(expr, digits)

    fun exactApproxListOf(exactExpr: String, digits: Int = 15): List<ExactApprox> {
        val raw = boundedEval(exactExpr).trim()
        val items = parseTopLevelList(raw)
        return items.map { rawItem ->
            val item = rawItem.trim()
            val approx = runCatching {
                val rawApprox = boundedEval("evalf($item, $digits)")
                SymjaApproxFormatter.format(rawApprox, digits) ?: rawApprox
            }.getOrNull() ?: rationalDecimal(item, digits) ?: item
            ExactApprox(item, approx)
        }
    }

    fun withApprox(exact: String, approx: String): String {
        val a = approx.trim()
        if (a.isEmpty()) return exact
        return if (sameValue(exact.trim(), a)) exact else "$exact ≈ $a"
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

    /** `{a, b, {c, d}}` / `list[a, b]` → `["a", "b", "{c, d}"]`（只拆顶层）。 */
    fun parseTopLevelList(raw: String): List<String> {
        var t = raw.trim()
        val prefix = when {
            t.startsWith("list[") && t.endsWith("]") -> "list["
            t.startsWith("[") && t.endsWith("]") -> "["
            t.startsWith("{") && t.endsWith("}") -> "{"
            else -> null
        }
        if (prefix == null) return listOf(t)
        val open = prefix.last()
        val close = when (open) { '[' -> ']'; '{' -> '}'; else -> ']' }
        t = t.removePrefix(prefix).removeSuffix(close.toString())
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var depth = 0
        for (c in t) {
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
        if (buf.isNotEmpty() || out.isNotEmpty()) out.add(buf.toString().trim())
        return out
    }

    fun decimal(value: Double, digits: Int): String =
        if (value.isFinite()) formatDecimal(value, digits) else value.toString()

    fun formatDecimal(value: Double, digits: Int): String {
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
