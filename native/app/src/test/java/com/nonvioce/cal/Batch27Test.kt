package com.nonvioce.cal

import com.nonvioce.cal.tools.McpConcurrencyGate
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeChiSquare
import com.nonvioce.cal.tools.computeHistogram
import com.nonvioce.cal.tools.computeLineAboutLine
import com.nonvioce.cal.tools.computeMixedVariance
import com.nonvioce.cal.tools.computePointAboutLine
import com.nonvioce.cal.tools.planConsoleCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 27：关于页链接可点 + ocr2 medium 回归（纯 JVM / 源码契约）。 */
class Batch27Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun aboutInfoUrls(): List<String> =
        listOf(AboutInfo.REPO_URL) + AboutInfo.DEPENDENCIES.map { it.url }

    private inline fun expectToolError(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    @Test
    fun aboutLinksUseClickableSpansAndOpenBrowser() {
        val src = source("java/com/nonvioce/cal/AboutActivity.kt")
        assertTrue("链接文本应使用 ClickableSpan", src.contains("ClickableSpan()"))
        assertTrue("链接文本应使用 SpannableString", src.contains("SpannableString(text)"))
        assertTrue("应设置 linksClickable", src.contains("linksClickable = true"))
        assertTrue("应设置 LinkMovementMethod", src.contains("movementMethod = LinkMovementMethod.getInstance()"))
        assertTrue("点击高亮应透明", src.contains("highlightColor = Color.TRANSPARENT"))
        assertTrue("点击回调应构造 ACTION_VIEW Intent", src.contains("Intent(Intent.ACTION_VIEW, uri)"))
        assertTrue("应先校验 http/https scheme", src.contains("uri.scheme != \"http\" && uri.scheme != \"https\""))
        assertTrue("打开失败应提示", src.contains("AboutInfo.OPEN_URL_FAIL"))
        assertTrue("链接颜色走主题 colorPrimary", src.contains("R.attr.colorPrimary"))
        assertTrue("第三色走主题 colorTertiary", src.contains("R.attr.colorTertiary"))
        assertTrue("不再只复制链接", !src.contains("copyLink("))
        assertTrue("不再依赖剪贴板复制", !src.contains("ClipboardManager"))
    }

    @Test
    fun allAboutUrlsAreHttps() {
        assertTrue(AboutInfo.DEPENDENCIES.isNotEmpty())
        for (url in aboutInfoUrls()) {
            assertTrue("关于页链接必须是 https：$url", url.startsWith("https://"))
        }
    }

    @Test
    fun mcpConcurrencyGateCapsConcurrentRequests() {
        val gate = McpConcurrencyGate(2)
        assertTrue(gate.tryEnter())
        assertTrue(gate.tryEnter())
        assertFalse("超过上限应拒绝", gate.tryEnter())
        assertEquals(0, gate.availablePermits)
        gate.exit()
        assertTrue("释放后可再次进入", gate.tryEnter())
        assertFalse(gate.tryEnter())
        val src = source("java/com/nonvioce/cal/McpServer.kt")
        assertTrue("MCP POST 接入并发闸门", src.contains("McpConcurrencyGate()") && src.contains("requestGate.tryEnter()"))
        assertTrue("并发超限回 -32603", src.contains("Server busy") && src.contains("-32603"))
        assertTrue("finally 释放闸门", src.contains("finally") && src.contains("requestGate.exit()"))
    }

    @Test
    fun plotViewReusesPathAndMathRenderReusesPaint() {
        val plot = source("java/com/nonvioce/cal/ui/PlotView.kt")
        assertTrue("复用 Path.rewind", plot.contains("reusePath.rewind()"))
        assertFalse("onDraw 内不再每段新建 Path", plot.contains("val path = Path()"))
        assertFalse("不再每帧重复 splitPlotSegments", plot.contains("splitPlotSegments("))
        assertTrue("设置无障碍描述", plot.contains("contentDescription = \"函数图像："))
        val render = source("java/com/nonvioce/cal/ui/MathRender.kt")
        assertTrue("MathRender 复用 Paint", render.contains("private val paint = Paint(Paint.ANTI_ALIAS_FLAG)"))
        assertEquals(
            "drawInk 不再每笔 new Paint（仅 measurer 与 renderer 两个字段）",
            2,
            Regex("val paint = Paint\\(Paint.ANTI_ALIAS_FLAG\\)").findAll(render).count(),
        )
        assertTrue("缓存 Typeface", render.contains("typefaces.getOrPut"))
    }

    @Test
    fun consoleStateCapsAndTouchTargets() {
        val src = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("历史状态最多保存 50 条", src.contains("STATE_ENTRY_SAVE_MAX = 50"))
        assertTrue("Bundle 总字符预算", src.contains("STATE_ENTRY_CHAR_BUDGET"))
        assertTrue("单字段截断", src.contains("STATE_FIELD_CHAR_LIMIT"))
        assertTrue("typed 上限", src.contains("TYPED_MAX = 200") && src.contains("typed.size >= TYPED_MAX"))
        assertTrue("补全与帮助行最小高度 48dp", Regex("minimumHeight = dp\\(48\\)").findAll(src).count() >= 2)
    }

    @Test
    fun navigationAndNotificationTargets() {
        val xml = source("res/layout/activity_calculator.xml")
        assertTrue("顶栏触控高度 48dp", xml.contains("android:layout_height=\"48dp\""))
        val nav = source("java/com/nonvioce/cal/ui/NavRailView.kt")
        assertFalse("图标按钮宽度不再 44dp", nav.contains("dp(44)"))
        assertTrue("菜单按钮宽度使用 NavRailMetrics.MENU_BUTTON_DP", nav.contains("dp(NavRailMetrics.MENU_BUTTON_DP)"))
        assertTrue("右侧动作按钮宽度使用 NavRailMetrics.ACTION_BUTTON_DP", nav.contains("dp(NavRailMetrics.ACTION_BUTTON_DP)"))
        val metrics = source("java/com/nonvioce/cal/ui/NavRailMetrics.kt")
        assertTrue("MENU_BUTTON_DP 为 48dp", metrics.contains("MENU_BUTTON_DP = 48"))
        assertTrue("ACTION_BUTTON_DP 为 48dp", metrics.contains("ACTION_BUTTON_DP = 48"))
        val settings = source("java/com/nonvioce/cal/SettingsActivity.kt")
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(
            "设置页直接启动 MCP 前台服务，不再申请通知权限",
            settings.contains("ContextCompat.startForegroundService(") &&
                !settings.contains("requestPermissions("),
        )
        assertTrue(
            "主界面直接启动 MCP 前台服务，不再申请通知权限",
            calc.contains("ContextCompat.startForegroundService(") &&
                !calc.contains("requestPermissions("),
        )
        val manifest = source("AndroidManifest.xml")
        assertFalse("最小权限：清单不应声明 POST_NOTIFICATIONS", manifest.contains("POST_NOTIFICATIONS"))
        val helperCandidates = listOf(
            "src/main/java/com/nonvioce/cal/McpNotificationPermission.kt",
            "app/src/main/java/com/nonvioce/cal/McpNotificationPermission.kt",
            "native/app/src/main/java/com/nonvioce/cal/McpNotificationPermission.kt",
        )
        assertTrue(
            "不再保留通知权限申请入口文件",
            helperCandidates.none { File(it).exists() },
        )
    }

    @Test
    fun toolsStateSavesListInputsAndPlotRanges() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        for (key in listOf(
            "KEY_CHART_ROWS", "KEY_CONV_X", "KEY_CONV_Y", "KEY_PLOT_FN_ROWS",
            "KEY_PLOT_XMIN", "KEY_PLOT_XMAX", "KEY_PLOT_YMIN", "KEY_PLOT_YMAX",
        )) {
            assertTrue("应保存并恢复 $key", src.contains("outState.put") && src.contains(key))
        }
        assertTrue("恢复统计图表行数", src.contains("if (restoredChartRows > 0) restoredChartRows else 5"))
        assertTrue("恢复卷积行值", src.contains("savedX != null && savedX.isNotEmpty()"))
        assertTrue("恢复函数行数", src.contains("restoredPlotFnRows.coerceIn(1, 5)"))
    }

    @Test
    fun toolCoreBoundaryValidationMatchesDart() {
        assertEquals("组距 d 必须大于 0", expectToolError { computeHistogram(0.0, -1.0, listOf(0.5, 0.5), null) })
        assertEquals("各组频率必须是非负有限实数", expectToolError {
            computeHistogram(0.0, 1.0, listOf(Double.NaN, 1.0), null)
        })
        assertEquals("各层样本量必须是非负实数", expectToolError {
            computeMixedVariance(listOf(-1.0, 2.0), listOf(1.0, 2.0), listOf(1.0, 1.0))
        })
        assertEquals("各层方差必须是非负实数", expectToolError {
            computeMixedVariance(listOf(1.0, 2.0), listOf(1.0, 2.0), listOf(-1.0, 1.0))
        })
        assertEquals("列联表计数必须是有限实数", expectToolError {
            computeChiSquare(Double.NaN, 1.0, 1.0, 1.0)
        })
        assertEquals("直线系数的绝对值过大（A²+B² 溢出）", expectToolError {
            computePointAboutLine(1.0, 2.0, 1e200, 0.0, 0.0)
        })
        assertEquals("直线系数的绝对值过大（A²+B² 溢出）", expectToolError {
            computeLineAboutLine(1.0, 0.0, 0.0, 1e200, 0.0, 0.0)
        })
        assertEquals(-1.0, computePointAboutLine(1.0, 2.0, 1.0, 0.0, 0.0).x, 1e-12)
    }

    @Test
    fun consoleUnicodeWhitespaceMatchesDart() {
        for (sep in listOf("　", " ")) {
            val plan = planConsoleCommand("plot${sep}x^2")
            assertTrue("全角/NBSP 空白应识别 plot 命令（$sep）", plan != null && plan.command.name == "plot")
            assertEquals("x^2", plan!!.expr)
            val clear = planConsoleCommand("clear${sep}a")
            assertTrue(clear != null && clear.command.name == "clear")
            assertEquals("a", clear!!.varName)
            assertEquals(null, planConsoleCommand("  ${sep} "))
        }
    }
}
