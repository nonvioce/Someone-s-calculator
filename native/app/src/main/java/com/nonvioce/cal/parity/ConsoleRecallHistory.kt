package com.nonvioce.cal.parity

/**
 * 批次 46：控制台退出→重进后，把后台加载的会话历史回填为可回翻的输入记录。
 *
 * 与 `ConsoleActivity.submit()` 的 `typed.add(raw)` 同口径（用 `input` 字段，旧→新），
 * 只保留最近 [max] 条，和 `TYPED_MAX` 淘汰最旧的规则一致。
 */
fun restoreConsoleTypedHistory(
    history: List<SessionHistoryEntry>,
    max: Int,
): List<String> {
    if (max <= 0 || history.isEmpty()) return emptyList()
    return history.map { it.input }.filter { it.isNotBlank() }.takeLast(max)
}
