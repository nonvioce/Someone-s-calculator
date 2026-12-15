package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import org.matheclipse.core.interfaces.IExpr
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit

/**
 * 精确值 + 近似值双输出（批次 3 回归修复；批次 9d 补 TeX）。
 *
 * Dart 侧工具页用 `exactAndApprox` 向 Symja 要 `Rationalize[expr]` 与近似串；
 * 原生侧直连 Symja，用同样的两条语义产出 [ExactApprox]，不把精确表示折成 double。
 *
 * Symja 的文本求值路径（`N[...]` / `1.0*...`）固定只把数值打印成 6 位有效数字
 * （实测 0.333333 / 0.707107），所以近似串不走文本输出：对 `Rationalize[expr]`
 * 的 IExpr 直接 `evalf()` 取双精度，再用 BigDecimal 截到 digits 位小数。
 *
 * TeX（批次 9d）：Dart 的 `ToolText` 带 Symja 给的 `tex`，Flutter 用 math_layout
 * 渲染；这里用同一套 `TeXFormFactory` 生成，交给 `ui/TexView`。生成失败/过长时
 * 保持 null，结果区退回纯文本 —— 绝不画一半。
 */
data class ExactApprox(val exact: String, val approx: String, val tex: String? = null)

object ExactApproxFormatter {
    /** 与 `SymjaEngine` 同一上限：超长 TeX 不生成，避免结果区排版爆炸。 */
    private const val TEX_MAX_TEXT = 2000
    private const val TIMEOUT_MS = 15_000L

    private fun boundedEval(evaluator: ExprEvaluator, expr: String): IExpr =
        evaluator.evaluateWithTimeout(expr, TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null)
            ?: throw IllegalStateException("求值超时（${TIMEOUT_MS}ms）")

    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /**
     * 两个显示串是不是同一个数（与 Dart `_sameValue` 同口径）。
     * 都解析得出数字时按 1e-9 相对容差比较；否则退回字符串相等。
     */
    fun sameValue(a: String, b: String): Boolean {
        val x0 = a.trim()
        val y0 = b.trim()
        if (x0 == y0) return true
        val x = x0.toDoubleOrNull() ?: return false
        val y = y0.toDoubleOrNull() ?: return false
        if (!x.isFinite() || !y.isFinite()) return false
        return kotlin.math.abs(x - y) <= 1e-9 * (1 + kotlin.math.abs(x))
    }

    /**
     * 工具结果的行：精确一行；与近似数值不同时再补一行 `标签（近似）`。
     * 对应 Dart `exactAndApprox` 的 ToolText 标签文案与「相等只留一行」的规则。
     * 精确行带 TeX（与 Dart `ToolText(label, exact.text, tex: exact.tex)` 对齐）。
     */
    fun richRowsFor(label: String, expr: String, digits: Int = 15): List<ToolRow> {
        val r = evaluate(expr, digits)
        return if (sameValue(r.exact, r.approx)) {
            listOf(ToolRow(label, r.exact, r.tex))
        } else {
            listOf(
                ToolRow(label, r.exact, r.tex),
                // Dart `exactAndApprox` 的近似行同样带 `tex: approx.tex`；这里用格式化后的
                // 完整小数生成同值 TeX，避免 Symja 的 6 位短文本盖掉设置位数。
                ToolRow("$label（近似）", r.approx, approxTex(r.approx)),
            )
        }
    }

    /** 旧接口：只要「标签 to 文本」的行（批 9d 前的调用点与单测保留）。 */
    fun rowsFor(label: String, expr: String, digits: Int = 15): List<Pair<String, String>> =
        richRowsFor(label, expr, digits).map { it.label to it.text }

    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val exactExpr = boundedEval(evaluator, "Rationalize[$expr]")
        val exact = exactExpr.toString().trim()

        val approx = runCatching {
            // 照 Dart `exactAndApprox` 的原文：N[Round[Rationalize[expr], 1/10^digits]]；
            // 取 Symja 数值对象再按设置位数格式化（Symja 文本常截成 6 位）。
            val rounded = boundedEval(evaluator, "N[Round[Rationalize[$expr], 1/10^$digits]]")
            formatDecimal(rounded.evalf(), digits)
        }.getOrNull() ?: runCatching {
            // 极少数 evalf 失败的表达式退回文本候选，取位数最长的一条。
            val candidates = listOf(
                "1.0*Rationalize[$expr]",
                "Rationalize[$expr]+0.0",
                "N[Rationalize[$expr], $digits]",
                "N[Round[Rationalize[$expr], 1/10^$digits]]",
            ).mapNotNull { command ->
                runCatching {
                    boundedEval(evaluator, command).toString().substringBefore('`').trim()
                }.getOrNull()
            }.toMutableList()
            rationalDecimal(exact, digits)?.let { candidates.add(it) }
            candidates
                .filter { s ->
                    val v = s.toDoubleOrNull()
                    v != null && v.isFinite()
                }
                .maxByOrNull { it.length }
        }.getOrNull()
            ?: throw IllegalStateException("无法对 $expr 求近似值")

