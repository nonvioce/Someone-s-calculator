package com.nonvioce.cal.parity

import com.nonvioce.cal.AppSettings
import com.nonvioce.cal.AppTheme
import com.nonvioce.cal.mathplugin.ChartKind
import com.nonvioce.cal.mathplugin.ChartSpec
import com.nonvioce.cal.mathplugin.MonotoneCubic
import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.ui.DisplaySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 25：老板 8 项 UI/工具反馈的 JVM 断言与源码契约。
 * 1 历史 6 条；2 卷积精确分数；3 卡方 2×2；4 回归直线开关 + 刻度；
 * 5 单调三次平滑；6 输入行重排；7 主题（默认/E-Ink/樱花 + 迁移）。
 */
class Batch25Test {
    init {
        TestEngineBridge.install()
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    private fun readResource(path: String): String = listOf(
        "src/main/$path",
        "app/src/main/$path",
        "native/app/src/main/$path",
        "../plugin-math-tools/src/main/$path",
        "plugin-math-tools/src/main/$path",
        "native/plugin-math-tools/src/main/$path",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到资源 $path")

    // ---------------------------------------------------------------- 1. 历史 6 条

    @Test
    fun historyShowsUpToSixEntries() {
        assertEquals(6, DisplaySpec.HISTORY_MAX_VISIBLE)
        assertEquals(6, DisplaySpec.visibleHistoryCount(200f))
        assertTrue("淡出档位至少 6 档", DisplaySpec.HISTORY_FADE_ALPHAS.size >= 6)
        val entries = (1..9).map { SessionHistoryEntry("$it+1", "${it + 1}") }
        val lines = recentHistoryForPreview(entries, DisplaySpec.HISTORY_MAX_VISIBLE)
        assertEquals(6, lines.size)
        assertEquals("4+1  = 5", lines.first().text)
        assertEquals("9+1  = 10", lines.last().text)
        assertEquals(5, lines.first().fadeIndex)
        assertEquals(0, lines.last().fadeIndex)
        val src = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("历史仍用 DisplaySpec 条数", src.contains("DisplaySpec.HISTORY_MAX_VISIBLE"))
        assertTrue("单行 LaTeX 仍走 TexView", src.contains("setResult(line.tex, line.text, false)"))
        assertTrue("相邻条目间距仍是 4dp 常量", src.contains("DisplaySpec.HISTORY_ENTRY_GAP_DP"))
        assertTrue("历史区仍可纵向滚动", readResource("res/layout/activity_calculator.xml").contains("historyScroll"))
    }

    // ---------------------------------------------------------------- 2. 卷积精确分数

    @Test
    fun convolutionKeepsExactFractionsForRationalAndDecimalInputs() {
        val rows = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            10,
        )
        assertEquals("1/6 ≈ 0.1666666667", rows[0].text)
        assertEquals("1/3 ≈ 0.3333333333", rows[1].text)
        assertEquals("概率总和应精确为 1，不是 1.0", "1", rows.last().text)
        // 输入写小数（0.5 / 0.25）时精确列也必须有理化回分数，不能降级成小数。
        val decimalRows = computeConvolutionRows(
            listOf(ConvRow("0", "0.5"), ConvRow("1", "0.5")),
            listOf(ConvRow("0", "0.25"), ConvRow("1", "0.75")),
            10,
        )
        val firstExact = decimalRows[0].text.substringBefore(" ≈ ")
        assertTrue("精确列应是分数，实际：${decimalRows[0].text}", firstExact.contains("/"))
        assertEquals("1/8 ≈ 0.125", decimalRows[0].text)
        assertTrue(decimalRows[1].text.startsWith("1/2"))
        val logic = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        assertTrue("卷积概率走 Kotlin 精确有理数", logic.contains("fun computeConvolutionRows"))
        assertFalse("不再生成 Rationalize 表达式", logic.contains("Rationalize["))
    }

    // ---------------------------------------------------------------- 3. 卡方 2×2 田字格

    @Test
    fun chiSquareInputsUseTwoByTwoGrid() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(src.contains("FieldSpec(\"a\", \"左上\")"))
        assertTrue(src.contains("FieldSpec(\"b\", \"右上\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"c\", \"左下\")"))
        assertTrue(src.contains("FieldSpec(\"d\", \"右下\", sameRow = true)"))
        assertTrue("同排字段渲染为横向等宽列", src.contains("orientation = LinearLayout.HORIZONTAL") &&
            src.contains("0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f"))
        assertTrue("卡方计算逻辑与图表联动保持不变", src.contains("computeChiSquareRows") &&
            src.contains("ChartKind.STACKED"))
    }

