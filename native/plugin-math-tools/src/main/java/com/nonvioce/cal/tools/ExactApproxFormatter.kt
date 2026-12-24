package com.nonvioce.cal.tools

import com.nonvioce.cal.mathplugin.SymjaApproxFormatter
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
        GiacMath.normalizeOutput(PluginEval.evaluate(expr, TIMEOUT_MS))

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
        // 批次 66：近似值也统一交给 Giac evalf，Kotlin 只做数字文本排版。
        val raw = boundedEval("evalf(($exact), ${digits + 10})")
        val approx = SymjaApproxFormatter.format(raw, digits) ?: raw.trim()
        val tex = if (exact.length > TEX_MAX_TEXT) null else {
            PluginEval.latex(exact) ?: GiacMath.texOf(exact)
        }
        return ExactApprox(exact, approx, tex)
    }

    fun exactApproxList(expr: String, digits: Int = 15): List<ExactApprox> =
        exactApproxListOf(expr, digits)

    fun exactApproxListOf(exactExpr: String, digits: Int = 15): List<ExactApprox> {
        val raw = boundedEval(exactExpr).trim()
        val items = parseTopLevelList(raw)
        return items.map { rawItem ->
            val item = rawItem.trim()
            val rawApprox = boundedEval("evalf(($item), ${digits + 10})")
            val approx = SymjaApproxFormatter.format(rawApprox, digits) ?: rawApprox.trim()
            ExactApprox(item, approx)
        }
    }

    fun withApprox(exact: String, approx: String): String {
        val a = approx.trim()
        if (a.isEmpty()) return exact
        return if (sameValue(exact.trim(), a)) exact else "$exact ≈ $a"
    }

    /**
     * 批次 79：`精确 ≈ 近似` 一行的 TeX（概率表用）。
     *
     * 精确值是分数时写成 `\frac{a}{b}`（分数按真分式渲染，不再只是斜杠纯文本）；
     * 近似值附 `\approx` 小数。精确值不是分数（如 `0`/`1`）返回 null 走纯文本。
     */
    fun withApproxTex(exact: String, approx: String): String? {
        val e = exact.trim()
        val eTex = fractionTex(e) ?: return null
        val a = approx.trim()
        if (a.isEmpty() || sameValue(e, a)) return eTex
        val aTex = fractionTex(a) ?: a
        return "$eTex \\approx $aTex"
    }

    /** 分数原文 `a/b` → `\frac{a}{b}`；非分数返回 null。 */
    fun fractionTex(value: String): String? {
        val m = Regex("^(-?)(\\d+)/(\\d+)$").matchEntire(value.trim()) ?: return null
        val sign = if (m.groupValues[1] == "-") "-" else ""
        return "$sign\\frac{${m.groupValues[2]}}{${m.groupValues[3]}}"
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
}
