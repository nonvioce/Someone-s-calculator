package com.nonvioce.cal.ui

/**
 * 显示区版式常量（纯 Kotlin，可 JVM 单测）。
 *
 * 层级学 HiPER 10.3.3：历史结果预览（小）→ 表达式输入行（中，右对齐横向滚）
 * → 结果行（大，横/纵双向滚、不缩字号）。
 * 字体比例按 HiPER 的"表达式 < 结果"层级取 24sp / 34sp（结果/表达式 ≈ 1.42）。
 * 显示区与键面纵向占比取 1 : 2.6（显示区约占 27.8%），介于 HiPER 竖屏
 * 约 1/4–1/3 的显示区占比区间内，给 8 行键面留出 ≥48dp 行高。
 */
object DisplaySpec {
    /** 表达式输入行字号；HiPER 输入/输出层级中属于中等字阶（要求 22–28sp）。 */
    const val EXPRESSION_SP = 24f

    /** 结果行字号；必须明显大于表达式行（要求 32sp+），且永不自动缩小。 */
    const val RESULT_SP = 34f

    /** 上一行结果/历史预览。 */
    const val HISTORY_SP = 13f

    const val DISPLAY_WEIGHT = 1f
    const val KEYPAD_WEIGHT = 2.6f

    const val DISPLAY_PADDING_H_DP = 12
    const val DISPLAY_PADDING_V_DP = 8

    /** 输入/结果视口最小高度：至少能容纳一行大号字并保留滚动空间。 */
    const val EXPRESSION_VIEWPORT_MIN_DP = 72
    const val RESULT_VIEWPORT_MIN_DP = 72

    val displayHeightShare: Float
        get() = DISPLAY_WEIGHT / (DISPLAY_WEIGHT + KEYPAD_WEIGHT)
}
