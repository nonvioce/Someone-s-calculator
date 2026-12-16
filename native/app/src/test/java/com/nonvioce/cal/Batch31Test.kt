package com.nonvioce.cal

import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.ExprDocCodec
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.SlotPath
import com.nonvioce.cal.tools.McpPortPolicy
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeBisection
import com.nonvioce.cal.tools.computeMixedVarianceRows
import com.nonvioce.cal.tools.plotMargins
import com.nonvioce.cal.tools.segmentsHaveFinitePoints
import com.nonvioce.cal.tools.PlotPoint
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 31：ToolsActivity/PlotView/EditView、Dart-Kotlin 边界与 ocr2 剩余 medium 收口。 */
class Batch31Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun repoFile(relative: String): String = listOf(
        relative,
        "../$relative",
        "../../$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到仓库文件 $relative")

    private fun expectInputError(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    @Test
    fun toolsActivityBindsModeLabelsByToolNameNotHardcodedIndex() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertFalse("不得再有裸下标 currentTool == 4", src.contains("currentTool == 4"))
        assertFalse("不得再有裸下标 currentTool == 11", src.contains("currentTool == 11"))
        assertTrue("按工具名判定统计图表", src.contains("isToolName(\"统计图表\")"))
        assertTrue("按工具名判定对称变换", src.contains("isToolName(\"对称变换\")"))
        assertTrue(
            "modeLabels 按 tools 名称取模式表",
            src.contains("\"统计图表\" -> chartTypeNames") &&
                src.contains("\"对称变换\" -> symmetryModes"),
        )
        assertTrue("仍保留模式表入口供恢复与刷新共用", src.contains("modeLabels(currentTool)"))
    }

    @Test
    fun toolsActivitySpinnerThemesTextAndSnapshotsPlotRanges() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(
            "Spinner 适配器显式设置文本色（E-Ink 白底可读）",
            src.contains("themedSpinnerAdapter") &&
                src.contains("(view as? TextView)?.setTextColor(textColor)"),
        )
        assertTrue("UI 线程快照四轴范围", src.contains("val plotFrom = plotXMin") &&
            src.contains("val plotTo = plotXMax") && src.contains("val plotYLo = plotYMin") &&
            src.contains("val plotYHi = plotYMax"))
        assertTrue(
            "computeExplicitPlot 不再后台读可变字段",
            src.contains("computeExplicitPlot(values, plotFrom, plotTo, plotYLo, plotYHi)") &&
                src.contains("from: Double,") && src.contains("yMin: Double,"),
        )
        val fn = src.substringAfter("private fun computeExplicitPlot(").substringBefore("private fun computeParametricPlot(")
        assertFalse("采样函数体内不读 plotXMin 等 UI 可变字段", fn.contains("plotXMin"))
    }

    @Test
    fun plotViewScalesMarginsAndExplainsNoFinitePoints() {
        val normal = plotMargins(1000, 800, 10f, 1f)
        assertEquals(50f, normal.left, 0.001f)
        assertEquals(12f, normal.top, 0.001f)
        assertEquals(988f, normal.right, 0.001f)
        assertEquals(774f, normal.bottom, 0.001f)
        val large = plotMargins(1000, 800, 40f, 1f)
        assertTrue("大字体左边距随字号增大", large.left > normal.left)
        assertTrue("大字体底边距给标签留更多空间", large.bottom < normal.bottom)

        assertFalse(segmentsHaveFinitePoints(listOf(listOf(PlotPoint(Double.NaN, 0.0)))))
        assertTrue(segmentsHaveFinitePoints(listOf(listOf(PlotPoint(0.0, 1.0)))))

        val view = source("java/com/nonvioce/cal/ui/PlotView.kt")
        assertTrue("PlotView 使用字号派生边距", view.contains("plotMargins(width, height, textSize, density)"))
        assertTrue("全非有限点画提示", view.contains("没有可绘制的有限点"))
        assertTrue("无障碍描述也包含提示", view.contains("函数图像：没有可绘制的有限点"))
        assertTrue("图例最多 6 条（index >= 5 收口）", view.contains("if (index >= 5) break"))
    }

    @Test
    fun editViewAccessibilityAndKeypadDisplayLabels() {
        val edit = source("java/com/nonvioce/cal/ui/EditView.kt")
        assertTrue("编辑后刷新无障碍描述", edit.contains("updateContentDescription()"))
        assertTrue(
            "内容描述来自表达式，空时退回 hint",
            edit.contains("contentDescription = if (text.isEmpty())") &&
                edit.contains("R.string.hint_input"),
        )
        assertTrue("抬手触发 performClick", edit.contains("performClick()"))
        assertTrue("insertLiteral 支持 display", edit.contains("fun insertLiteral(text: String, display: String? = null)"))
        assertTrue("insertChar 支持 display", edit.contains("fun insertChar(ch: String, display: String? = null)"))

        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("π 显示为 π", calc.contains("\"Pi\" -> \"π\""))
        assertTrue("e 显示为 e", calc.contains("\"E\" -> \"e\""))
        assertTrue("i 显示为 i", calc.contains("\"I\" -> \"i\""))
        assertTrue("∞ 显示为 ∞", calc.contains("\"Infinity\" -> \"∞\""))
        assertTrue("ANS 显示为 ANS", calc.contains("KeyAction.ANS -> input.insertLiteral(\"%\", display = \"ANS\")"))
        assertTrue("CHAR 走 keyDisplay", calc.contains("val display = keyDisplay(key.payload)"))
    }

    @Test
    fun appSettingsSharesMcpPortPolicyAndNoticeMatchesAbout() {
        assertEquals(McpPortPolicy.DEFAULT_PORT, AppSettings.DEFAULT_MCP_PORT)
        assertEquals(McpPortPolicy.MIN_PORT, AppSettings.MIN_PORT)
        assertEquals(McpPortPolicy.MAX_PORT, AppSettings.MAX_PORT)
        assertFalse(AppSettings.isValidPort(McpPortPolicy.MIN_PORT - 1))
        assertTrue(AppSettings.isValidPort(McpPortPolicy.MIN_PORT))
        assertTrue(AppSettings.isValidPort(McpPortPolicy.MAX_PORT))
        assertFalse(AppSettings.isValidPort(McpPortPolicy.MAX_PORT + 1))

        val notice = repoFile("NOTICE.md").lowercase()
        assertTrue("NOTICE 列 AppCompat", notice.contains("appcompat"))
        assertTrue("NOTICE 列 Material Components", notice.contains("material"))
        assertTrue("NOTICE 列 NanoHTTPD", notice.contains("nanohttpd"))
        assertTrue("AboutInfo 仍列 AppCompat 与 Material",
            AboutInfo.DEPENDENCIES.any { it.name.contains("AppCompat") } &&
                AboutInfo.DEPENDENCIES.any { it.name.contains("Material") },
        )
    }

    @Test
    fun functionPaletteGuardsAssetLoadFailure() {
        val src = source("java/com/nonvioce/cal/FunctionPaletteDialog.kt")
        assertTrue("默认参数不再同步裸调 fromAssets", src.contains("catalog: FunctionCatalog? = null"))
        assertTrue("解析失败兜底而非崩溃", src.contains("runCatching") && src.contains("函数列表加载失败"))
        assertFalse("不再有未保护的默认参数调用", src.contains("catalog: FunctionCatalog = FunctionCatalog.fromAssets"))
    }

    @Test
    fun exprDocCodecValidatesSelectionAndCursorPaths() {
        val doc = ExprDoc()
        doc.insert(Lit("a"))
        doc.insert(Lit("b"))
        doc.selectNodeAt(SlotPath.ROOT, 0)
        val raw = ExprDocCodec.encode(doc)

        val restored = ExprDoc()
        ExprDocCodec.decodeInto(restored, raw)
        assertNotNull("合法选区应恢复", restored.selection)
        assertEquals(0, restored.selection!!.start)
        assertEquals(1, restored.selection!!.end)

        val obj = JSONObject(raw)
        val selPath = obj.getJSONObject("selection").getJSONObject("path")
        selPath.put("steps", JSONArray().put(JSONArray().put(99).put(0)))
        val badSel = ExprDoc()
        ExprDocCodec.decodeInto(badSel, obj.toString())
        assertNull("非法选区路径必须丢弃，不能回落根槽删整式", badSel.selection)

        val cursorObj = JSONObject(raw)
        cursorObj.put(
            "cursor",
            JSONObject()
                .put("steps", JSONArray().put(JSONArray().put(7).put(0)))
                .put("offset", 3),
        )
        val badCursor = ExprDoc()
        ExprDocCodec.decodeInto(badCursor, cursorObj.toString())
        assertTrue("非法光标路径回退根槽", badCursor.cursor.steps.isEmpty())
        assertEquals("根槽偏移按子节点数钳制", 2, badCursor.cursor.offset)
    }

    @Test
    fun bisectionHandlesWideEndpointsAndPageCountMatchesRows() {
        val r = computeBisection(-1e308, 1e308, 1e-6, 10) { x -> x }
        assertEquals(0.0, r.root, 0.0)
        assertEquals(1, r.iterations)
        assertEquals(0.0, r.error, 0.0)
        assertEquals(1, r.rows.size)

        val pageSrc = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        assertTrue(
            "迭代计数在 Which/Break 之前递增",
            pageSrc.contains("AppendTo[out,{i+1,aa,bb,c,fc}]; i++; ") &&
                pageSrc.contains("Which[Abs[fc]<tol, Break[], fa*fc<0, bb=c; fb=fc, True, aa=c; fa=fc]]; ") &&
                !pageSrc.contains("fa=fc]; i++]"),
        )
        val dart = repoFile("lib/tools/bisection_core.dart")
        assertTrue("Dart 侧宽区间安全中点", dart.contains("_safeMidpoint(lo, hi)") &&
            dart.contains("lo / 2 + hi / 2"))
        assertFalse("Dart 侧不再裸 Buffer 溢出中点", dart.contains("c = lo + (hi - lo) / 2;"))
    }

    @Test
    fun mixedVariancePageRejectsZeroAndNegativeSamples() {
        assertEquals(
            "各层样本量之和不能为 0",
            expectInputError { computeMixedVarianceRows(listOf("0 0", "1 2", "1 1"), 10) },
        )
        assertEquals(
            "各层样本量必须是非负实数",
            expectInputError { computeMixedVarianceRows(listOf("-1 2", "1 2", "1 1"), 10) },
        )
        assertEquals(
            "各层方差必须是非负实数",
            expectInputError { computeMixedVarianceRows(listOf("1 1", "1 2", "-1 1"), 10) },
        )
    }

    @Test
    fun dartConsoleDeadHelpersRemovedAndValidationTestsStrengthened() {
        val console = repoFile("lib/console_core.dart")
        assertFalse("死代码 consolePlotError 已删除", console.contains("consolePlotError"))
        assertFalse("死代码 consoleNPlan 已删除", console.contains("consoleNPlan"))
        val testSrc = repoFile("test/tool_input_validation_test.dart")
        assertTrue("上限用例记录下发表达式并断言无 Table[", testSrc.contains(
            "expect(exprs.where((e) => e.contains('Table[')), isEmpty);",
        ))
        assertTrue("截断用例断言提示卡 + 无图表", testSrc.contains("find.textContaining('仅显示前 200 项')") &&
            testSrc.contains("expect(find.text('概率分布'), findsNothing);"))
        assertTrue("Dart 批测文件覆盖宽区间二分", repoFile("test/batch31_core_fixes_test.dart").contains("a: -1e308"))
    }
}
