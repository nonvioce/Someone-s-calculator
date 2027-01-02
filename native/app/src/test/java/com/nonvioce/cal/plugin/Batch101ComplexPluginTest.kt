package com.nonvioce.cal.plugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.complexplugin.ComplexAnalysisPlugin
import com.nonvioce.cal.complexplugin.ComplexInputException
import com.nonvioce.cal.complexplugin.ComplexEval
import com.nonvioce.cal.complexplugin.Contour
import com.nonvioce.cal.complexplugin.computeIntegral
import com.nonvioce.cal.complexplugin.computePlot
import com.nonvioce.cal.complexplugin.computeResidue
import com.nonvioce.cal.complexplugin.contourGeometry
import com.nonvioce.cal.complexplugin.findPoles
import com.nonvioce.cal.complexplugin.numericIntegral
import com.nonvioce.cal.complexplugin.parseNumberList
import com.nonvioce.cal.complexplugin.scanPoles
import com.nonvioce.cal.tools.SymjaEvalPool
import java.io.File
import kotlin.math.PI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 批次 101：复变函数插件（复积分 / 留数 / 围道与奇点图）真实 Giac 真值断言。
 */
class Batch101ComplexPluginTest {

    private class RecordingHost : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("JVM 单测不访问 Android Context")

        val pages = mutableListOf<PluginToolPage>()
        var evaluateCalls = 0

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(PluginToolPage("complex-analysis", id, name, description, factory))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) = Unit

        override fun evaluate(expr: String): String {
            evaluateCalls++
            return SymjaEvalPool.evaluate(expr)
        }

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("单测不创建公式 View")

        override fun approxDigits(): Int = 10

        override fun isEInk(): Boolean = false

        override fun registerTheme(theme: PluginTheme) = Unit
    }

    @Before
    fun setUp() {
        ComplexEval.host = null
        ComplexEval.testEvaluator = { expr -> SymjaEvalPool.evaluate(expr) }
    }

    @After
    fun tearDown() {
        ComplexEval.host = null
        ComplexEval.testEvaluator = null
    }

    private fun complexOf(expr: String): Pair<Double, Double> {
        val out = ComplexEval.evaluate("evalf([re(($expr)), im(($expr))], 12)").trim()
        val nums = parseNumberList(out)
        assertEquals("无法解析坐标：$expr -> $out", 2, nums.size)
        val re = nums[0]
        val im = nums[1]
        assertNotNull("Re 解析失败：$out", re)
        assertNotNull("Im 解析失败：$out", im)
        return re!! to im!!
    }

    private fun assertComplex(
        actualExpr: String,
        expRe: Double,
        expIm: Double,
        tol: Double = 1e-5,
        label: String = "",
    ) {
        val (re, im) = complexOf(actualExpr)
        assertEquals("$label Re（expr=$actualExpr）", expRe, re, tol)
        assertEquals("$label Im（expr=$actualExpr）", expIm, im, tol)
    }

    private fun repoFile(relative: String): String {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
            File("../../../$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到仓库文件 $relative（cwd=${File(".").absolutePath}）")
    }

    // ---------------------------------------------------------------- 入口 / 清单

    @Test
    fun pluginRegistersThreePagesAndManifestMatches() {
        val host = RecordingHost()
        ComplexAnalysisPlugin().onCreate(host)
        assertEquals(3, host.pages.size)
        assertEquals(
            listOf("complex-integral", "complex-residue", "complex-plane"),
            host.pages.map { it.id },
        )
        assertEquals(listOf("复积分", "留数", "围道与奇点图"), host.pages.map { it.name })
        assertTrue(host.pages.all { it.description.isNotBlank() })
        assertEquals("注册阶段不触发求值", 0, host.evaluateCalls)

        val manifest = PluginManifest.parse(
            repoFile("native/plugin-complex-analysis/src/main/assets/manifest.json"),
        )
        assertEquals("complex-analysis", manifest.id)
        assertEquals("复变函数", manifest.name)
        assertEquals("1.1.0", manifest.version)
        assertEquals(3, manifest.apiVersion)
        assertEquals("2.1.2", manifest.minAppVersion)
        assertEquals("com.nonvioce.cal.complexplugin.ComplexAnalysisPlugin", manifest.entry)
        assertTrue(manifest.description.isNotBlank())
        assertFalse(manifest.permissions.toString().contains("storage"))
    }

    // ---------------------------------------------------------------- 留数真值

    @Test
    fun residueClassicValues() {
        val r1 = computeResidue("1/(z^2+1)", "i", 12)
        assertComplex(r1.exact, 0.0, -0.5, label = "Res 1/(z^2+1) at i")
        assertTrue(r1.kind?.contains("极点") == true)

        val r2 = computeResidue("exp(z)/z^5", "0", 12)
        assertComplex(r2.exact, 1.0 / 24.0, 0.0, label = "Res exp(z)/z^5 at 0")
        assertTrue(r2.kind?.contains("极点") == true)

        val r3 = computeResidue("1/(z-1)^2", "1", 12)
        assertComplex(r3.exact, 0.0, 0.0, label = "Res 1/(z-1)^2 at 1")
        assertTrue(r3.kind?.contains("极点") == true)

        val r4 = computeResidue("sin(z)/z", "0", 12)
        // sin(z)/z 在 0 解析：留数为 0（lim = 1 是可去奇点判定，不是留数）。
        assertComplex(r4.exact, 0.0, 0.0, label = "Res sin(z)/z at 0")
        assertTrue(r4.kind?.contains("可去") == true)

        val r5 = computeResidue("1/(z*(z-1))", "0", 12)
        assertComplex(r5.exact, -1.0, 0.0, label = "Res 1/(z(z-1)) at 0")
        val r6 = computeResidue("1/(z*(z-1))", "1", 12)
        assertComplex(r6.exact, 1.0, 0.0, label = "Res 1/(z(z-1)) at 1")
    }

    // ---------------------------------------------------------------- 复积分真值

    @Test
    fun circleIntegralsByResidueTheorem() {
        val out1 = computeIntegral("1/(z^2+1)", Contour.Circle("0", "2"), 12)
        assertTrue("圆围道应走留数定理：${out1.method}", out1.method.contains("留数定理"))
        assertNotNull(out1.exact)
        assertComplex(out1.exact!!, 0.0, 0.0, label = "∮ dz/(z^2+1) |z|=2")

        val out2 = computeIntegral("1/(z^2+1)", Contour.Circle("i", "1"), 12)
        assertTrue(out2.method.contains("留数定理"))
        assertNotNull(out2.exact)
        assertComplex(out2.exact!!, PI, 0.0, label = "∮ dz/(z^2+1) |z-i|=1")

        val out3 = computeIntegral("exp(z)/z^5", Contour.Circle("0", "1"), 12)
        assertTrue(out3.method.contains("留数定理"))
        assertNotNull(out3.exact)
        assertComplex(out3.exact!!, 0.0, PI / 12.0, label = "∮ e^z/z^5 dz |z|=1")
    }

    @Test
    fun segmentRectangleAndCustomContourIntegrals() {
        val seg = computeIntegral("z^2", Contour.Segment("0", "1+i"), 12)
        assertComplex(seg.exact ?: seg.approx, -2.0 / 3.0, 2.0 / 3.0, tol = 1e-4, label = "∫ z^2 dz 0→1+i")

        val rect = computeIntegral("z^2", Contour.Rectangle("-1-i", "2", "2"), 12)
        assertComplex(rect.exact ?: rect.approx, 0.0, 0.0, tol = 1e-4, label = "∮ z^2 dz 矩形")

        val custom = computeIntegral("1", Contour.Custom("exp(i*t)", "0", "pi"), 12)
        assertComplex(custom.exact ?: custom.approx, -2.0, 0.0, tol = 1e-4, label = "∫ exp(it)' dt 0→π")
    }

    @Test
    fun numericSimpsonFallbackMatchesResidueTheorem() {
        val numeric = numericIntegral("1/z", Contour.Circle("0", "1"), 10)
        assertNotNull(numeric)
        assertComplex(numeric!!, 0.0, 2.0 * PI, tol = 2e-3, label = "Simpson ∮ dz/z")
    }

    // ---------------------------------------------------------------- 极点 / 绘图数据

    @Test
    fun poleAndZeroDetection() {
        val poles = findPoles("1/(z^2+1)")
        assertNotNull(poles)
        assertEquals(2, poles!!.size)
        val reals = poles.map { complexOf(it) }
        assertTrue(reals.any { kotlin.math.abs(it.first) < 1e-6 && kotlin.math.abs(it.second - 1.0) < 1e-6 })
        assertTrue(reals.any { kotlin.math.abs(it.first) < 1e-6 && kotlin.math.abs(it.second + 1.0) < 1e-6 })

        val plot = computePlot("(z^2-1)/(z^2+1)", Contour.Circle("0", "2"), 10)
        assertEquals(97, plot.contour.points.size)
        assertEquals(4, plot.singularities.size)
        assertEquals(2, plot.singularities.count { it.isZero })
        assertEquals(2, plot.singularities.count { !it.isZero })
        assertTrue(plot.singularities.filter { !it.isZero }.all { it.kind.contains("极点") })
        assertTrue(plot.bounds.xMin < plot.bounds.xMax && plot.bounds.yMin < plot.bounds.yMax)
        assertTrue(plot.bounds.xMax - plot.bounds.xMin >= 2.0)
    }

    @Test
    fun contourGeometryRealSampling() {
        val circle = contourGeometry(Contour.Circle("0", "2"), 10)
        assertEquals(97, circle.points.size)
        assertEquals(2.0, circle.points.first().x, 1e-6)
        assertEquals(0.0, circle.points.first().y, 1e-6)

        val custom = contourGeometry(Contour.Custom("exp(i*t)", "0", "pi"), 10)
        assertEquals(65, custom.points.size)
        assertFalse("半圆参数曲线是开放曲线，不应补弦", custom.closed)
        assertEquals(1.0, custom.points.first().x, 1e-4)
        assertEquals(0.0, custom.points.first().y, 1e-4)
        assertEquals(-1.0, custom.points.last().x, 1e-4)
        assertEquals(0.0, custom.points.last().y, 1e-4)
    }

    // ---------------------------------------------------------------- 批次 103 review 回归（真 Giac）

    @Test
    fun poleOnCircleBoundaryIsRejectedWithRealGiac() {
        val e = runCatching { computeIntegral("1/(z-1)", Contour.Circle("0", "1"), 12) }.exceptionOrNull()
        assertTrue("围道经过极点应报错：$e", e is ComplexInputException)
        assertTrue(e!!.message!!.contains("位于围道"))
    }

    @Test
    fun transcendentalPoleScanIsFlaggedIncompleteWithRealGiac() {
        val scan = scanPoles("tan(z)")
        assertFalse("tan(z) 含无穷多极点，不应声称完整", scan.complete)
        assertTrue("应给出漏检提示：${scan.note}", scan.note!!.contains("漏检"))
        assertTrue(scan.note!!.contains("cos(z)=0"))
        assertTrue("应通过 cos(z)=0 的 cSolve 列出主值候选极点：${scan.poles}", scan.poles.isNotEmpty())
    }
}
