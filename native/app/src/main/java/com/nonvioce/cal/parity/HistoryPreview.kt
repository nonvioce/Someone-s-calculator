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
)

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
        )
    }
}
