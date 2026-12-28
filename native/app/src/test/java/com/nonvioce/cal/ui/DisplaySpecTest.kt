package com.nonvioce.cal.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 9b：显示区/键面版式的纯 JVM 约束（不依赖 Android 运行时）。
 * 字体/比例常量断言 + 源码契约断言（布局层级、滚动方向、显示字号接入、键面状态层）。
 */
class DisplaySpecTest {

    @Test
    fun typographyHierarchyMatchesHiperInputOutputLevels() {
        assertTrue("表达式字号应 ≥28sp：${DisplaySpec.EXPRESSION_SP}",
            DisplaySpec.EXPRESSION_SP >= 28f)
        assertTrue("结果字号应 ≥40sp：${DisplaySpec.RESULT_SP}", DisplaySpec.RESULT_SP >= 40f)
        assertTrue("结果字号必须大于表达式字号", DisplaySpec.RESULT_SP > DisplaySpec.EXPRESSION_SP)
        assertTrue("历史预览字号必须小于表达式字号", DisplaySpec.HISTORY_SP < DisplaySpec.EXPRESSION_SP)
        assertTrue("结果/表达式比例应在 1.3–1.6 之间",
            DisplaySpec.RESULT_SP / DisplaySpec.EXPRESSION_SP in 1.3f..1.6f)
    }

    @Test
    fun displayShareStaysInHiperPortraitRange() {
        assertTrue("显示区占比应约 38%（1 : 1.6）：${DisplaySpec.displayHeightShare}",
            DisplaySpec.displayHeightShare in 0.36f..0.40f)
        assertTrue("显示区 + 键面权重之和 > 0", DisplaySpec.DISPLAY_WEIGHT + DisplaySpec.KEYPAD_WEIGHT > 0f)
        assertTrue("显示区 : 键面 = 1 : 1.6",
            kotlin.math.abs(DisplaySpec.KEYPAD_WEIGHT / DisplaySpec.DISPLAY_WEIGHT - 1.6f) < 0.01f)
    }

    @Test
    fun historyRegionHasMultiLineConstantsAndCountClamp() {
        assertTrue("历史区权重应为正：${DisplaySpec.HISTORY_WEIGHT}", DisplaySpec.HISTORY_WEIGHT > 0f)
        assertTrue("历史字号固定且小于表达式：${DisplaySpec.HISTORY_SP}",
            DisplaySpec.HISTORY_SP > 0f && DisplaySpec.HISTORY_SP < DisplaySpec.EXPRESSION_SP)
        assertEquals("批次 25：历史最多显示 6 条", 6, DisplaySpec.HISTORY_MAX_VISIBLE)
        assertTrue("淡出档位覆盖 6 条", DisplaySpec.HISTORY_FADE_ALPHAS.size >= 6)
        assertEquals("高度为 0 不显示", 0, DisplaySpec.visibleHistoryCount(0f))
        assertEquals("高度不够也至少 1 条", 1, DisplaySpec.visibleHistoryCount(8f))
        assertEquals("按高度自适应", 3, DisplaySpec.visibleHistoryCount(70f))
        assertEquals("不能超过上限", DisplaySpec.HISTORY_MAX_VISIBLE, DisplaySpec.visibleHistoryCount(999f))
        assertTrue("越旧越淡", DisplaySpec.HISTORY_FADE_ALPHAS.first() > DisplaySpec.HISTORY_FADE_ALPHAS.last())
    }

    @Test
    fun historyPreviewTakesRecentEntriesOldToNewWithCappedCount() {
        val entries = (1..8).map {
            com.nonvioce.cal.parity.SessionHistoryEntry("$it+1", "${it + 1}")
        }
        val lines = com.nonvioce.cal.parity.recentHistoryForPreview(entries, DisplaySpec.HISTORY_MAX_VISIBLE)
        assertEquals(DisplaySpec.HISTORY_MAX_VISIBLE, lines.size)
        assertEquals("3+1  = 4", lines.first().text)
        assertEquals("8+1  = 9", lines.last().text)
        assertEquals("最新 fadeIndex=0", 0, lines.last().fadeIndex)
        assertEquals("最旧淡出档位", DisplaySpec.HISTORY_MAX_VISIBLE - 1, lines.first().fadeIndex)
        assertTrue("max<=0 返回空", com.nonvioce.cal.parity.recentHistoryForPreview(entries, 0).isEmpty())
        assertTrue("空历史返回空", com.nonvioce.cal.parity.recentHistoryForPreview(emptyList(), 4).isEmpty())
    }

