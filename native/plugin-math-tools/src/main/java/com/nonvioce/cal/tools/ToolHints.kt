package com.nonvioce.cal.tools

/**
 * 批次 81：插件工具页输入框 placeholder 文案约束（纯 Kotlin，JVM 单测直接跑）。
 *
 * 老板真机反馈：三点法向量 / 对称变换等并排三列的输入框把 placeholder
 * 截成「例如 2/3、sqr」「Ax + By + C =」，较长的说明随列宽丢失。
 * 约定：
 *  · placeholder 用短文案（例如「如 1/2」「如 2/3」），半角宽度 ≤ [MAX_HINT_HALF_WIDTH]；
 *  · 较长的示例/公式说明放到字段标签或页面说明行（`pageNoteFor`）；
 *  · 渲染时用小一号字 [HINT_TEXT_SIZE_SP]、最多 [HINT_MAX_LINES] 行且不 ellipsize，
 *    窄列也能完整显示。
 */
object ToolHints {
    const val HINT_TEXT_SIZE_SP = 11f
    const val HINT_MAX_LINES = 2
    const val MAX_HINT_HALF_WIDTH = 10

    /** 半角宽：中文/全角按 2，其它字符与空格按 1。 */
    fun halfWidth(text: String): Int {
        var total = 0
        for (ch in text) {
            total += if (ch.code >= 0x2E80) 2 else 1
        }
        return total
    }

    fun fitsHint(text: String): Boolean =
        text.isNotEmpty() && halfWidth(text) <= MAX_HINT_HALF_WIDTH
}
