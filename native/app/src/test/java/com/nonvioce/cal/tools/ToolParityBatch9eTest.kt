package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 批次 9e：剩余 10 个工具的对齐断言。
 *
 * 覆盖 Dart `lib/tools/<name>.dart` 的页面层行为：输入校验文案、输出 label 顺序、
 * 精确/近似规则（`exactAndApprox` / `withApprox`）、TeX 非空，以及卷积/多行输出
 * 与 Dart 生成的 golden 逐项数值对齐。
 */
class ToolParityBatch9eTest {

    private fun goldenOrNull(): JSONObject? {
        val path = System.getProperty("parity.golden") ?: return null
        val file = File(path)
        if (!file.isFile) return null
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    private fun parseDisplayNumber(raw: String): Double {
        val t = raw.trim()
        val slash = t.indexOf('/')
        if (slash > 0 && !t.contains("Sqrt")) {
            val num = t.substring(0, slash).trim().toDoubleOrNull()
            val den = t.substring(slash + 1).trim().toDoubleOrNull()
            if (num != null && den != null && den != 0.0) return num / den
        }
        return t.toDouble()
    }

    private fun firstDisplayPart(text: String): String = text.split(" ≈ ").first().trim()

    private fun assertNear(where: String, expected: Double, actual: Double) {
        val scale = maxOf(1.0, abs(expected), abs(actual))
        assertTrue("$where: expected=$expected actual=$actual", abs(expected - actual) <= TOOL_EPS * scale)
    }

    // ---------------------------------------------------------------- 1. 错位相减法

    @Test
    fun cuoWeiFormulaMatchesDart() {
        val plain = cuoWeiFormula("8", "-4", "2").first
        assertEquals("S(n) = (8·n - 4)·2^n + 4", plain)
        assertEquals("S(n) = (4·n + 2)·2^n - 2", cuoWeiFormula("4", "2", "2").first)
        val tex = cuoWeiFormula("1/2", "-1/3", "3").second
        assertTrue("TeX 应含 \\frac{1}{2}: $tex", tex.contains("\\frac{1}{2}"))
        assertTrue("TeX 应含 \\frac{1}{3}: $tex", tex.contains("\\frac{1}{3}"))
        assertTrue("TeX 应含 {3}^{n}: $tex", tex.contains("{3}^{n} + "))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun cuoWeiRowsMatchDartOrderAndApprox() {
        val rows = computeCuoWeiRows(listOf("1", "0", "3", "0"), 6)
        assertEquals(5, rows.size)
        assertEquals("结果 Sₙ = (A·n + B)·qⁿ − B", rows[0].label)
        assertEquals("S(n) = (3/2·n - 3/4)·3^n + 3/4", rows[0].text)
        assertNotNull("结果行必须带 TeX", rows[0].tex)
        assertEquals("A", rows[1].label)
        assertEquals("3/2", rows[1].text)
        assertNotNull("A 必须带 TeX", rows[1].tex)
        assertEquals("A（近似）", rows[2].label)
        assertEquals("1.5", rows[2].text)
        assertEquals("B", rows[3].label)
        assertEquals("-3/4", rows[3].text)
        assertNotNull("B 必须带 TeX", rows[3].tex)
        assertEquals("B（近似）", rows[4].label)
        assertEquals("-0.75", rows[4].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun cuoWeiValidationMessagesMatchDart() {
        val qOne = runCatching { computeCuoWeiRows(listOf("2", "1", "1", "1"), 6) }
            .exceptionOrNull() as ToolInputException
        assertEquals("公比 q 不能等于 1（公式要除以 q−1），现在是「1」", qOne.message)
        val mBad = runCatching { computeCuoWeiRows(listOf("1", "0", "2", "1.5"), 6) }
            .exceptionOrNull() as ToolInputException
        assertEquals("「m (指数偏移)」必须是整数", mBad.message)
        val blank = runCatching { computeCuoWeiRows(listOf("", "0", "2", "1"), 6) }
            .exceptionOrNull() as ToolInputException
        assertEquals("请填写「a (系数)」", blank.message)
        val multi = runCatching { computeCuoWeiRows(listOf("1 2", "0", "2", "1"), 6) }
            .exceptionOrNull() as ToolInputException
        assertEquals("「a (系数)」只能填一个数", multi.message)
    }

    // ---------------------------------------------------------------- 4. 卷积分布列

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun convolutionRowsMatchDartDistribution() {
        val rows = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            6,
        )
        assertEquals(5, rows.size)
        assertEquals(
            listOf("X + Y = 0", "X + Y = 1", "X + Y = 2", "X + Y = 3", "概率总和"),
            rows.map { it.label },
        )
        assertEquals("1/6 ≈ 0.166667", rows[0].text)
        assertEquals("1/3 ≈ 0.333333", rows[1].text)
        assertEquals("1/3 ≈ 0.333333", rows[2].text)
        assertEquals("1/6 ≈ 0.166667", rows[3].text)
        assertEquals("1", rows[4].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun convolutionValidationMessagesMatchDart() {
        val empty = runCatching {
            computeConvolutionRows(
                listOf(ConvRow("0", ""), ConvRow("1", "1/2")),
                listOf(ConvRow("0", "1")),
                6,
            )
        }.exceptionOrNull() as ToolInputException
        assertEquals("X 的第 1 行还有空栏，请把取值和概率都填上", empty.message)

        val badSum = runCatching {
            computeConvolutionRows(
                listOf(ConvRow("0", "1/2"), ConvRow("1", "1/4")),
                listOf(ConvRow("0", "1")),
                6,
            )
        }.exceptionOrNull() as ToolInputException
        assertTrue(
            "概率和文案：${badSum.message}",
            badSum.message!!.startsWith("X 的概率之和必须为 1，当前为 "),
        )
        assertTrue("应给出当前和 3/4：${badSum.message}", badSum.message!!.contains("3/4"))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun convolutionRowsAlignWithGoldenPerTerm() {
        val golden = goldenOrNull() ?: return
        val cases = golden.getJSONObject("tools").getJSONArray("convolution")
        var checked = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            if (!case.getBoolean("ok")) continue
            val input = case.getJSONObject("input")
            if (!input.has("xValuesRaw")) continue
            val xValues = input.getJSONArray("xValuesRaw").toStringList()
            val xProbs = input.getJSONArray("xProbabilitiesRaw").toStringList()
            val yValues = input.getJSONArray("yValuesRaw").toStringList()
            val yProbs = input.getJSONArray("yProbabilitiesRaw").toStringList()
            val xRows = xValues.indices.map { ConvRow(xValues[it], xProbs[it]) }
            val yRows = yValues.indices.map { ConvRow(yValues[it], yProbs[it]) }
            val rows = computeConvolutionRows(xRows, yRows, 12)
            val result = case.getJSONObject("result")
            val values = result.getJSONArray("values")
            val probs = result.getJSONArray("probabilities")
            assertEquals("golden/$i 行数", values.length() + 1, rows.size)
            for (j in 0 until values.length()) {
                val key = rows[j].label.removePrefix("X + Y = ").trim()
                assertNear("golden/$i/$j 取值", values.getDouble(j), parseDisplayNumber(key))
                val exact = firstDisplayPart(rows[j].text)
                assertNear(
                    "golden/$i/$j 概率",
                    probs.getDouble(j),
                    parseDisplayNumber(exact),
                )
            }
            assertEquals("概率总和", rows.last().label)
            assertNear(
                "golden/$i 概率总和",
                result.getDouble("total"),
                parseDisplayNumber(firstDisplayPart(rows.last().text)),
            )
            checked++
        }
        assertTrue("至少校验 1 组带原始文本的卷积 golden 用例", checked >= 1)
    }

    // ---------------------------------------------------------------- 10. 分组分配

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun groupAllocationRowsHaveExactApproxAndTex() {
        val rows = computeGroupAllocationRows(listOf("5", "3"), 10)
        assertEquals(2, rows.size)
        assertEquals("方案数 k!·S(5,3)", rows[0].label)
        assertEquals("150", rows[0].text)
        assertNotNull("方案数精确行必须带 TeX", rows[0].tex)
        assertEquals("斯特林数 S(5,3)", rows[1].label)
        assertEquals("25", rows[1].text)

        val nBad = runCatching { computeGroupAllocationRows(listOf("0", "2"), 10) }
            .exceptionOrNull() as ToolInputException
        assertEquals("n 要填一个正整数", nBad.message)
        val kBad = runCatching { computeGroupAllocationRows(listOf("3", "0"), 10) }
            .exceptionOrNull() as ToolInputException
        assertEquals("k 要填一个正整数", kBad.message)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun groupAllocationRowsAlignWithGolden() {
        val golden = goldenOrNull() ?: return
        val cases = golden.getJSONObject("tools").getJSONArray("groupAllocation")
        var checked = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            if (!case.getBoolean("ok")) continue
            val input = case.getJSONObject("input")
            val result = case.getJSONObject("result")
            val rows = computeGroupAllocationRows(
                listOf(input.getInt("n").toString(), input.getInt("k").toString()),
                12,
            )
            assertNear("golden/$i ways", result.getDouble("ways"), parseDisplayNumber(rows[0].text))
            val stirlingRow = rows.first { it.label.startsWith("斯特林数 ") }
            assertNear(
                "golden/$i stirling",
                result.getDouble("stirling"),
                parseDisplayNumber(stirlingRow.text),
            )
            checked++
        }
        assertTrue(checked >= 1)
    }

    // ---------------------------------------------------------------- 11. n 边形染色

    @Test
    fun cycleColoringRowsHaveExactApproxAndTex() {
        val rows = computeCycleColoringRows(listOf("5", "3"), 10)
        assertEquals(1, rows.size)
        assertEquals("染色方案数", rows[0].label)
        assertEquals("30", rows[0].text)
        assertNotNull("染色方案数必须带 TeX", rows[0].tex)

        val nBad = runCatching { computeCycleColoringRows(listOf("2", "3"), 10) }
            .exceptionOrNull() as ToolInputException
        assertEquals("n 要填一个不小于 3 的整数", nBad.message)
        val kBad = runCatching { computeCycleColoringRows(listOf("5", "0"), 10) }
            .exceptionOrNull() as ToolInputException
        assertEquals("k 要填一个正整数", kBad.message)
    }

    @Test
    fun cycleColoringRowsAlignWithGolden() {
        val golden = goldenOrNull() ?: return
        val cases = golden.getJSONObject("tools").getJSONArray("cycleColoring")
        var checked = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            if (!case.getBoolean("ok")) continue
            val input = case.getJSONObject("input")
            val rows = computeCycleColoringRows(
                listOf(input.getInt("n").toString(), input.getInt("k").toString()),
                12,
            )
            val exact = firstDisplayPart(rows[0].text)
            assertNear(
                "golden/$i count",
                case.getJSONObject("result").getDouble("count"),
                parseDisplayNumber(exact),
            )
            checked++
        }
        assertTrue(checked >= 1)
    }

    // ---------------------------------------------------------------- 12. 对称变换

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun symmetryRowsMatchDartLabelsAndTex() {
        val point = computeSymmetryRows(listOf("1", "0", "1", "0", "0"), 0, 10)
        assertEquals(1, point.size)
        assertEquals("对称点", point[0].label)
        assertEquals("(-1, 0)", point[0].text)

        val lineAboutPoint = computeSymmetryRows(listOf("1", "0", "0", "2", "3"), 1, 10)
        assertEquals(1, lineAboutPoint.size)
        assertEquals("对称直线方程", lineAboutPoint[0].label)
        assertEquals("x - 4 = 0", lineAboutPoint[0].text)
        assertNotNull("直线方程必须带 TeX", lineAboutPoint[0].tex)

        val lineAboutLine = computeSymmetryRows(
            listOf("1", "-1", "0", "0", "1", "0"),
            2,
            10,
        )
        assertEquals("对称直线方程", lineAboutLine[0].label)
        assertNotNull(lineAboutLine[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun symmetryValidationMessagesMatchDart() {
        val blank = runCatching {
            computeSymmetryRows(listOf("", "0", "1", "0", "0"), 0, 10)
        }.exceptionOrNull() as ToolInputException
        assertEquals("请填写「点 x」", blank.message)

        val multi = runCatching {
            computeSymmetryRows(listOf("1 2", "0", "1", "0", "0"), 0, 10)
        }.exceptionOrNull() as ToolInputException
        assertEquals("「点 x」只能填一个数", multi.message)

        val degenerate = runCatching {
            computeSymmetryRows(listOf("1", "2", "0", "0", "1"), 0, 10)
        }.exceptionOrNull() as ToolInputException
        assertEquals(
            "A 和 B 不能同时为 0（那不是一条直线），现在是 A=0、B=0",
            degenerate.message,
        )
    }

    // ---------------------------------------------------------------- 13. 圆的方程

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun circleEquationRowsMatchDartOrderAndTex() {
        val rows = computeCircleEquationRows(
            listOf("1", "0", "0", "1", "-1", "0"),
            10,
        )
        assertEquals(
            listOf("圆的一般方程", "D", "E", "F", "圆心", "半径"),
            rows.map { it.label },
        )
        assertEquals("x^2 + y^2 - 1 = 0", rows[0].text)
        assertNotNull("一般方程必须带 TeX", rows[0].tex)
        assertEquals("0", rows[1].text)
        assertEquals("0", rows[2].text)
        assertEquals("-1", rows[3].text)
        assertEquals("(0, 0)", rows[4].text)
        assertEquals("1", rows[5].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun circleEquationCollinearAndValidation() {
        val collinear = computeCircleEquationRows(
            listOf("0", "0", "1", "1", "2", "2"),
            10,
        )
        assertEquals(1, collinear.size)
        assertEquals("结果", collinear[0].label)
        assertTrue("共线分支应给 Symja 说明：${collinear[0].text}", collinear[0].text.contains("三点共线"))

        val blank = runCatching {
            computeCircleEquationRows(listOf("", "0", "0", "1", "-1", "0"), 10)
        }.exceptionOrNull() as ToolInputException
        assertEquals("请填写「点1 x」", blank.message)
        val multi = runCatching {
            computeCircleEquationRows(listOf("1 2", "0", "0", "1", "-1", "0"), 10)
        }.exceptionOrNull() as ToolInputException
        assertEquals("「点1 x」只能填一个数", multi.message)
    }

    // ---------------------------------------------------------------- 14. 三点法向量

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun vectorNormalRowsUseSymjaAndExplain() {
        val rows = computeVectorNormalRows(
            listOf("0", "0", "0", "1", "0", "0", "0", "1", "0"),
        )
        assertEquals(2, rows.size)
        assertEquals("法向量 AB × AC", rows[0].label)
        assertTrue("叉积结果应含 1：${rows[0].text}", rows[0].text.contains("1"))
        assertNotNull("法向量必须带 TeX", rows[0].tex)
        assertEquals("说明", rows[1].label)
        assertEquals("法向量由向量 AB 与向量 AC 的叉积计算得到。", rows[1].text)

        // 空输入按 0；符号坐标走 Symja 原文（Sqrt[2]）。
        val empty = computeVectorNormalRows(List(9) { "" })
        assertTrue("空输入应为零向量：${empty[0].text}", empty[0].text.contains("0"))
        val symbolic = computeVectorNormalRows(
            listOf("0", "0", "0", "Sqrt[2]", "0", "0", "0", "1", "0"),
        )
        assertTrue("符号坐标应保留根式：${symbolic[0].text}", symbolic[0].text.contains("Sqrt"))
        assertNotNull(symbolic[0].tex)
    }

    // ---------------------------------------------------------------- 15. 二分法求根

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun bisectionDefaultRowsMatchDartFormat() {
        val rows = computeBisectionRows(
            listOf("x^3 - x - 2", "1", "2", "0.0001", "100"),
        )
        assertEquals(
            listOf("近似解", "迭代次数", "最终误差", "迭代过程"),
            rows.map { it.label },
        )
        assertTrue("近似解应为 6 位小数：${rows[0].text}", Regex("^-?\\d+\\.\\d{6}$").matches(rows[0].text))
        assertTrue(
            "近似解接近 1.5213797：${rows[0].text}",
            abs(rows[0].text.toDouble() - 1.5213797) < 1e-4,
        )
        assertTrue("迭代次数应为正整数：${rows[1].text}", (rows[1].text.toIntOrNull() ?: 0) > 0)
        assertTrue("最终误差应为 6 位小数：${rows[2].text}", Regex("^-?\\d+\\.\\d{6}$").matches(rows[2].text))
        assertTrue("迭代过程第一行：${rows[3].text}", rows[3].text.startsWith("迭代 1: a="))
        assertTrue(rows[3].text.contains("f(c)="))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun bisectionEndpointRootAndValidationMessages() {
        val endpoint = computeBisectionRows(listOf("x - 1", "1", "2", "0.0001", "100"))
        assertEquals("1.000000", endpoint[0].text)
        assertEquals("0", endpoint[1].text)
        assertEquals("0.000000", endpoint[2].text)
        assertTrue(endpoint[3].text.contains("端点 a 本身正好是根，无需迭代"))

        fun err(inputs: List<String>): String =
            (runCatching { computeBisectionRows(inputs) }.exceptionOrNull() as ToolInputException).message!!

        assertEquals(
            "请输入函数表达式 f(x)",
            err(listOf("", "1", "2", "0.0001", "100")),
        )
        assertEquals(
            "请填写区间端点 a 和 b",
            err(listOf("x", "", "2", "0.0001", "100")),
        )
        assertEquals(
            "最大迭代次数必须是正整数",
            err(listOf("x", "1", "2", "0.0001", "0")),
        )
        assertTrue(
            err(listOf("x^3 - x - 2", "2", "1", "0.0001", "100"))
                .startsWith("区间左端点必须小于右端点（a = "),
        )
        assertTrue(
            err(listOf("x^2 + 1", "1", "2", "0.0001", "100"))
                .startsWith("函数在区间两端点必须异号：f(a) = "),
        )
    }

    // ---------------------------------------------------------------- 16. 函数图像绘制

    @Test
    fun functionPlotRowsAndValidationMatchDart() {
        val failed = functionPlotFailureRows(listOf("x^：bad", "Sqrt[x]：oops"))
        assertEquals(1, failed.size)
        assertEquals("未能绘制的函数", failed[0].label)
        assertEquals("x^：bad\nSqrt[x]：oops", failed[0].text)
        assertTrue(functionPlotFailureRows(emptyList()).isEmpty())

        val err = runCatching { requireAnyPlotted(0, 0) }.exceptionOrNull() as ToolInputException
        assertEquals("请至少填写一个函数表达式", err.message)
        // 有失败说明行或有成功曲线时不再报「请至少填写」。
        requireAnyPlotted(0, 1)
        requireAnyPlotted(1, 0)

        val rangeErr = runCatching { explicitSampleCount(10.0, -10.0) }
            .exceptionOrNull() as ToolInputException
        assertEquals("横轴最小值必须小于最大值", rangeErr.message)
    }

    // ---------------------------------------------------------------- 17. 参数方程绘图

    @Test
    fun parametricEquationLineAndPresetsMatchDart() {
        val spec = planParametricRequest("Cos[t]", "Sin[t]", "0", "6.3", "0.1")
        assertEquals(64, spec.count)
        assertEquals(
            "x = Cos[t]，y = Sin[t]；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）",
            parametricEquationText("Cos[t]", "Sin[t]", "0", "6.3", "0.1", spec.count),
        )
        assertEquals(
            listOf("椭圆", "螺旋线", "抛物线", "心形线"),
            PARAMETRIC_PRESETS.map { it.name },
        )
        val ellipse = PARAMETRIC_PRESETS[0]
        assertEquals(listOf("2*Cos[t]", "Sin[t]", "0", "6.3"), listOf(ellipse.x, ellipse.y, ellipse.tMin, ellipse.tMax))
        val heart = PARAMETRIC_PRESETS[3]
        assertEquals("2*Cos[t]-Cos[2*t]", heart.x)
        assertEquals("2*Sin[t]-Sin[2*t]", heart.y)

        val blank = runCatching {
            planParametricRequest("", "Sin[t]", "0", "6.3", "0.1")
        }.exceptionOrNull() as ToolInputException
        assertEquals("请填写 x(t) 和 y(t) 表达式", blank.message)
    }

    // ---------------------------------------------------------------- UI 接线与雷达提示

    @Test
    fun toolsActivityWiresBatch9eInputsAndOutputs() {
        val source = listOf(
            "src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
        ).map(::File).firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("找不到 ToolsActivity.kt（cwd=${File(".").absolutePath}）")
        // 卷积：逐行增删 + 编号标签
        assertTrue(source.contains("\"添加一行\""))
        assertTrue(source.contains("\"删除一行\""))
        assertTrue(source.contains("取值 \$index"))
        assertTrue(source.contains("概率 \$index"))
        // 函数图像：多函数 + 滑条 + 按钮
        assertTrue(source.contains("\"添加函数\""))
        assertTrue(source.contains("\"删除函数\""))
        assertTrue(source.contains("RangeSlider"))
        assertTrue(source.contains("\"横轴范围\""))
        assertTrue(source.contains("\"纵轴范围\""))
        // 参数方程预设
        assertTrue(source.contains("PARAMETRIC_PRESETS"))
        // 二分法 autoRun + 任意表达式
        assertTrue(source.contains("autoRunToolNames"))
        assertFalse(source.contains("多项式系数"))
        // 输出 label 走统一 ToolRow / TeX
        assertTrue(source.contains("computeCuoWeiRows"))
        assertTrue(source.contains("computeConvolutionRowsFlat"))
        assertTrue(source.contains("computeBisectionRows"))
        assertTrue(source.contains("computeCircleEquationRows"))
        assertTrue(source.contains("computeSymmetryRows"))
        assertTrue(source.contains("computeVectorNormalRows"))
        assertTrue(source.contains("computeGroupAllocationRows"))
        assertTrue(source.contains("computeCycleColoringRows"))
        assertTrue(source.contains("FUNCTION_PLOT_LABEL"))
        assertTrue(source.contains("PARAMETRIC_PLOT_LABEL"))
    }

    @Test
    fun radarHintHasSecondLine() {
        val source = listOf(
            "src/main/java/com/nonvioce/cal/ui/ChartView.kt",
            "app/src/main/java/com/nonvioce/cal/ui/ChartView.kt",
            "native/app/src/main/java/com/nonvioce/cal/ui/ChartView.kt",
        ).map(::File).firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("找不到 ChartView.kt（cwd=${File(".").absolutePath}）")
        assertTrue(source.contains("雷达图需要至少 3 个数据点"))
        assertTrue(source.contains("请添加更多数据"))
    }

    private fun JSONArray.toStringList(): List<String> =
        List(length()) { i -> getString(i) }

    private fun assertFalse(condition: Boolean) = org.junit.Assert.assertFalse(condition)
}
