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
        tools = JSONObject(file.readText(Charsets.UTF_8)).getJSONObject("tools")
    }

    @Test
    fun everyToolHasAtLeastThreeCases() {
        val expected = listOf(
            "histogram", "regression", "chiSquare", "mixedVariance",
            "statisticalCharts", "binomial", "hypergeometric",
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