    // ---------------------------------------------------------------- 4. 线性回归

    @Test
    fun regressionLineToggleAndAxesTicks() {
        assertTrue("默认显示回归直线（对齐 Dart 始终显示）", ChartSpec(ChartKind.SCATTER).showRegressionLine)
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue("工具页有回归直线开关", src.contains("显示回归直线") && src.contains("MaterialSwitch"))
        assertTrue("开关状态进 savedInstanceState", src.contains("KEY_REGRESSION_LINE"))
        assertTrue("开关传入 ChartSpec", src.contains("showRegressionLine = regressionShowLine"))
        val chart = source("java/com/nonvioce/cal/ui/ChartView.kt")
        assertTrue("ChartView 依据 showRegressionLine 决定是否画直线",
            chart.contains("s.showRegressionLine && s.line.size >= 2"))
        assertTrue("散点图加 x 轴刻度线", chart.contains("plot.bottom + tickLen"))
        assertTrue("散点图加 y 轴刻度线", chart.contains("plot.left - tickLen"))
        assertTrue("刻度带数字标签", chart.contains("valueLabel(value)"))
        assertTrue("其它图表绘制函数未被破坏",
            chart.contains("private fun drawHistogram") &&
                chart.contains("private fun drawBars") &&
                chart.contains("private fun drawLine") &&
                chart.contains("private fun drawPie") &&
                chart.contains("private fun drawStacked") &&
                chart.contains("private fun drawRadar"))
    }

    // ---------------------------------------------------------------- 5. 折线单调平滑

    @Test
    fun monotoneCubicInterpolationPassesPointsAndNeverOvershoots() {
        val xs = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val ys = doubleArrayOf(0.0, 3.0, 3.0, -1.0, -1.0)
        val segs = MonotoneCubic.segments(xs, ys)
        assertEquals(4, segs.size)
        assertEquals(0.0, segs.first().x0, 0.0)
        assertEquals(0.0, segs.first().y0, 0.0)
        assertEquals(4.0, segs.last().x1, 0.0)
        assertEquals(-1.0, segs.last().y1, 0.0)
        for (seg in segs) {
            val lo = minOf(seg.y0, seg.y1) - 1e-9
            val hi = maxOf(seg.y0, seg.y1) + 1e-9
            for (k in 0..20) {
                val t = k / 20.0
                val y = MonotoneCubic.sampleY(seg, t)
                assertTrue("段内不得越过端点（不过冲）: $y 不在 [$lo, $hi]",
                    y >= lo && y <= hi)
            }
            // 相邻两段在端点处连续相接。
            assertEquals(seg.y1, MonotoneCubic.sampleY(seg, 1.0), 1e-9)
        }
        // 局部极值点切线为 0，平台段保持为 0。
        val tangents = MonotoneCubic.tangents(xs, ys)
        assertEquals(0.0, tangents[2], 1e-12)
        assertEquals(0.0, tangents[3], 1e-12)
        val chart = source("java/com/nonvioce/cal/ui/ChartView.kt")
        assertTrue("折线图接入单调三次 Hermite", chart.contains("MonotoneCubic.segments(xs, ys)"))
        assertFalse("不再使用旧的段内水平控制点 Bézier",
            chart.contains("val cx = (x0 + x1) / 2f"))
    }

    // ---------------------------------------------------------------- 6. 输入框重排

