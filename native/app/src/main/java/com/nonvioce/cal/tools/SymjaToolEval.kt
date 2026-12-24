package com.nonvioce.cal.tools

import com.nonvioce.cal.parity.SymjaApproxFormatter
import java.math.BigDecimal
import java.math.RoundingMode

/** 宿主侧 Symja/Giac 工具求值门面（插件迁移后仅保留单测与兼容调用）。 */
data class AppSymjaValue(val text: String, val tex: String?)

object SymjaToolEval {
    private const val TEX_MAX_TEXT = 2000

    fun exact(expr: String): AppSymjaValue {
        val text = SymjaEvalPool.evaluate(expr).trim()
        val tex = if (text.length > TEX_MAX_TEXT) null else SymjaEvalPool.latex(text)
        return AppSymjaValue(text, tex)
    }

    fun formatted(expr: String, digits: Int): String =
        formatValue(SymjaEvalPool.evaluate(expr), digits)

    fun formattedList(expr: String, digits: Int): List<String> {
        val raw = SymjaEvalPool.evaluate(expr).trim()
        return parseSymjaNestedApp(raw).map { item ->
            val s = item.toString().trim()
            val d = s.toDoubleOrNull()
            if (d != null) formatDecimal(d, digits) else s
        }
    }

    private fun formatValue(raw: String, digits: Int): String =
        SymjaApproxFormatter.format(raw, digits) ?: raw.trim()
}

private fun parseSymjaNestedApp(raw: String): List<Any> {
    val t = raw.trim()
    val body = when {
        t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
        t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
        else -> return listOf(t)
    }
    if (body.isBlank()) return emptyList()
    val out = mutableListOf<Any>()
    val buf = StringBuilder()
    var depth = 0
    for (c in body) {
        when (c) {
            '{', '[', '(' -> depth++
            '}', ']', ')' -> depth--
        }
        if (c == ',' && depth == 0) {
            out.add(parseItemApp(buf.toString()))
            buf.setLength(0)
            continue
        }
        buf.append(c)
    }
    if (buf.isNotEmpty() || out.isNotEmpty()) out.add(parseItemApp(buf.toString()))
    return out
}

private fun parseItemApp(raw: String): Any {
    val t = raw.trim()
    return if ((t.startsWith("{") && t.endsWith("}")) ||
        (t.startsWith("[") && t.endsWith("]")) ||
        (t.startsWith("list[") && t.endsWith("]"))
    ) {
        parseSymjaNestedApp(t)
    } else {
        t
    }
}

private fun formatDecimal(value: Double, digits: Int): String {
    if (!value.isFinite()) return value.toString()
    val d = BigDecimal.valueOf(value)
        .setScale(digits, RoundingMode.HALF_UP)
        .stripTrailingZeros()
    return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
}