    @Test
    fun viewportMinimumsAndPaddingArePositive() {
        assertTrue(DisplaySpec.EXPRESSION_VIEWPORT_MIN_DP >= 64)
        assertTrue(DisplaySpec.RESULT_VIEWPORT_MIN_DP >= 64)
        assertTrue(DisplaySpec.DISPLAY_PADDING_H_DP > 0)
        assertTrue(DisplaySpec.DISPLAY_PADDING_V_DP > 0)
    }

    @Test
    fun layoutKeepsHiperLayersAndBothScrollAxes() {
        val xml = source("res/layout/activity_calculator.xml").readText()
        assertTrue(xml.contains("android:id=\"@+id/historyPreview\""))
        assertTrue("历史区应可滚动", xml.contains("android:id=\"@+id/historyScroll\""))
        assertTrue("历史区权重应落 0.75", xml.contains("android:layout_weight=\"0.75\""))
        assertFalse("历史预览不能再限制单行", xml.contains("maxLines=\"1\""))
        assertTrue(xml.contains("android:id=\"@+id/input\""))
        assertTrue(xml.contains("android:id=\"@+id/result\""))
        assertTrue("表达式/结果必须用自绘 EditView", xml.contains("com.nonvioce.cal.ui.EditView"))
        assertTrue("结果必须用自绘 TexView", xml.contains("com.nonvioce.cal.ui.TexView"))
        assertFalse("不能再包一个 EditText", xml.contains("<EditText"))
        assertTrue("需要纵向滚动容器", xml.contains("<ScrollView"))
        assertTrue("需要横向滚动容器", xml.contains("<HorizontalScrollView"))
        assertTrue("显示区应占纵向权重", xml.contains("android:layout_weight=\"1\""))
        assertTrue("键面应按 1.6 权重配合 DisplaySpec", xml.contains("android:layout_weight=\"1.6\""))
        assertFalse("结果区不能启用自动缩字号",
            xml.contains("autoSizeTextType") || xml.contains("autoSizeMaxTextSize"))
        assertTrue("表达式输入应右对齐", xml.contains("gravity=\"end\"") || xml.contains("gravity=\"end|center_vertical\""))
    }

    @Test
    fun activityWiresDisplaySpecFontsAndKeypadPages() {
        val src = source("java/com/nonvioce/cal/CalculatorActivity.kt").readText()
        assertTrue("表达式字号应取 DisplaySpec", src.contains("DisplaySpec.EXPRESSION_SP"))
        assertTrue("结果字号应取 DisplaySpec", src.contains("DisplaySpec.RESULT_SP"))
        assertTrue("应使用 historyPreview 历史预览", src.contains("historyPreview"))
        assertTrue("历史预览应走 recentHistoryForPreview", src.contains("recentHistoryForPreview"))
        assertTrue("历史预览使用 DisplaySpec 条数", src.contains("DisplaySpec.HISTORY_MAX_VISIBLE"))
        assertTrue("键面应传分页集合", src.contains("keypad.setPages(CalcKeypad.pages"))
        assertFalse("不再使用旧的 sourceLine 调试行", src.contains("sourceLine"))
    }

    @Test
    fun keypadViewUsesStateLayerAndTouchTargetMetrics() {
        val src = source("java/com/nonvioce/cal/keypad/KeypadView.kt").readText()
        assertTrue("自绘键面按下态应使用 MD3 state layer", src.contains("STATE_LAYER_ALPHA"))
        assertTrue("键帽触控目标应走 KeypadSpec", src.contains("KeypadSpec.KEY_MIN_TOUCH_DP"))
        assertTrue("圆角应走 KeypadSpec", src.contains("KeypadSpec.KEY_CORNER_DP"))
        assertTrue("间距应走 KeypadSpec", src.contains("KeypadSpec.KEY_GAP_DP"))
        assertTrue("分页标签应可切换（单页时隐藏）", src.contains("selectPage"))
        assertTrue("插件主题描边按 palette.outlineWidthDp（E-Ink 1dp 黑边）",
            src.contains("strokePaint.strokeWidth = dp(p.outlineWidthDp).toFloat()") &&
                src.contains("p.outlineWidthDp > 0"))
        assertFalse("键行不能再用 aspectRatio 写死高度", src.contains("aspectRatio"))
        assertTrue("键行按可用高度均分", src.contains("availableH") && src.contains("rowH"))
        assertFalse("KeypadView 不得写死品牌 hex 色值", Regex("#[0-9A-Fa-f]{6}").containsMatchIn(src))
    }

    private fun source(relative: String): File = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")
}