    @Test
    fun pairedAndGridInputsShareRows() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        // 对称变换：点 x/y 同排；直线 A/B/C 同排（三种模式）。
        assertTrue(src.contains("FieldSpec(\"点 y\", \"如 1/2\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"直线 B\", \"如 1\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"直线 C\", \"如 1\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"原直线 C\", \"如 1\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"对称轴 C\", \"如 1\", sameRow = true)"))
        // 圆的方程：三个点各占一行 x/y。
        assertTrue(src.contains("FieldSpec(\"点1 y\", \"如 1/2\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"点2 y\", \"如 1/2\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"点3 y\", \"如 1/2\", sameRow = true)"))
        // 三点法向量：每个点 x/y/z 同排。
        assertTrue(src.contains("FieldSpec(\"点 A 的 y\", \"如 2/3\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"点 A 的 z\", \"如 2/3\", sameRow = true)"))
        assertTrue(src.contains("FieldSpec(\"点 C 的 z\", \"如 2/3\", sameRow = true)"))
        assertTrue("字段标签与 tag 顺序保持", src.contains("edit.tag = \"field_\$k\""))
    }

    // ---------------------------------------------------------------- 7. 主题

    @Test
    fun themeEnumAndMigration() {
        // 批次 86：E-Ink 移出本体改为插件主题，内置只剩默认 / 樱花。
        assertEquals(listOf("default", "sakura"), AppTheme.entries.map { it.storageValue })
        assertEquals(AppTheme.SAKURA, AppTheme.from("sakura"))
        assertEquals(AppTheme.DEFAULT, AppTheme.from("default"))
        assertNull("无存档字符串时由 theme() 回落默认", AppTheme.from(null))
        assertNull("eink 不再是内置主题存储值", AppTheme.from("eink"))
        assertNull(AppTheme.from("bogus"))
        val settings = source("java/com/nonvioce/cal/AppSettings.kt")
        assertTrue("主题持久化键", settings.contains("const val KEY_THEME = \"theme\""))
        assertTrue("旧 eInk 布尔键迁移为 LEGACY_EINK_VALUE", settings.contains("p.getBoolean(KEY_EINK, false)"))
        assertTrue("插件主题存储值前缀", settings.contains("const val PLUGIN_THEME_PREFIX = \"plugin:\""))
        assertTrue("非法存档回落到旧键/默认", settings.contains("AppTheme.from(stored) != null"))
        assertTrue("setThemeValue 同步旧键", settings.contains("putBoolean(KEY_EINK, value == LEGACY_EINK_VALUE)"))
        assertFalse("旧 eInk() 兼容读取已随内置主题移除", settings.contains("fun eInk(context: Context)"))
        val themes = source("java/com/nonvioce/cal/AppThemes.kt")
        assertTrue("Sakura 走 Theme_Cal_Sakura", themes.contains("R.style.Theme_Cal_Sakura"))
        assertTrue("Sakura 系统栏用浅色图标策略", themes.contains("theme == AppTheme.SAKURA"))
        assertTrue("插件主题按 plugin:pid:tid 查已注册主题", themes.contains("PluginManager.findTheme(context, ref.first, ref.second)"))
        assertTrue("旧版 \"eink\" 按主题 id 迁移到已注册插件主题", themes.contains("PluginManager.findThemeById(context, value)"))
        assertTrue("插件主题系统栏图标深浅按 palette.lightSystemBars", themes.contains("resolved.palette?.lightSystemBars"))
    }

    @Test
    fun sakuraThemeUsesMd3RolesAndAllActivitiesApplyIt() {
        val xml = readResource("res/values/themes.xml")
        val colors = readResource("res/values/colors.xml")
        assertTrue(xml.contains("Theme.Cal.Sakura"))
        for (attr in listOf(
            "colorPrimary", "colorOnPrimary", "colorPrimaryContainer", "colorOnPrimaryContainer",
            "colorSecondary", "colorOnSecondary", "colorSecondaryContainer",
            "colorTertiary", "colorTertiaryContainer", "colorError", "colorSurface",
            "colorOnSurface", "colorSurfaceVariant", "colorOnSurfaceVariant",
            "colorOutline", "colorOutlineVariant", "colorSurfaceContainerHigh",
            "colorSurfaceContainerHighest",
        )) {
            assertTrue("樱花主题应覆盖 MD3 角色 $attr", xml.contains("<item name=\"$attr\">@color/sakura_"))
        }
        assertTrue("樱花主色角色", colors.contains("<color name=\"sakura_primary\">#B4436C</color>"))
        for (rel in listOf(
            "java/com/nonvioce/cal/CalculatorActivity.kt",
            "java/com/nonvioce/cal/SettingsActivity.kt",
            "java/com/nonvioce/cal/AboutActivity.kt",
            "java/com/nonvioce/cal/ui/ConsoleActivity.kt",
        )) {
            val src = source(rel)
            assertTrue("$rel 启动时应用主题", src.contains("AppThemes.apply(this, appTheme)"))
            assertTrue("$rel onResume 检测主题切换（含插件主题）重建", src.contains("AppThemes.key(this)") &&
                src.contains("recreate()"))
        }
        val settings = source("java/com/nonvioce/cal/SettingsActivity.kt")
        assertTrue("设置页统一成主题单选", settings.contains("buildThemeSelector") &&
            settings.contains("RadioGroup") && settings.contains("AppTheme.entries"))
        assertFalse("旧 E-Ink 开关已并入主题选择", settings.contains("private fun buildEInkSwitch"))
        assertTrue("选择后落盘并立即重建", settings.contains("AppSettings.setThemeValue(this@SettingsActivity, chosen)"))
    }
}
