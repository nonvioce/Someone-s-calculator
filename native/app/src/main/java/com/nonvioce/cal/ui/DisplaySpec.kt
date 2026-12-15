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

    /** 历史预览字号（最多放 6 条，不缩字号）。 */
    const val HISTORY_SP = 13f

    /** 历史区在显示区内部的纵向权重（表达式 1.1、结果 1.0）。 */
    const val HISTORY_WEIGHT = 0.75f

    /** 历史最多显示最近 6 条（批次 25 老板要求填满历史区空白；不足时按可用高度自适应）。 */
    const val HISTORY_MAX_VISIBLE = 6

    /** 历史单行估算高度（13sp 等宽 ≈ 20dp）。 */
    const val HISTORY_LINE_DP = 20f

    /** 旧条目透明度：越旧越淡（第 0 新、1 次新、更旧），覆盖最多 6 条。 */
    val HISTORY_FADE_ALPHAS: List<Float> = listOf(1f, 0.84f, 0.73f, 0.64f, 0.56f, 0.5f)

    /** 相邻历史条目之间的纵向间距；批次 15 由 0dp 加大到 4dp。 */
    const val HISTORY_ENTRY_GAP_DP = 4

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

    /** 输入/结果视口最小高度（历史常量；批次 13 起输入/结果行按内容 wrap，不再各占半屏）。 */
    const val EXPRESSION_VIEWPORT_MIN_DP = 72
    const val RESULT_VIEWPORT_MIN_DP = 72

    /** MD3 间距档位里最小的一档：4dp（`Md3Space.space50`）。输入/结果行之间只留它。 */
    const val MIN_MD3_SPACING_DP = 4

    /** 表达式行与结果行之间的间距 = 最小 MD3 档位。 */
    const val INPUT_RESULT_GAP_DP = MIN_MD3_SPACING_DP

    /** 历史区与表达式行之间的间距。 */
    const val HISTORY_GAP_DP = 4

    /**
     * 批次 13：显示区纵向分配结果（纯函数，可 JVM 单测）。
     * 历史区吃掉剩余高度（可滚动），表达式与结果按内容高度相邻，中间只留 [gapDp]。
     */
    data class StackHeights(
        val historyDp: Float,
        val inputDp: Float,
        val resultDp: Float,
        val gapDp: Float,
    ) {
        val usedDp: Float get() = historyDp + inputDp + resultDp + gapDp
    }

    fun stackHeights(
        availableDp: Float,
        inputContentDp: Float,
        resultContentDp: Float,
    ): StackHeights {
        val input = inputContentDp.coerceAtLeast(0f)
        val result = resultContentDp.coerceAtLeast(0f)
        val gap = INPUT_RESULT_GAP_DP.toFloat()
        val remaining = (availableDp - input - result - gap).coerceAtLeast(0f)
        return StackHeights(
            historyDp = remaining,
            inputDp = input,
            resultDp = result,
            gapDp = gap,
        )
    }

    val displayHeightShare: Float
        get() = DISPLAY_WEIGHT / (DISPLAY_WEIGHT + KEYPAD_WEIGHT)
}
