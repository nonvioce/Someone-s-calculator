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

    /** 历史预览字号（只允许放 3–5 条，不缩字号）。 */
    const val HISTORY_SP = 13f

    /** 历史区在显示区内部的纵向权重（表达式 1.1、结果 1.0）。 */
    const val HISTORY_WEIGHT = 0.75f

    /** 历史最多显示最近 4 条（老板要求 3–5 条；不足时按可用高度自适应）。 */
    const val HISTORY_MAX_VISIBLE = 4

    /** 历史单行估算高度（13sp 等宽 ≈ 20dp）。 */
    const val HISTORY_LINE_DP = 20f

    /** 旧条目透明度：越旧越淡（第 0 新、1 次新、更旧）。 */
    val HISTORY_FADE_ALPHAS: List<Float> = listOf(1f, 0.78f, 0.62f, 0.5f)

    /**
     * 按可用高度截断历史条数：0 高度返回 0；否则至少 1 条、最多 [max]。
     * 纯函数，供 UI 与 JVM 单测共用。
     */
    fun visibleHistoryCount(
        availableHeightDp: Float,
        max: Int = HISTORY_MAX_VISIBLE,
        lineHeightDp: Float = HISTORY_LINE_DP,
    ): Int {
        if (max <= 0 || availableHeightDp <= 0f || lineHeightDp <= 0f) return 0
        return (availableHeightDp / lineHeightDp).toInt().coerceIn(1, max)
    }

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
