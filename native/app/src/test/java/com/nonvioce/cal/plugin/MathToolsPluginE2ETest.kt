package com.nonvioce.cal.plugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.mathplugin.MathToolsPlugin
import com.nonvioce.cal.mathplugin.PlotSampler
import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.SymjaEvalPool
import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.ToolCatalog
import com.nonvioce.cal.tools.computeBinomialRows
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeChiSquareRows
import com.nonvioce.cal.tools.computeCircleEquationRows
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeCycleColoringRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import com.nonvioce.cal.tools.computeHistogramRows
import com.nonvioce.cal.tools.computeHypergeometricRows
import com.nonvioce.cal.tools.computeMixedVarianceRows
import com.nonvioce.cal.tools.computeRegressionRows
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.computeSymmetryRows
import com.nonvioce.cal.tools.computeVectorNormalRows
import com.nonvioce.cal.tools.functionPlotFailureRows
import com.nonvioce.cal.tools.parametricEquationText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 批次 77：`:plugin-math-tools` 17 个工具页注册 + 17 个工具 core 冒烟。
 *
 * 走 MathToolsPlugin.onCreate → PluginEval.host → 宿主 Giac（SymjaEvalPool）真实求值，
 * 覆盖插件侧纯逻辑（不含 Android View/Context）。
 */
class MathToolsPluginE2ETest {

    private class RecordingHost(
        private val evaluator: (String) -> String,
    ) : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("JVM 单测不访问 Android Context")

        val pages = mutableListOf<PluginToolPage>()
        val commands = mutableListOf<PluginConsoleCommand>()
        val evaluateCalls = AtomicInteger(0)

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(PluginToolPage("math-tools", id, name, description, factory))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
            commands.add(PluginConsoleCommand("math-tools", name, help, handler))
        }

        override fun evaluate(expr: String): String {
            evaluateCalls.incrementAndGet()
            return evaluator(expr)
        }

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("JVM 单测不创建公式 View")

        override fun approxDigits(): Int = 10

        override fun isEInk(): Boolean = false

        override fun registerTheme(theme: PluginTheme) = Unit
    }

    @After
    fun clearHost() {
        PluginEval.host = null
    }

    @Test
    fun registersAll17ToolPagesMatchingCatalogAndStableIds() {
        val host = RecordingHost { "unused" }
        MathToolsPlugin().onCreate(host)

        assertEquals(17, host.pages.size)
        assertEquals(17, host.pages.map { it.id }.toSet().size)
        assertEquals(MathToolsPlugin.TOOL_IDS, host.pages.map { it.id })
        assertEquals(ToolCatalog.entries.map { it.name }, host.pages.map { it.name })
        assertEquals(
            ToolCatalog.entries.map { "高中数学工具：${it.name}" },
            host.pages.map { it.description },
        )
        assertTrue("首页 id/名称稳定", host.pages.first().id == "tool-01-cuowei" && host.pages.first().name == "错位相减法")
        assertTrue("末页 id/名称稳定", host.pages.last().id == "tool-17-parametric-plot" && host.pages.last().name == "参数方程绘图")
        assertTrue("不注册控制台命令", host.commands.isEmpty())
    }

    @Test
    fun all17ToolCoresSmokeThroughHostGiacBridge() {
        PluginEval.host = null
        TestEngineBridge.install()
        assertEquals("2", PluginEval.evaluate("1+1"))

        val host = RecordingHost { expr -> SymjaEvalPool.evaluate(expr) }
        MathToolsPlugin().onCreate(host)
        assertEquals(host, PluginEval.host)

        // 1 错位相减法
        val cuoWei = computeCuoWeiRows(listOf("1", "0", "3", "0"), 6)
        assertEquals(5, cuoWei.size)
        assertEquals("3/2", cuoWei[1].text)
        // 2 二项分布
        val binomial = computeBinomialRows(listOf("4", "1/3"), 10).rows
        assertEquals("4/3", binomial[0].text)
        // 3 超几何分布
        val hyper = computeHypergeometricRows(listOf("10", "4", "3"), 10).rows
        assertEquals("6/5", hyper[0].text)
        // 4 卷积分布列
        val conv = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            6,
        )
        assertEquals("1/6 ≈ 0.166667", conv[0].text)
        // 5 卡方检验
        assertEquals("50/63", computeChiSquareRows(listOf("10", "20", "30", "40"), 10)[0].text)
        // 6 线性回归
        val reg = computeRegressionRows(listOf("1 2 3", "2 4 6"), 10)
        assertTrue(reg.isNotEmpty() && reg.all { it.label.isNotBlank() })
        // 7 混合方差
        assertEquals("11/10", computeMixedVarianceRows(listOf("2 3", "1/2 3/2", "1 1"), 10)[0].text)
        // 8 直方图统计
        assertEquals("7/6", computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", ""), 10).rows[0].text)
        // 9 统计图表
        val charts = computeStatisticalCharts("bar", listOf(listOf("A", "0.5"), listOf("B", "2")))
        assertEquals(listOf("A", "B"), charts.labels)
        // 10 分组分配
        assertEquals("150", computeGroupAllocationRows(listOf("5", "3"), 10)[0].text)
        // 11 n 边形染色
        assertEquals("30", computeCycleColoringRows(listOf("5", "3"), 10)[0].text)
        // 12 对称变换
        assertEquals("(-7/5 ≈ -1.4, -1/5 ≈ -0.2)", computeSymmetryRows(listOf("1", "1", "2", "1", "0"), 0, 10)[0].text)
        // 13 圆的方程
        val circle = computeCircleEquationRows(listOf("0", "0", "2", "0", "0", "2"), 10)
        assertEquals("x^2 + y^2 - 2*x - 2*y = 0", circle[0].text)
        // 14 三点法向量
        val vec = computeVectorNormalRows(listOf("0", "0", "0", "1", "0", "0", "0", "1", "0"))
        assertEquals("法向量 AB × AC", vec[0].label)
        // 15 二分法求根
        val bisection = computeBisectionRows(listOf("x^3 - x - 2", "1", "2", "0.0001", "100"))
        assertTrue(Regex("^-?\\d+\\.\\d{6}$").matches(bisection[0].text))
        // 16 函数图像绘制（失败行输出 + 真实采样）
        assertEquals("bad：x", functionPlotFailureRows(listOf("bad：x"))[0].text)
        val ys = PlotSampler.sampleExplicit("x^2", "x", -1.0, 1.0, 5)
        assertEquals(5, ys.size)
        assertEquals(listOf(1.0, 0.25, 0.0, 0.25, 1.0), ys)
        // 17 参数方程绘图（文本 + 真实采样）
        val paramText = parametricEquationText("cos(t)", "sin(t)", "0", "6.3", "0.1", 64)
        assertTrue(paramText.contains("x = cos(t)，y = sin(t)") && paramText.contains("64"))
        val xs = PlotSampler.sampleExplicit("cos(t)", "t", 0.0, 1.0, 3)
        val yParam = PlotSampler.sampleExplicit("sin(t)", "t", 0.0, 1.0, 3)
        assertEquals(3, xs.size)
        assertTrue(xs.all { it.isFinite() } && yParam.all { it.isFinite() })

        assertTrue("17 个工具确实走了宿主求值桥", host.evaluateCalls.get() > 0)
        assertFalse("所有工具不应抛异常", host.pages.isEmpty())
    }
}
