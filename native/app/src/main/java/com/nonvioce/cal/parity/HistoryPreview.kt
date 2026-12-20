package com.nonvioce.cal.parity

/**
 * 历史预览的一行：纯文本（供复制/无障碍/旧测试）+ 淡出档位（0 = 最新）
 * + 分段字段与 Symja TeX（批次 13：结果区用 TexView 渲染，tex 为空/解析失败退回文本）。
 */
data class HistoryPreviewLine(
    val text: String,
    val fadeIndex: Int,
    val input: String = "",
    val resultText: String = "",
    /** 批次 15：单行 `式子 = 结果` 拼接后的 TeX（失败/任一段无法排版时为 null，退回文本）。 */
    val tex: String? = null,
    /** 批次 14：等号左边式子转出的 TeX（输入式也交给 TexView 渲染；null 退回纯文本）。 */
    val inputTex: String? = null,
)

/**
 * 历史式子的 TeX：复用项目已有的表达式 → TeX（`solution_rules.dart#symjaValueToTex`
 * 同口径的 [symjaValueToTex]），支持四则、幂、分数、Sqrt、Pi 等常见输入；
 * 认不出的形状（方程 `==`、替换规则、矩阵等）返回 null，由调用方退回纯文本。
 */
fun historyExprToTex(input: String): String? {
    val t = input.trim()
    if (t.isEmpty() || t.length > 2000) return null
    return runCatching { symjaValueToTex(t) }.getOrNull()
}

/** Symja 偶尔把结果包在 `flalign`/`align` 环境里；单行拼接前剥掉这层外壳。 */
private val TEX_ENV_WRAPPER = Regex(
    """^\\begin\{(flalign\*?|align\*?|aligned|equation\*?|displaymath|math)\}\s*([\s\S]*?)\s*\\end\{\1\}$""",
)

/**
 * 去掉最外层 TeX 环境包壳（可多层）与末尾换行符 `\\`，并把环境里的对齐符 `&`
 * 与换行符清成单行可解析形式，避免拼出 `\frac{1}{3} = \begin{flalign}...`
 * 这类非法/无法解析的单行 TeX。
 */
fun stripTexEnvironment(tex: String): String {
    var s = tex.trim()
    while (true) {
        val m = TEX_ENV_WRAPPER.matchEntire(s) ?: break
        s = m.groupValues[2].trim()
    }
    while (s.endsWith("\\\\")) s = s.removeSuffix("\\\\").trim()
    s = Regex("""(?<!\\)&""").replace(s, "")
    s = Regex("""\\\\""").replace(s) { "\\;" }
    return s.trim()
}

/** 历史单行 TeX：`式子 = 结果`；任一段缺失或为空返回 null，由调用方退回文本。 */
fun historyLineTex(inputTex: String?, resultTex: String?): String? {
    if (inputTex.isNullOrBlank() || resultTex.isNullOrBlank()) return null
    val left = stripTexEnvironment(inputTex)
    val right = stripTexEnvironment(resultTex)
    if (left.isEmpty() || right.isEmpty()) return null
    return "$left = $right"
}

/**
 * 主计算页历史区取最近 [max] 条，按旧→新排列，并把最新一条标成 fadeIndex=0。
 * 纯函数：条数上限/截断规则直接可 JVM 单测（数据源仍是 [SessionHistoryStore]）。
 */
fun recentHistoryForPreview(
    entries: List<SessionHistoryEntry>,
    max: Int,
): List<HistoryPreviewLine> {
    if (max <= 0 || entries.isEmpty()) return emptyList()
    val recent = entries.takeLast(max)
    return recent.mapIndexed { i, e ->
        val displayInput = displayMathText(e.input)
        val resultText = e.text?.let(::displayMathText) ?: "（失败）"
        val shown = if (e.text != null) "= $resultText" else resultText
        val inputTex = historyExprToTex(e.input)
        val resultTex = if (e.text != null) preserveImaginaryPowerInTex(e.text, e.tex) else null
        HistoryPreviewLine(
            text = "$displayInput  $shown",
            fadeIndex = recent.lastIndex - i,
            input = displayInput,
            resultText = resultText,
            tex = historyLineTex(inputTex, resultTex),
            inputTex = inputTex,
        )
    }
}
