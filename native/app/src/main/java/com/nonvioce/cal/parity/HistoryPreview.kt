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
        val resultText = e.text ?: "（失败）"
        val shown = if (e.text != null) "= $resultText" else resultText
        HistoryPreviewLine(
            text = "${e.input}  $shown",
            fadeIndex = recent.lastIndex - i,
            input = e.input,
            resultText = resultText,
            tex = if (e.text != null) e.tex else null,
            inputTex = historyExprToTex(e.input),
        )
    }
}