        return ExactApprox(exact, approx, toTex(exactExpr))
    }

    /**
     * 列表型求值（分布表的逐项概率）：`expr` 是尚未 Rationalize 的 Symja 列表表达式。
     *
     * 对应 Dart `Rationalize[expr]` + 整列近似；近似逐项走 `evalf()` + BigDecimal
     * （理由同 [evaluate]：文本 N[] 只有 6 位）。返回顺序与输入列表一致。
     */
    fun exactApproxList(expr: String, digits: Int = 15): List<ExactApprox> =
        exactApproxListOf("Rationalize[$expr]", digits)

    /**
     * 批次 13：直接把 Dart 页面里的**完整精确表达式**（已含 `Rationalize[...]`）交给 Symja，
     * 用返回的列表做逐项精确串。例如二项/超几何的
     * `Rationalize[With[{n,p}, Table[Binomial[...], ...]]]`。
     *
     * 健壮性：部分 Symja 输入下 `Rationalize[list]` 不会逐项展开。此时回退为
     * 「先算列表，再对每项单独 Rationalize」——结果仍是 Symja 给出的分数串，
     * 绝不退回 Kotlin double；小数项（如 p 填 0.3）也会被还原成分数。
     */
    fun exactApproxListOf(exactExpr: String, digits: Int = 15): List<ExactApprox> {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val raw = boundedEval(evaluator, exactExpr).toString().trim()
        val exactText = if (isSymjaList(raw)) {
            raw
        } else {
            val listExpr = unwrapRationalize(exactExpr)
            val list = runCatching { boundedEval(evaluator, listExpr).toString().trim() }.getOrNull()
            if (list != null && isSymjaList(list)) {
                val rationalized = parseTopLevelList(list).map { item ->
                    rationalizeItem(evaluator, item)
                }
                "{" + rationalized.joinToString(", ") + "}"
            } else {
                raw
            }
        }
        val items = parseTopLevelList(exactText)
        return items.map { rawItem ->
            val item = rationalizeItem(evaluator, rawItem)
            val approx = runCatching {
                formatDecimal(boundedEval(evaluator, item).evalf(), digits)
            }.getOrNull() ?: rationalDecimal(item, digits) ?: item
            ExactApprox(item, approx)
        }
    }

    private fun isSymjaList(text: String): Boolean =
        text.startsWith("{") && text.endsWith("}")

    private fun unwrapRationalize(expr: String): String {
        val t = expr.trim()
        if (t.startsWith("Rationalize[") && t.endsWith("]")) {
            return t.substring("Rationalize[".length, t.length - 1)
        }
        return t
    }

    /** 单个数/表达式做 Rationalize；已是精确分数/整数时原样返回（去掉精度反引号）。 */
    private fun rationalizeItem(evaluator: ExprEvaluator, raw: String): String {
        val item = raw.trim().substringBefore('`').trim()
        if (item.isEmpty()) return item
        if (Regex("^-?\\d+(/\\d+)?$").matches(item)) return item
        return runCatching {
            boundedEval(evaluator, "Rationalize[$item]").toString().trim().substringBefore('`').trim()
        }.getOrDefault(item)
    }

    /**
     * 把精确/近似缀成一行，规则照 Dart `withApprox`：
     * 近似为空或与精确同值时只留精确，否则 `精确 ≈ 近似`。
     */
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

    private fun toTex(expr: IExpr): String? = try {
        val text = expr.toString()
        if (text.length > TEX_MAX_TEXT) {
            null
        } else {
            val sb = StringBuilder()
            if (texFactory.convert(sb, expr)) sb.toString().ifBlank { null } else null
        }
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

    /** 纯数值结果（Dart `N[..., digits]` 的口径）：截到 digits 位小数并去掉尾零。 */
    fun decimal(value: Double, digits: Int): String =
        if (value.isFinite()) formatDecimal(value, digits) else value.toString()

    private fun formatDecimal(value: Double, digits: Int): String {
        require(value.isFinite()) { "数值不是有限实数" }
        val d = BigDecimal.valueOf(value)
            .setScale(digits, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }

    /** 精确串是有理数 a/b 时，用 BigDecimal 直接算出足够位数的十进制串。 */
    private fun rationalDecimal(exact: String, digits: Int): String? {
        val m = Regex("^(-?\\d+)/(\\d+)$").matchEntire(exact) ?: return null
        val num = BigDecimal(m.groupValues[1])
        val den = BigDecimal(m.groupValues[2])
        if (den.signum() == 0) return null
        val d = num.divide(den, digits, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }
}
