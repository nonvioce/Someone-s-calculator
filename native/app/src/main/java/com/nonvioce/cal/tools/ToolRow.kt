package com.nonvioce.cal.tools

/**
 * 工具结果的一行：标签 + 纯文本 + 可选 TeX（对应 Dart `ToolText(label, text, tex)`）。
 *
 * 对齐规则与 Dart 一致：
 *  · [tex] 非空时结果区用 `TexView` 排版，解析失败退回 [text]；
 *  · 复制/朗读仍用 [text]，TeX 只是显示形态。
 *
 * 图表的行不走这里（图表不进文本结果区）。
 */
data class ToolRow(
    val label: String,
    val text: String,
    val tex: String? = null,
) {
    /** 近似行由 [ExactApproxFormatter] 用 `label（近似）` 标注，供结果区弱化显示。 */
    val isApproximate: Boolean get() = label.endsWith("（近似）")
}
