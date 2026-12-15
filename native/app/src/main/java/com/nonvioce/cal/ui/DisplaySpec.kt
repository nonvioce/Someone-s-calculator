package com.nonvioce.cal.ui

/**
 * 显示区版式常量（纯 Kotlin，可 JVM 单测）。
 *
 * 批次 11b：显示区 : 键面 = 1 : 1.6（显示区约占 38.5%），键面撑满到屏幕底部。
 * 表达式 ≥28sp、结果 ≥40sp；仍不缩字号、可滚动。
 */
object DisplaySpec {
    /** 表达式输入行字号；HiPER 输入/输出层级中属于中等字阶（要求 22–28sp）。 */
    const val EXPRESSION_SP = 28f

    /** 结果行字号；必须明显大于表达式行（要求 32sp+），且永不自动缩小。 */
    const val RESULT_SP = 40f

    /** 上一行结果/历史预览。 */
    const val HISTORY_SP = 13f

    const val DISPLAY_WEIGHT = 1f
    const val KEYPAD_WEIGHT = 1.6f

    const val DISPLAY_PADDING_H_DP = 12
    const val DISPLAY_PADDING_V_DP = 8

    /** 输入/结果视口最小高度：至少能容纳一行大号字并保留滚动空间。 */
    const val EXPRESSION_VIEWPORT_MIN_DP = 72
    const val RESULT_VIEWPORT_MIN_DP = 72

    val displayHeightShare: Float
        get() = DISPLAY_WEIGHT / (DISPLAY_WEIGHT + KEYPAD_WEIGHT)
}
