package com.nonvioce.cal.parity

/** 历史预览的一行：文本 + 淡出档位（0 = 最新）。 */
data class HistoryPreviewLine(val text: String, val fadeIndex: Int)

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
        val shown = e.text?.let { "= $it" } ?: "（失败）"
        HistoryPreviewLine("${e.input}  $shown", recent.lastIndex - i)
    }
}
