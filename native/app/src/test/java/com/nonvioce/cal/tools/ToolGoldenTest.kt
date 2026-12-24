package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * 批次 2：7 个统计工具的 Dart / Kotlin 一致性。
 *
 * golden 的 `tools` 段由 `parity/bin/generate_golden.dart` 调用 Dart 的
 * `lib/tools/xxx_core.dart` 现场生成；本测试用 Kotlin 的 [computeXxx] 重放同一
 * 输入，逐字段比对。
 *
 * 浮点比较：`abs(a-b) <= 1e-9 * max(1, |a|, |b|)`。1e-9 的依据见 [TOOL_EPS]。
 */
class ToolGoldenTest {
    init {
        TestEngineBridge.install()
    }

    private lateinit var root: JSONObject
    private lateinit var tools: JSONObject

    @Before
    fun loadGolden() {
        val path = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val file = File(path)
        assertTrue(
            "golden 文件不存在：$path（先在 parity/ 下执行 dart run bin/generate_golden.dart）",
            file.isFile,
        )
        root = JSONObject(file.readText(Charsets.UTF_8))
        tools = root.getJSONObject("tools")
    }

    @Test
    fun everyToolHasAtLeastThreeCases() {
        val expected = listOf(
            "histogram", "regression", "chiSquare", "mixedVariance",
            "statisticalCharts", "binomial", "hypergeometric",
            "bisection", "vectorNormal", "convolution", "circleEquation",
            "symmetry", "cycleColoring", "groupAllocation", "cuoWeiXiangJian",
        )
        for (tool in expected) {
            assertTrue("golden 缺少工具：$tool", tools.has(tool))
            val cases = tools.getJSONArray(tool)
            assertTrue("$tool 至少要有 3 组用例，现在 ${cases.length()}", cases.length() >= 3)
            var invalid = 0
            for (i in 0 until cases.length()) {
                if (!cases.getJSONObject(i).getBoolean("ok")) invalid++
            }
            assertTrue("$tool 至少要有一组非法输入用例", invalid >= 1)
        }
    }

    @Test
    fun histogramMatchesDart() = runCases("histogram") { input ->
        computeHistogram(
            a = input.getDouble("a"),
            d = input.getDouble("d"),
            frequencies = input.getJSONArray("frequencies").toDoubleList(),
            percentile = if (input.has("percentile")) input.getDouble("percentile") else null,
        ).toJson()
    }

    @Test
    fun regressionMatchesDart() = runCases("regression") { input ->
        computeRegression(
            x = input.getJSONArray("x").toDoubleList(),
            y = input.getJSONArray("y").toDoubleList(),
        ).toJson()
    }

    @Test
    fun chiSquareMatchesDart() = runCases("chiSquare") { input ->
        computeChiSquare(
            a = input.getDouble("a"),
            b = input.getDouble("b"),
            c = input.getDouble("c"),
            d = input.getDouble("d"),
        ).toJson()
    }

    @Test
    fun mixedVarianceMatchesDart() = runCases("mixedVariance") { input ->
        computeMixedVariance(
            sizes = input.getJSONArray("sizes").toDoubleList(),
            means = input.getJSONArray("means").toDoubleList(),
            variances = input.getJSONArray("variances").toDoubleList(),
        ).toJson()
    }

    @Test
    fun statisticalChartsMatchesDart() = runCases("statisticalCharts") { input ->
        val rows = input.getJSONArray("rows")
        computeStatisticalCharts(
            type = input.getString("type"),
            rows = List(rows.length()) { i ->
                val row = rows.getJSONArray(i)
                List(row.length()) { j -> row.getString(j) }
            },
        ).toJson()
    }

    @Test
    fun binomialMatchesDart() = runCases("binomial") { input ->
        computeBinomial(
            n = input.getInt("n"),
            p = input.getDouble("p"),
        ).toJson()
    }

    @Test
    fun hypergeometricMatchesDart() = runCases("hypergeometric") { input ->
        computeHypergeometric(
            total = input.getInt("total"),
            good = input.getInt("good"),
            draw = input.getInt("draw"),
        ).toJson()
    }

