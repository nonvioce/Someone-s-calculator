package com.nonvioce.cal.complexplugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.plugin.PluginTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 101：复变函数插件入口、表达式拼接、数据解析与打包契约（假求值器）。 */
class ComplexAnalysisPluginTest {

    private class FakeHost(
        private val evaluation: (String) -> String = { "" },
        private val eInk: Boolean = false,
        private val digits: Int = 10,
    ) : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("单测不访问 Android Context")

        val pages = mutableListOf<RegisteredPage>()
        val commands = mutableListOf<String>()
        val themes = mutableListOf<PluginTheme>()
        val evaluated = mutableListOf<String>()

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(RegisteredPage(id, name, description, factory))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
            commands.add(name)
        }

        override fun evaluate(expr: String): String {
            evaluated.add(expr)
            return evaluation(expr)
        }

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("单测不创建公式 View")

        override fun approxDigits(): Int = digits

        override fun isEInk(): Boolean = eInk

        override fun registerTheme(theme: PluginTheme) {
            themes.add(theme)
        }
    }

    private data class RegisteredPage(
        val id: String,
        val name: String,
        val description: String,
        val factory: (Context) -> View,
    )

    @After
    fun tearDown() {
        ComplexEval.host = null
        ComplexEval.testEvaluator = null
    }

    private fun stubHost(evaluation: (String) -> String = { "" }): FakeHost {
        val host = FakeHost(evaluation)
        ComplexEval.host = host
        return host
    }

    private fun stubEval(evaluation: (String) -> String) {
        ComplexEval.testEvaluator = evaluation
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
    fun registersThreeComplexAnalysisPages() {
        val host = stubHost()
        ComplexAnalysisPlugin().onCreate(host)
        assertEquals(3, host.pages.size)
        assertEquals(
            listOf(
                ComplexAnalysisPlugin.PAGE_INTEGRAL,
                ComplexAnalysisPlugin.PAGE_RESIDUE,
                ComplexAnalysisPlugin.PAGE_PLANE,
            ),
            host.pages.map { it.id },
        )
        assertEquals(listOf("复积分", "留数", "围道与奇点图"), host.pages.map { it.name })
        assertTrue(host.pages.all { it.description.isNotBlank() })
        assertEquals(3, host.pages.map { it.id }.toSet().size)
        assertTrue("注册阶段不求值", host.evaluated.isEmpty())
        assertTrue("不注册控制台命令", host.commands.isEmpty())
        assertTrue("不注册主题", host.themes.isEmpty())
        assertEquals(host, ComplexEval.host)
    }

    @Test
    fun evalBridgeDelegatesToHostEvaluate() {
        stubHost { expr -> "host:$expr" }
        assertEquals("host:1+1", ComplexEval.evaluate("1+1"))
    }

    @Test
    fun manifestAndPackagingContracts() {
        val manifest = repoFile("native/plugin-complex-analysis/src/main/assets/manifest.json")
        assertTrue(manifest.contains("\"id\": \"complex-analysis\""))
        assertTrue(manifest.contains("\"name\": \"复变函数\""))
        assertTrue(manifest.contains("\"version\": \"1.1.0\""))
        assertTrue(manifest.contains("\"apiVersion\": 3"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.1.2\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.complexplugin.ComplexAnalysisPlugin\""))
        assertTrue(manifest.contains("description"))

        val gradle = repoFile("native/plugin-complex-analysis/build.gradle.kts")
        assertTrue(gradle.contains("val pluginVersion = \"1.1.0\""))
        assertTrue(gradle.contains("complex-analysis-\$pluginVersion.zip"))
        assertTrue(gradle.contains("compileOnly(project(\":plugin-api\"))"))
        assertTrue(gradle.contains("packagePluginZip"))

        assertTrue(
            repoFile("native/settings.gradle.kts").contains("\":plugin-complex-analysis\""),
        )
        assertTrue(
            repoFile("native/app/build.gradle.kts").contains("testImplementation(project(\":plugin-complex-analysis\"))"),
        )
        val ci = repoFile(".github/workflows/native-ci.yml")
        assertTrue(ci.contains(":plugin-complex-analysis:testDebugUnitTest"))
        assertTrue(ci.contains(":plugin-complex-analysis:packagePluginZip"))
        assertTrue(ci.contains("complex-analysis-1.1.0.zip"))
        assertTrue(repoFilePath("native/docs/PLUGIN-COMPLEX-ANALYSIS.md").isFile)
    }

    private fun repoFilePath(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
            File("../../../$relative"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到仓库文件 $relative")
    }

    @Test
    fun pluginSourcesDoNotDependOnHostInternalsOrOtherPlugins() {
        val dir = repoFilePath("native/plugin-complex-analysis/src/main/java/com/nonvioce/cal/complexplugin")
        val sources = dir.listFiles().orEmpty().filter { it.name.endsWith(".kt") }
            .joinToString("\n") { it.readText(Charsets.UTF_8) }
        assertTrue(sources.isNotEmpty())
        assertTrue(sources.contains(".evaluate(") && sources.contains("PluginHost"))
        assertTrue(sources.contains("createFormulaView"))
        assertTrue(sources.contains("isEInk"))
        assertTrue(sources.contains("approxDigits"))
        assertTrue(sources.contains("Canvas"))
        for (banned in listOf(
            "com.nonvioce.cal.SymjaEngine",
            "com.nonvioce.cal.engine.GiacNative",
            "com.nonvioce.cal.mathplugin",
            "com.nonvioce.cal.tools",
            "com.nonvioce.cal.AppSettings",
        )) {
            assertFalse("插件不得依赖宿主内部/其它插件：$banned", sources.contains(banned))
        }
    }

    // ---------------------------------------------------------------- 表达式拼接与解析

    @Test
    fun residueBuildsGiacResidueAndLimitCalls() {
        val calls = mutableListOf<String>()
        stubEval { expr ->
            calls.add(expr)
            when {
                expr.startsWith("residue(") -> "-i/2"
                expr.startsWith("evalf(") -> "-0.5*i"
                expr.startsWith("limit((z-(i))") -> "1/(2*i)"
                expr.startsWith("limit(") -> "infinity"
                else -> "ERROR: unexpected $expr"
            }
        }
        val out = computeResidue("1/(z^2+1)", "i", 10)
        assertEquals("-i/2", out.exact)
        assertEquals("-0.5*i", out.approx)
        assertNotNull(out.kind)
        assertTrue(out.kind!!.contains("极点"))
        assertTrue(calls.contains("residue((1/(z^2+1)), z, (i))"))
        assertTrue(calls.any { it.startsWith("evalf((-i/2), 10)") })
        assertTrue(calls.any { it.contains("limit(") })
    }

    @Test
    fun residueRejectsUnevaluatedResult() {
        stubEval { expr ->
            if (expr.startsWith("residue(")) "residue(1/(z^2+1), z, 0)" else "0"
        }
        val e = runCatching { computeResidue("1/(z^2+1)", "0", 10) }.exceptionOrNull()
        assertTrue(e is ComplexInputException)
    }

    @Test
    fun circleIntegralUsesResidueTheoremExpression() {
        val calls = mutableListOf<String>()
        stubEval { expr ->
            calls.add(expr)
            when {
                expr == "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                expr == "evalf([re((2)), im((2))], 14)" -> "[2.0, 0.0]"
                expr.startsWith("denom(") -> "z^2+1"
                expr.startsWith("cSolve(") -> "[i, -i]"
                expr.startsWith("evalf(abs(") -> "0.5"
                expr.startsWith("residue(") -> "1"
                expr.startsWith("2*pi*i*") -> "2*pi*i"
                expr.startsWith("evalf(") -> "6.2831853072*i"
                else -> "ERROR: unexpected $expr"
            }
        }
        val out = computeIntegral("1/(z^2+1)", Contour.Circle("0", "2"), 10)
        assertTrue(out.method.contains("留数定理"))
        assertEquals("2*pi*i", out.exact)
        assertTrue(calls.any { it.startsWith("2*pi*i*") })
        assertTrue(calls.any { it == "cSolve(((z^2+1))=0, z)" })
        assertTrue(calls.any { it == "residue((1/(z^2+1)), z, (i))" })
        assertTrue(calls.any { it == "residue((1/(z^2+1)), z, (-i))" })
    }

    @Test
    fun segmentIntegralFallsBackToNumericWhenExactUnevaluated() {
        stubEval { expr ->
            when {
                expr == "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                expr == "evalf([re((1+i)), im((1+i))], 14)" -> "[1.0, 1.0]"
                expr.contains("integrate(") -> expr
                expr.startsWith("evalf(") -> "-0.6666666667+0.6666666667*i"
                else -> "ERROR: unexpected $expr"
            }
        }
        val out = computeIntegral("z^2", Contour.Segment("0", "1+i"), 10)
        assertNull("integrate 返回未求值表达式时不冒充精确结果", out.exact)
        assertTrue(out.method.contains("数值"))
        assertEquals("-0.6666666667+0.6666666667*i", out.approx)
    }

    @Test
    fun customContourBuildsNumericSimpsonWithDiffIntegrand() {
        val calls = mutableListOf<String>()
        stubEval { expr ->
            calls.add(expr)
            when {
                expr.startsWith("evalf([re((0)), im((0))],") -> "[0.0, 0.0]"
                expr.startsWith("evalf([re((2*pi)), im((2*pi))],") -> "[6.283185307179586, 0.0]"
                expr.startsWith("evalf(") -> "6.2831853072*i"
                else -> "ERROR: unexpected $expr"
            }
        }
        val out = computeIntegral("1/(z^2+1)", Contour.Custom("exp(i*t)", "0", "2*pi"), 10)
        assertNull(out.exact)
        assertTrue(out.method.contains("数值"))
        assertEquals("6.2831853072*i", out.approx)
        val simpsonCall = calls.first { it.contains("evalf(subst(") }
        assertTrue(simpsonCall.contains("subst((1/(z^2+1)), z, ((exp(i*t)))"))
        assertTrue(simpsonCall.contains("diff((exp(i*t)), t)"))
        assertTrue(simpsonCall.contains("2*pi"))
        assertTrue(simpsonCall.contains("evalf(subst("))
        assertTrue(simpsonCall.contains("4*(") && simpsonCall.contains("2*("))
    }

    @Test
    fun numericIntegralSimpsonIsBuiltInGiac() {
        val calls = mutableListOf<String>()
        stubEval { expr ->
            calls.add(expr)
            if (expr.startsWith("evalf(")) "1.0" else "ERROR"
        }
        val out = numericIntegral("z^2", Contour.Segment("0", "1+i"), 10, n = 8)
        assertEquals("1.0", out)
        val expr = calls.single()
        assertTrue(expr.contains("evalf(subst("))
        // n=8：9 个节点（0..8），奇数节点权重 4（4 个），偶数内点权重 2（3 个）。
        assertEquals(9, Regex("evalf\\(subst\\(").findAll(expr).count())
        assertEquals(4, Regex("\\+4\\*\\(evalf\\(subst\\(").findAll(expr).count())
        assertEquals(3, Regex("\\+2\\*\\(evalf\\(subst\\(").findAll(expr).count())
        assertFalse("不再使用符号 k 的 sum", expr.contains("sum(") || expr.contains("k="))
        assertTrue(expr.contains("z^2"))
        assertTrue(expr.contains("1+i"))
    }

    // ---------------------------------------------------------------- 绘图数据

    @Test
    fun numberAndInputParsing() {
        assertEquals("1/(z^2+1)", normalizeComplexInput(" 1/(z^2+1) "))
        assertEquals("3*pi", normalizeComplexInput("3π"))
        assertEquals("1-i", normalizeComplexInput("1−i"))
        assertEquals(0.5, parseNumberText("1/2")!!, 0.0)
        assertEquals(-1.25, parseNumberText("-1.25")!!, 0.0)
        assertNull(parseNumberText("inf"))
        assertNull(parseNumberText("0/0"))
        val nums = parseNumberList("[0.0, -1.5, 2.0]")
        assertEquals(listOf(0.0, -1.5, 2.0), nums.map { it!! })
        assertTrue(parseNumberList("[]").isEmpty())
        assertEquals("2*pi*i", normalizeComplexInput("2πi"))
        assertEquals("2*pi*i", normalizeComplexInput("2π i"))
        assertEquals("1-i", normalizeComplexInput("1−i"))
    }

    @Test
    fun circleSegmentRectangleGeometryPaths() {
        stubEval { expr ->
            when (expr) {
                "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                "evalf([re((2)), im((2))], 14)" -> "[2.0, 0.0]"
                "evalf([re((1+i)), im((1+i))], 14)" -> "[1.0, 1.0]"
                "evalf([re((-1-i)), im((-1-i))], 14)" -> "[-1.0, -1.0]"
                else -> "ERROR: unexpected $expr"
            }
        }
        val circle = contourGeometry(Contour.Circle("0", "2"), 10)
        assertEquals(97, circle.points.size)
        assertTrue(circle.closed)
        assertEquals(2.0, circle.points.first().x, 1e-9)
        assertEquals(0.0, circle.points.first().y, 1e-9)
        assertEquals(0.0, circle.points[24].x, 1e-9)
        assertEquals(2.0, circle.points[24].y, 1e-9)

        val seg = contourGeometry(Contour.Segment("0", "1+i"), 10)
        assertEquals(41, seg.points.size)
        assertFalse(seg.closed)
        assertEquals(0.0, seg.points.first().x, 1e-9)
        assertEquals(1.0, seg.points.last().x, 1e-9)
        assertEquals(1.0, seg.points.last().y, 1e-9)

        val rect = contourGeometry(Contour.Rectangle("-1-i", "2", "2"), 10)
        assertEquals(97, rect.points.size)
        assertTrue(rect.closed)
        assertEquals(-1.0, rect.points.first().x, 1e-9)
        assertEquals(-1.0, rect.points.first().y, 1e-9)
        assertEquals(-1.0, rect.points.last().x, 1e-9)
        assertEquals(-1.0, rect.points.last().y, 1e-9)
    }

    @Test
    fun customContourSamplingUsesHostEvalfBatch() {
        val calls = mutableListOf<String>()
        stubEval { expr ->
            calls.add(expr)
            when {
                expr.startsWith("evalf([re((0)), im((0))],") -> "[0.0, 0.0]"
                expr.startsWith("evalf([re((pi)), im((pi))],") -> "[3.141592653589793, 0.0]"
                expr.startsWith("evalf([re(subst(") -> {
                    val n = 130
                    (0 until n).joinToString(", ", "[", "]") { i -> if (i % 2 == 0) "0.5" else "0.25" }
                }
                else -> "ERROR: unexpected $expr"
            }
        }
        val geo = contourGeometry(Contour.Custom("0.5+0.5*i+0*t", "0", "pi"), 10)
        assertEquals(65, geo.points.size)
        assertTrue(geo.closed)
        assertEquals(0.5, geo.points.first().x, 1e-9)
        assertEquals(0.25, geo.points.first().y, 1e-9)
        val batch = calls.first { it.startsWith("evalf([re(subst(") }
        assertTrue(batch.contains("t, (0"))
        assertTrue(batch.contains("im(subst("))
    }

    @Test
    fun fitBoundsIncludesOriginAndSingularities() {
        val pts = listOf(PlotPoint(1.0, 2.0), PlotPoint(3.0, 4.0))
        val sing = listOf(SingularityInfo("i", 0.0, 1.0, "极点（1 阶）", false))
        val b = fitBounds(pts, sing)
        assertTrue(b.xMin <= 0.0 && b.xMax >= 3.0)
        assertTrue(b.yMin <= 0.0 && b.yMax >= 4.0)
        assertTrue(b.span >= 4.0)
        assertEquals(b.xMax - b.xMin, b.yMax - b.yMin, 1e-9)
        val empty = fitBounds(emptyList(), emptyList())
        assertTrue(empty.span >= 2.0)
        assertEquals(0.0, (empty.xMin + empty.xMax) / 2.0, 1e-9)
        assertEquals(0.0, (empty.yMin + empty.yMax) / 2.0, 1e-9)
    }

    @Test
    fun singularityKindClassifiesPoleRemovableAndEssential() {
        stubEval { expr ->
            when {
                expr == "limit(((1/(z-1)^2)), z, (1))" -> "infinity"
                expr.startsWith("limit((z-(1))^1*") -> "infinity"
                expr.startsWith("limit((z-(1))^2*") -> "1"
                expr == "limit(((sin(z)/z)), z, (0))" -> "1"
                expr == "limit(((exp(1/z))), z, (0))" -> "undef"
                expr.startsWith("limit((z-(0))^") -> "undef"
                else -> "ERROR: unexpected $expr"
            }
        }
        assertTrue(singularityKind("1/(z-1)^2", "1")!!.contains("2 阶"))
        assertTrue(singularityKind("sin(z)/z", "0")!!.contains("可去"))
        assertTrue(singularityKind("exp(1/z)", "0")!!.contains("本性"))
    }

    // ---------------------------------------------------------------- 批次 103 review 回归

    @Test
    fun listRootFormatStripsWrapperAndParsesComplexRoots() {
        stubEval { expr ->
            when {
                expr.startsWith("denom(") && expr.contains("z^2+2*z+5") -> "z^2+2*z+5"
                expr.startsWith("denom(") -> "z^2+1"
                expr.startsWith("cSolve(") && expr.contains("z^2+2*z+5") -> "list[-1+2*i,-1-2*i]"
                expr.startsWith("cSolve(") -> "list[i,-i]"
                else -> "ERROR: unexpected $expr"
            }
        }
        val scan = scanPoles("1/(z^2+1)")
        assertTrue(scan.complete)
        assertEquals(listOf("i", "-i"), scan.poles)
        val scan2 = scanPoles("1/(z^2+2*z+5)")
        assertEquals(listOf("-1+2*i", "-1-2*i"), scan2.poles)
    }

    @Test
    fun poleOnCircleBoundaryIsRejectedInsteadOfSilentlyDropped() {
        stubEval { expr ->
            when {
                expr == "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                expr == "evalf([re((1)), im((1))], 14)" -> "[1.0, 0.0]"
                expr.startsWith("denom(") -> "z-1"
                expr.startsWith("cSolve(") -> "list[1]"
                expr.startsWith("evalf(abs(") -> "1.0"
                else -> "ERROR: unexpected $expr"
            }
        }
        val e = runCatching { computeIntegral("1/(z-1)", Contour.Circle("0", "1"), 10) }.exceptionOrNull()
        assertTrue(e is ComplexInputException)
        assertTrue(e!!.message!!.contains("位于围道"))
    }

    @Test
    fun inputRejectsFreeVariablesAndComplexRadius() {
        assertTrue(runCatching { cleanFunctionExpr("a/z", "f(z)") }.exceptionOrNull() is ComplexInputException)
        assertTrue(runCatching { cleanFunctionExpr("x^2+1", "f(z)") }.exceptionOrNull() is ComplexInputException)
        assertTrue(runCatching { cleanComplexNumberExpr("z", "点 z0") }.exceptionOrNull() is ComplexInputException)
        assertTrue(runCatching { cleanParamExpr("exp(i*z)", "参数方程") }.exceptionOrNull() is ComplexInputException)
        assertTrue(runCatching { cleanParamExpr("1", "参数方程") }.exceptionOrNull() is ComplexInputException)
        assertTrue(runCatching { cleanFunctionExpr("z=1", "f(z)") }.exceptionOrNull() is ComplexInputException)

        stubEval { expr ->
            when (expr) {
                "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                "evalf([re((1+i)), im((1+i))], 14)" -> "[1.0, 1.0]"
                "evalf([re((-1)), im((-1))], 14)" -> "[-1.0, 0.0]"
                else -> "ERROR: unexpected $expr"
            }
        }
        val e = runCatching { contourGeometry(Contour.Circle("0", "1+i"), 10) }.exceptionOrNull()
        assertTrue(e is ComplexInputException)
        assertTrue(e!!.message!!.contains("实数"))
        val e2 = runCatching { contourGeometry(Contour.Circle("0", "-1"), 10) }.exceptionOrNull()
        assertTrue(e2 is ComplexInputException)
    }

    @Test
    fun customOpenContourIsNotMarkedClosed() {
        stubEval { expr ->
            when {
                expr == "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                expr == "evalf([re((pi)), im((pi))], 14)" -> "[3.141592653589793, 0.0]"
                expr.startsWith("evalf([re(subst(") -> {
                    val values = mutableListOf<String>()
                    for (i in 0..64) {
                        val ang = Math.PI * i / 64.0
                        values.add(Math.cos(ang).toString())
                        values.add(Math.sin(ang).toString())
                    }
                    values.joinToString(", ", "[", "]")
                }
                else -> "ERROR: unexpected $expr"
            }
        }
        val geo = contourGeometry(Contour.Custom("exp(i*t)", "0", "pi"), 10)
        assertFalse(geo.closed)
        assertEquals(65, geo.points.size)
        assertEquals(1.0, geo.points.first().x, 1e-6)
        assertEquals(-1.0, geo.points.last().x, 1e-6)
    }

    @Test
    fun transcendentalPolesAreFlaggedIncompleteWithHint() {
        stubEval { expr ->
            when {
                expr.startsWith("denom(") -> "cos(z)"
                expr.startsWith("cSolve(") -> "list[-1/2*pi,1/2*pi]"
                else -> "ERROR: unexpected $expr"
            }
        }
        val scan = scanPoles("tan(z)")
        assertFalse(scan.complete)
        assertTrue(scan.note!!.contains("漏检"))
        assertTrue(scan.note!!.contains("cos(z)=0"))
        assertEquals(listOf("-1/2*pi", "1/2*pi"), scan.poles)
        assertNull("不完整扫描不冒充完整极点列表", findPoles("tan(z)"))
    }

    @Test
    fun transcendentalCircleIntegralFallsBackToNumericWithNote() {
        stubEval { expr ->
            when {
                expr == "evalf([re((0)), im((0))], 14)" -> "[0.0, 0.0]"
                expr == "evalf([re((1)), im((1))], 14)" -> "[1.0, 0.0]"
                expr.startsWith("denom(") -> "cos(z)"
                expr.startsWith("evalf(abs(") -> "0.0"
                expr.startsWith("evalf(") -> "0.0"
                else -> "ERROR: unexpected $expr"
            }
        }
        val out = computeIntegral("tan(z)", Contour.Circle("0", "1"), 10)
        assertNull(out.exact)
        assertTrue(out.method.contains("数值"))
        assertTrue(out.note!!.contains("漏检"))
        assertEquals("0.0", out.approx)
    }

    @Test
    fun adaptiveSimpsonRefinesUntilErrorConverges() {
        var simpsonCalls = 0
        stubEval { expr ->
            when {
                expr.startsWith("evalf(abs(") -> "1e-11"
                expr.startsWith("evalf(") -> {
                    simpsonCalls++
                    if (simpsonCalls == 1) "1.0" else "1.0000000001"
                }
                else -> "ERROR: unexpected $expr"
            }
        }
        val res = adaptiveNumericIntegral("z", Contour.Segment("0", "1"), 10)!!
        assertTrue(res.converged)
        assertEquals(128, res.segments)
        assertEquals("1e-11", res.errorEstimate)
        assertEquals("1.0000000001", res.value)
    }

    @Test
    fun fitBoundsDropsDistantSingularitySoContourStaysVisible() {
        val b = fitBounds(
            listOf(PlotPoint(-1.0, 0.0), PlotPoint(1.0, 0.0)),
            listOf(SingularityInfo("1e6", 1e6, 0.0, "极点（1 阶，简单极点）", false)),
        )
        assertTrue(b.xMin > -100.0 && b.xMax < 100.0)
        assertTrue(b.yMin > -100.0 && b.yMax < 100.0)
    }
}
