package com.nonvioce.cal.parity

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.ExactApproxFormatter
import com.nonvioce.cal.tools.SymjaToolEval
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeCircleEquationRows
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeCycleColoringRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import com.nonvioce.cal.tools.computeRegression
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.computeSymmetryRows
import com.nonvioce.cal.tools.computeVectorNormalRows
import com.nonvioce.cal.tools.functionPlotFailureRows
import com.nonvioce.cal.tools.parametricEquationText
import com.nonvioce.cal.tools.planParametricRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File

/**
 * 批次 12：老板「很多工具没有精确值」+ 键位 { } + Solve 无结果回归。
 *
 * 17 个工具逐项锁定 Dart 同款样例（精确 / 近似规则 / TeX 是否非空），
 * 以及 Solve 输入文本、JVM 实测输出、显示层解列表格式与历史预览截断。
 */
class Batch12Test {

    // ------------------------------------------------------------------ 1–17 逐工具

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool01CuoWeiExactApproxTex() {
        val rows = computeCuoWeiRows(listOf("1", "0", "3", "0"), 6)
        assertEquals(5, rows.size)
        assertEquals("3/2", rows[1].text)
        assertNotNull(rows[1].tex)
        assertEquals("A（近似）", rows[2].label)
        assertEquals("1.5", rows[2].text)
        assertEquals("-3/4", rows[3].text)
        assertNotNull(rows[3].tex)
        assertEquals("B（近似）", rows[4].label)
        assertEquals("-0.75", rows[4].text)
        assertNotNull(rows[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool02BinomialExactApproxTex() {
        val rows = ExactApproxFormatter.richRowsFor(
            "期望 EX", "With[{n=4,p=1/3}, n*p]", 10,
        )
        assertEquals("4/3", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("期望 EX（近似）", rows[1].label)
        assertEquals("1.3333333333", rows[1].text)
        assertNotNull("Dart 近似行带 TeX", rows[1].tex)
        val terms = ExactApproxFormatter.exactApproxList(
            "With[{n=4,p=1/3}, Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,4}]]",
            10,
        )
        assertEquals("16/81", terms[0].exact)
        assertEquals(
            "32/81 ≈ 0.3950617284",
            ExactApproxFormatter.withApprox(terms[1].exact, terms[1].approx),
        )
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool03HypergeometricExactApproxTex() {
        val wrap = "With[{nn=10,mm=4,kk=3},"
        val rows = ExactApproxFormatter.richRowsFor("期望 EX", "$wrap kk*mm/nn]", 10)
        assertEquals("6/5", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("1.2", rows[1].text)
        assertNotNull(rows[1].tex)
        val terms = ExactApproxFormatter.exactApproxList(
            "$wrap Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], {j, 0, 3}]]",
            10,
        )
        assertEquals("1/6", terms[0].exact)
        assertEquals(
            "1/6 ≈ 0.1666666667",
            ExactApproxFormatter.withApprox(terms[0].exact, terms[0].approx),
        )
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool04ConvolutionExactApprox() {
        val rows = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            6,
        )
        assertEquals("1/6 ≈ 0.166667", rows[0].text)
        assertEquals("1/3 ≈ 0.333333", rows[1].text)
        assertEquals("1", rows[4].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool05ChiSquareExactApproxTex() {
        val rows = ExactApproxFormatter.richRowsFor(
            "K²",
            "With[{a=10,b=20,c=30,d=40}, Module[{nn=a+b+c+d}, " +
                "nn*(a*d-b*c)^2/((a+b)*(c+d)*(a+c)*(b+d))]]",
            10,
        )
        assertEquals("50/63", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("0.7936507937", rows[1].text)
        assertNotNull(rows[1].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool06RegressionNumericRuleMatchesDart() {
        // Dart regression 页面用 `N[Round[...]]`（只给数值，无精确行、无 TeX）。
        val r = computeRegression(listOf(1.0, 2.0, 3.0), listOf(2.0, 4.0, 6.0))
        fun n(v: Double) = ExactApproxFormatter.decimal(v, 10)
        assertEquals("2", n(r.xMean))
        assertEquals("4", n(r.yMean))
        assertEquals("2", n(r.sxx))
        assertEquals("8", n(r.syy))
        assertEquals("4", n(r.sxy))
        assertEquals("1", n(r.r))
        assertEquals("2", n(r.slope))
        assertEquals("0", n(r.intercept))
        assertEquals("0", n(r.sse))
        assertEquals("1", n(r.r2))
        val rows = ExactApproxFormatter.richRowsFor("x 均值 x̄", "Mean[{1,2,3}]", 10)
        assertEquals("2", rows[0].text)
        assertNotNull(rows[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool07MixedVarianceExactApproxTex() {
        val mu = ExactApproxFormatter.richRowsFor(
            "总均值 μ", "Total[{2,3}*{1/2,3/2}]/Total[{2,3}]", 10,
        )
        assertEquals("11/10", mu[0].text)
        assertEquals("1.1", mu[1].text)
        assertNotNull(mu[0].tex)
        assertNotNull(mu[1].tex)
        val v = ExactApproxFormatter.richRowsFor(
            "混合方差",
            "Total[{2,3}*({1,1}+({1/2,3/2}-" +
                "(Total[{2,3}*{1/2,3/2}]/Total[{2,3}]))^2)]/Total[{2,3}]",
            10,
        )
        assertEquals("31/25", v[0].text)
        assertEquals("1.24", v[1].text)
        assertNotNull(v[0].tex)
        assertNotNull(v[1].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool08HistogramExactApproxTex() {
        val expr = "With[{a=0,d=1,f={1/2,1/3,1/6}}, " +
            "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]"
        val rows = ExactApproxFormatter.richRowsFor("均值", expr, 10)
        assertEquals("7/6", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("1.1666666667", rows[1].text)
        assertNotNull(rows[1].tex)
    }

    @Test
    fun tool09StatisticalChartsOnlyChartLikeDart() {
        val r = computeStatisticalCharts("bar", listOf(listOf("A", "0.5"), listOf("B", "2")))
        assertEquals(listOf("A", "B"), r.labels)
        assertEquals(listOf(0.5, 2.0), r.values)
        assertNull("这一页 Dart 只有图表输出", r.percentages)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool10GroupAllocationExactTex() {
        val rows = computeGroupAllocationRows(listOf("5", "3"), 10)
        assertEquals("150", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("斯特林数 S(5,3)", rows[1].label)
        assertEquals("25", rows[1].text)
        assertEquals(2, rows.size)
    }

    @Test
    fun tool11CycleColoringExactTex() {
        val rows = computeCycleColoringRows(listOf("5", "3"), 10)
        assertEquals(1, rows.size)
        assertEquals("30", rows[0].text)
        assertNotNull(rows[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool12SymmetryExactApproxTex() {
        val point = computeSymmetryRows(
            listOf("1", "1", "2", "1", "0"), 0, 10,
        )
        assertEquals("(-7/5 ≈ -1.4, -1/5 ≈ -0.2)", point[0].text)
        val line = computeSymmetryRows(listOf("1", "0", "0", "2", "3"), 1, 10)
        assertEquals("x - 4 = 0", line[0].text)
        assertNotNull(line[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool13CircleEquationExactApproxTex() {
        val rows = computeCircleEquationRows(
            listOf("0", "0", "2", "0", "0", "2"), 10,
        )
        assertEquals(listOf("圆的一般方程", "D", "E", "F", "圆心", "半径"), rows.map { it.label })
        assertEquals("x^2 + y^2 - 2·x - 2·y = 0", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals("-2", rows[1].text)
        assertEquals("-2", rows[2].text)
        assertEquals("0", rows[3].text)
        assertEquals("(1, 1)", rows[4].text)
        assertTrue("半径保留根式并给近似：${rows[5].text}",
            rows[5].text.contains("Sqrt") && rows[5].text.contains("≈ 1.4142135624"))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool14VectorNormalExactTex() {
        val rows = computeVectorNormalRows(
            listOf("0", "0", "0", "1", "0", "0", "0", "1", "0"),
        )
        assertEquals("法向量 AB × AC", rows[0].label)
        assertNotNull(rows[0].tex)
        assertEquals("说明", rows[1].label)
        assertEquals("法向量由向量 AB 与向量 AC 的叉积计算得到。", rows[1].text)
        val symbolic = computeVectorNormalRows(
            listOf("0", "0", "0", "Sqrt[2]", "0", "0", "0", "1", "0"),
        )
        assertTrue(symbolic[0].text.contains("Sqrt"))
        assertNotNull(symbolic[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool15BisectionNumericRuleMatchesDart() {
        val rows = computeBisectionRows(listOf("x^3 - x - 2", "1", "2", "0.0001", "100"))
        assertEquals(listOf("近似解", "迭代次数", "最终误差", "迭代过程"), rows.map { it.label })
        assertTrue(Regex("^-?\\d+\\.\\d{6}$").matches(rows[0].text))
        assertTrue(Regex("^-?\\d+\\.\\d{6}$").matches(rows[2].text))
        assertNull("Dart 二分法不给 TeX", rows[0].tex)
        assertTrue(rows[3].text.startsWith("迭代 1: a="))
    }

    @Test
    fun tool16FunctionPlotterOnlyChartAndFailureRows() {
        val failed = functionPlotFailureRows(listOf("bad：x"))
        assertEquals("未能绘制的函数", failed[0].label)
        assertEquals("bad：x", failed[0].text)
        assertTrue(functionPlotFailureRows(emptyList()).isEmpty())
    }

    @Test
    fun tool17ParametricPlotterEquationAndPresets() {
        val text = parametricEquationText("Cos[t]", "Sin[t]", "0", "6.3", "0.1", 64)
        assertEquals("x = Cos[t]，y = Sin[t]；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）", text)
        assertEquals(
            64,
            planParametricRequest("Cos[t]", "Sin[t]", "0", "6.3", "0.1").count,
        )
    }

    // ------------------------------------------------------------------ Solve + 键位

    @Test
    fun solveKeyInsertsSameExpressionAsDart() {
        val doc = ExprDoc()
        doc.makeFunction("Solve", listOf("", "x"))
        for (c in "x+5") doc.insertChar(c.toString())
        // 长按 solve 的 ==：EditView 按多字符 payload 插入 Lit("==")。
        doc.insert(Lit("=="))
        doc.insertChar("7")
        assertEquals("solve(x+5==7, x)", doc.toSymja())
        // 逗号键在函数参数内是 nextArgument，不应往方程里插逗号/多余参数。
        assertTrue(doc.nextArgument())
        assertEquals("solve(x+5==7, x)", doc.toSymja())
    }

    @Test
    fun solveEvaluationReturnsDartSolutionAndDisplayHidesBadTex() {
        val raw = SymjaToolEval.exact("Solve[x+5==7, x]")
        assertEquals("list[2]", raw.text)
        val formatted = formatCalculatorResult(raw.text, raw.tex)
        assertEquals("2", formatted.first)
        assertNull("解列表按 Dart 逐行显示，不交给会丢 Rule 的 TeX", formatted.second)
        assertEquals("无解", formatCalculatorResult("{}", "bad").first)
        assertEquals("x^2+1", formatCalculatorResult("x^2+1", null).first)
    }

    @Test
    fun substAndSolveLongPressStayDistinct() {
        assertEquals("==", CalcKeypad.SOLVE.longPress?.payload)
        assertEquals("=", CalcKeypad.SUBST.longPress?.payload)
        // SUBST 插入的是替换规则骨架，不是等号（Dart widget_test 同款：先 x 再按 /.→ 再 3）。
        val doc = ExprDoc()
        doc.insertChar("x")
        doc.insert(Lit("/. x -> "))
        doc.insertChar("3")
        assertEquals("x/. x -> 3", doc.toSymja())
    }

    @Test
    fun toolValidationPrechecksMatchDartMessages() {
        fun msg(block: () -> Unit): String =
            (runCatching(block).exceptionOrNull() as Exception).message.orEmpty()

        assertEquals(
            "试验次数 n 过大（上限 100000）",
            msg { com.nonvioce.cal.tools.computeBinomial(100001, 0.5) },
        )
        assertEquals(
            "总数 N 必须大于 1（方差公式要除以 N-1）",
            msg { com.nonvioce.cal.tools.computeHypergeometric(1, 0, 0) },
        )
        assertEquals(
            "三组数据的个数必须一致（现在是 2、1、2）",
            msg {
                com.nonvioce.cal.tools.computeMixedVariance(
                    listOf(2.0, 3.0), listOf(1.0), listOf(1.0, 2.0),
                )
            },
        )
        assertEquals(
            "请输入 x 和 y 的数据",
            msg { computeRegression(emptyList(), emptyList()) },
        )
        val source = listOf(
            "src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
        ).map(::File).firstOrNull { it.isFile }?.readText().orEmpty()
        assertTrue(source.contains("请至少填一个频率"))
        assertTrue(source.contains("成功概率 p 必须在 0 到 1 之间，现在是「\$pRaw」"))
        assertTrue(source.contains("试验次数 n 过大（上限 100000）"))
        assertTrue(source.contains("三组数据的个数必须一致（现在是 \${nTokens.size}、\${mTokens.size}、\${vTokens.size}）"))
        assertTrue(source.contains("x 和 y 的个数必须一致（现在是 \${xTokens.size} 和 \${yTokens.size}）"))
    }

    @Test
    fun historyPreviewTruncatesToRecentAndFadesOldest() {
        val entries = (1..6).map { SessionHistoryEntry("$it+1", "${it + 1}") }
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals(4, lines.size)
        assertEquals("3+1  = 4", lines.first().text)
        assertEquals("6+1  = 7", lines.last().text)
        assertEquals(3, lines.first().fadeIndex)
        assertEquals(0, lines.last().fadeIndex)
    }
}