    @Test
    fun bisectionMatchesDart() {
        // 批次 70：Dart golden 的 double 二分轨迹是退役 Flutter 规格书遗物，不可逐位复刻；
        // Kotlin 侧走 Giac 精确有理数，数学等价即可，因此对 bisection 用语义容差比较：
        // root / error / 每行字段在 tolerance（或相对量级 1e-9）内，iterations 允许 ±2 行。
        // 宽端点下 Dart 因 double ULP 提前停在 mid==端点/根，精确有理数会继续跑到
        // maxIterations，这种截断导致的 >2 行差异单独豁免；.error 用例仍严格比对文案。
        val cases = tools.getJSONArray("bisection")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val name = case.getString("name")
            val where = "bisection/$name"
            val input = case.getJSONObject("input")
            val compute = {
                computeBisectionPolynomial(
                    coefficients = input.getJSONArray("coefficients").toDoubleList(),
                    a = input.getDouble("a"),
                    b = input.getDouble("b"),
                    tolerance = input.getDouble("tolerance"),
                    maxIterations = input.getInt("maxIterations"),
                ).toJson()
            }
            if (case.getBoolean("ok")) {
                assertBisectionClose(input, case.getJSONObject("result"), compute(), where)
            } else {
                val failure = runCatching { compute() }.exceptionOrNull()
                assertTrue("$where：应当报错", failure is ToolInputException)
                assertEquals(
                    "$where：错误文案不一致",
                    case.getString("error"),
                    (failure as ToolInputException).message,
                )
            }
        }
    }

    private fun assertBisectionClose(
        input: JSONObject,
        expected: JSONObject,
        actual: JSONObject,
        where: String,
    ) {
        val tolerance = input.getDouble("tolerance")
        val maxIterations = input.getInt("maxIterations")
        val initialWidth = abs(input.getDouble("b") - input.getDouble("a"))

        fun within(e: Double, a: Double, scale: Double): Boolean {
            val tol = max(tolerance, 1e-9 * max(1.0, scale))
            return abs(e - a) <= tol
        }

        val eIter = expected.getInt("iterations")
        val aIter = actual.getInt("iterations")
        val cappedByMax = aIter == maxIterations && aIter > eIter + 2
        assertTrue(
            "$where：iterations 预期=$eIter 实际=$aIter（允许 ±2 行）",
            abs(eIter - aIter) <= 2 || cappedByMax,
        )

        val eRoot = expected.getDouble("root")
        val aRoot = actual.getDouble("root")
        assertTrue(
            "$where.root：expected=$eRoot actual=$aRoot（tolerance=$tolerance）",
            within(eRoot, aRoot, max(abs(eRoot), abs(aRoot))),
        )

        val eError = expected.getDouble("error")
        val aError = actual.getDouble("error")
        val errorScale = max(max(abs(eError), abs(aError)), initialWidth)
        assertTrue(
            "$where.error：expected=$eError actual=$aError（tolerance=$tolerance）",
            within(eError, aError, errorScale),
        )

        val eRows = expected.getJSONArray("rows")
        val aRows = actual.getJSONArray("rows")
        if (!cappedByMax) {
            assertTrue(
                "$where：rows 长度预期=${eRows.length()} 实际=${aRows.length()}（允许 ±2 行）",
                abs(eRows.length() - aRows.length()) <= 2,
            )
        }
        val n = if (eRows.length() < aRows.length()) eRows.length() else aRows.length()
        for (r in 0 until n) {
            val er = eRows.getJSONObject(r)
            val ar = aRows.getJSONObject(r)
            val rowScale = max(
                1.0,
                listOf("a", "b", "c", "fc").maxOf { k ->
                    max(abs(er.getDouble(k)), abs(ar.getDouble(k)))
                },
            )
            val eRowIter = er.getInt("iteration")
            val aRowIter = ar.getInt("iteration")
            assertTrue(
                "$where.rows[$r].iteration：expected=$eRowIter actual=$aRowIter",
                abs(eRowIter - aRowIter) <= 2,
            )
            for (k in listOf("a", "b", "c", "fc")) {
                val ev = er.getDouble(k)
                val av = ar.getDouble(k)
                assertTrue(
                    "$where.rows[$r].$k：expected=$ev actual=$av（scale=$rowScale tol=$tolerance）",
                    within(ev, av, rowScale),
                )
            }
        }
    }

    @Test
    fun vectorNormalMatchesDart() = runCases("vectorNormal") { input ->
        computeVectorNormal(
            ax = input.getDouble("ax"), ay = input.getDouble("ay"), az = input.getDouble("az"),
            bx = input.getDouble("bx"), by = input.getDouble("by"), bz = input.getDouble("bz"),
            cx = input.getDouble("cx"), cy = input.getDouble("cy"), cz = input.getDouble("cz"),
        ).toJson()
    }

    @Test
    fun convolutionMatchesDart() = runCases("convolution") { input ->
        computeConvolution(
            xValues = input.getJSONArray("xValues").toDoubleList(),
            xProbabilities = input.getJSONArray("xProbabilities").toDoubleList(),
            yValues = input.getJSONArray("yValues").toDoubleList(),
            yProbabilities = input.getJSONArray("yProbabilities").toDoubleList(),
        ).toJson()
    }

    @Test
    fun circleEquationMatchesDart() = runCases("circleEquation") { input ->
        computeCircleEquation(
            x1 = input.getDouble("x1"), y1 = input.getDouble("y1"),
            x2 = input.getDouble("x2"), y2 = input.getDouble("y2"),
            x3 = input.getDouble("x3"), y3 = input.getDouble("y3"),
        ).toJson()
    }

    @Test
    fun symmetryMatchesDart() = runCases("symmetry") { input ->
        when (input.getInt("mode")) {
            0 -> computePointAboutLine(
                x = input.getDouble("x"),
                y = input.getDouble("y"),
                lineA = input.getDouble("lineA"),
                lineB = input.getDouble("lineB"),
                lineC = input.getDouble("lineC"),
            ).toJson()

            1 -> computeLineAboutPoint(
                lineA = input.getDouble("lineA"),
                lineB = input.getDouble("lineB"),
                lineC = input.getDouble("lineC"),
                x = input.getDouble("x"),
                y = input.getDouble("y"),
            ).toJson()

            else -> computeLineAboutLine(
                p = input.getDouble("p"),
                q = input.getDouble("q"),
                r = input.getDouble("r"),
                axisA = input.getDouble("axisA"),
                axisB = input.getDouble("axisB"),
                axisC = input.getDouble("axisC"),
            ).toJson()
        }
    }

    @Test
    fun cycleColoringMatchesDart() = runCases("cycleColoring") { input ->
        computeCycleColoring(
            n = input.getInt("n"),
            k = input.getInt("k"),
        ).toJson()
    }

    @Test
    fun groupAllocationMatchesDart() = runCases("groupAllocation") { input ->
        computeGroupAllocation(
            n = input.getInt("n"),
            k = input.getInt("k"),
        ).toJson()
    }

    @Test
    fun cuoWeiXiangJianMatchesDart() = runCases("cuoWeiXiangJian") { input ->
        computeCuoWeiXiangJian(
            a = input.getDouble("a"),
            b = input.getDouble("b"),
            q = input.getDouble("q"),
            m = input.getInt("m"),
        ).toJson()
    }

    // ------------------------------------------------------------------ 断言

    private fun runCases(tool: String, compute: (JSONObject) -> JSONObject) {
        val cases = tools.getJSONArray(tool)
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val name = case.getString("name")
            val where = "$tool/$name"
            val input = case.getJSONObject("input")
            if (case.getBoolean("ok")) {
                val actual = compute(input)
                assertJsonEquals(case.getJSONObject("result"), actual, where)
            } else {
                val failure = runCatching { compute(input) }.exceptionOrNull()
                assertTrue("$where：应当报错", failure is ToolInputException)
                assertEquals(
                    "$where：错误文案不一致",
                    case.getString("error"),
                    (failure as ToolInputException).message,
                )
            }
        }
    }

    private fun assertJsonEquals(expected: Any?, actual: Any?, where: String) {
        when (expected) {
            is JSONObject -> {
                assertTrue("$where：应为对象，实际 $actual", actual is JSONObject)
                actual as JSONObject
                val expectedKeys = expected.keys().asSequence().toSet()
                val actualKeys = actual.keys().asSequence().toSet()
                assertEquals("$where：字段集合不一致", expectedKeys, actualKeys)
                for (key in expectedKeys) {
                    assertJsonEquals(expected.get(key), actual.get(key), "$where.$key")
                }
            }

            is JSONArray -> {
                assertTrue("$where：应为数组，实际 $actual", actual is JSONArray)
                actual as JSONArray
                assertEquals("$where：数组长度不一致", expected.length(), actual.length())
                for (i in 0 until expected.length()) {
                    assertJsonEquals(expected.get(i), actual.get(i), "$where[$i]")
                }
            }

            is Number -> {
                assertTrue("$where：应为数字，实际 $actual", actual is Number)
                val e = expected.toDouble()
                val a = (actual as Number).toDouble()
                val scale = max(1.0, max(abs(e), abs(a)))
                assertTrue(
                    "$where：expected=$e actual=$a（eps=${TOOL_EPS * scale}）",
                    abs(e - a) <= TOOL_EPS * scale,
                )
            }

            else -> assertEquals(where, expected, actual)
        }
    }

    private fun JSONArray.toDoubleList(): List<Double> =
        List(length()) { i -> getDouble(i) }
}
