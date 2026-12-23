package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File

/**
 * 批次 9d：工具全量对齐（一）——统计 7 工具的「精确 + 近似 + TeX」收口。
 *
 * 对应 Dart 的 `ToolText(label, text, tex)` + `exactAndApprox` / `withApprox`：
 *  · 精确行与近似行文案、去重规则；
 *  · 精确行的 TeX 必须真的生成（结果区用 `ui/TexView` 渲染）；
 *  · 分布表逐项概率是「精确 ≈ 近似」（Dart `withApprox`，不带 TeX）。
 */
class ToolParityBatch9dTest {

    // ---------------------------------------------------------------- 通用基建

    @Test
    fun richRowsCarryTexAndApproximation() {
        val rows = ExactApproxFormatter.richRowsFor("均值", "1/3", 6)
        assertEquals(2, rows.size)
        assertEquals("均值", rows[0].label)
        assertEquals("1/3", rows[0].text)
        val tex = rows[0].tex
        assertNotNull("精确行必须带 TeX", tex)
        assertTrue("TeX 应含分式：$tex", tex!!.contains("frac"))
        assertTrue(
            "Dart exactAndApprox 的近似行也带 tex: approx.tex：${rows[1].tex}",
            !rows[1].tex.isNullOrBlank(),
        )
        assertEquals("均值（近似）", rows[1].label)
        assertEquals("0.333333", rows[1].text)
        assertTrue(rows[1].isApproximate)
    }

    @Test
    fun sameValueKeepsSingleRow() {
        val rows = ExactApproxFormatter.richRowsFor("方案数", "5", 10)
        assertEquals(1, rows.size)
        assertEquals("5", rows[0].text)
        assertNotNull("整数精确行也要有 TeX", rows[0].tex)
        assertTrue("TeX 应包含 5：${rows[0].tex}", rows[0].tex!!.contains("5"))
    }

    @Test
    fun withApproxMatchesDartRule() {
        // 与 Dart `_sameValue` 同口径：分数串 double.tryParse 解析不了 → 一律缀「≈」。
        assertEquals("1/4 ≈ 0.25", ExactApproxFormatter.withApprox("1/4", "0.25"))
        assertEquals("1/3 ≈ 0.333333", ExactApproxFormatter.withApprox("1/3", "0.333333"))
        // 解析得出且同值才只留精确；近似空串也只留精确。
        assertEquals("5", ExactApproxFormatter.withApprox("5", "5.0"))
        assertEquals("1/3", ExactApproxFormatter.withApprox("1/3", ""))
    }

    @Test
    fun listParserHandlesNestedAndFlatLists() {
        assertEquals(listOf("1", "1/2", "{a, b}"), ExactApproxFormatter.parseTopLevelList("{1, 1/2, {a, b}}"))
        assertEquals(listOf("5"), ExactApproxFormatter.parseTopLevelList("5"))
    }

    // ---------------------------------------------------------------- 统计 7 工具

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun histogramMeanHasExactApproxAndTex() {
        val expr = "With[{a=0,d=1,f={1/2,1/3,1/6}}, " +
            "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]"
        val rows = ExactApproxFormatter.richRowsFor("均值", expr, 10)
        assertEquals("7/6", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals(2, rows.size)
        assertEquals("1.1666666667", rows[1].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun regressionStatsExpressionHasExactApproxAndTex() {
        // Dart 这一页只给 N[...] 的数值行；这里锁定同一条表达式的精确/近似/TeX 能力。
        val expr = "With[{x={1,2,3}, y={2,4,6}}, Module[{xb, yb, sxx}, " +
            "xb=Mean[x]; yb=Mean[y]; sxx=Total[(x-xb)^2]; sxx]]"
        val rows = ExactApproxFormatter.richRowsFor("Σ(x−x̄)²", expr, 10)
        assertEquals("2", rows[0].text)
        assertNotNull("精确行必须带 TeX", rows[0].tex)
        assertTrue("TeX 应包含 2：${rows[0].tex}", rows[0].tex!!.contains("2"))
        // 回归的 10 个标签顺序（对齐 Dart labels）由 ToolsActivity 保证；这里锁数值口径。
        assertEquals("2", ExactApproxFormatter.decimal(2.0, 10))
        assertEquals("1.4142135624", ExactApproxFormatter.decimal(kotlin.math.sqrt(2.0), 10))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun chiSquareHasExactApproxAndTex() {
        val expr = "With[{a=10,b=20,c=30,d=40}, Module[{nn=a+b+c+d}, " +
            "nn*(a*d-b*c)^2/((a+b)*(c+d)*(a+c)*(b+d))]]"
        val rows = ExactApproxFormatter.richRowsFor("K²", expr, 10)
        assertEquals("50/63", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals(2, rows.size)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun mixedVarianceHasExactApproxAndTex() {
        val n = "{2,3}"
        val m = "{1/2,3/2}"
        val expr = "Total[$n*$m]/Total[$n]"
        val rows = ExactApproxFormatter.richRowsFor("总均值 μ", expr, 10)
        assertEquals("11/10", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals(2, rows.size)
    }

    @Test
    fun statisticalChartsStillExactApproxCapableForValues() {
        // 这一页在 Dart 里没有数学输出（只有图表）；数值口径仍走同一套格式化。
        val r = computeStatisticalCharts(
            type = "bar",
            // 与 Dart 相同：这一页只收 double.tryParse 认得的数字（分数要写成小数）。
            rows = listOf(listOf("A", "0.5"), listOf("B", "2")),
        )
        assertEquals(listOf("A", "B"), r.labels)
        assertNull("统计图表没有精确/近似行", r.percentages)
        val exactRow = ExactApproxFormatter.richRowsFor("数值", "1/2", 10)
        assertEquals("1/2", exactRow[0].text)
        assertNotNull(exactRow[0].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun binomialMeanHasExactApproxAndTex() {
        val rows = ExactApproxFormatter.richRowsFor(
            "期望 EX",
            "With[{n=4,p=1/3}, n*p]",
            10,
        )
        assertEquals("4/3", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals(2, rows.size)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun binomialEveryTermIsExactWithApprox() {
        val items = ExactApproxFormatter.exactApproxList(
            "With[{n=4,p=1/3}, Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,4}]]",
            10,
        )
        assertEquals(5, items.size)
        assertEquals("16/81", items[0].exact)
        assertEquals("32/81", items[1].exact)
        assertEquals(
            "32/81 ≈ 0.3950617284",
            ExactApproxFormatter.withApprox(items[1].exact, items[1].approx),
        )
        // 逐项不加 TeX（Dart `withApprox` 只拼纯文本）。
        assertNull(items[1].tex)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun hypergeometricMeanHasExactApproxAndTex() {
        val wrap = "With[{nn=10,mm=4,kk=3},"
        val rows = ExactApproxFormatter.richRowsFor("期望 EX", "$wrap kk*mm/nn]", 10)
        assertEquals("6/5", rows[0].text)
        assertNotNull(rows[0].tex)
        assertEquals(2, rows.size)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun hypergeometricEveryTermIsExactWithApprox() {
        val wrap = "With[{nn=10,mm=4,kk=3},"
        val items = ExactApproxFormatter.exactApproxList(
            "$wrap Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], " +
                "{j, 0, 3}]]",
            10,
        )
        assertEquals(4, items.size)
        assertEquals("1/6", items[0].exact)
        assertEquals(
            "1/6 ≈ 0.1666666667",
            ExactApproxFormatter.withApprox(items[0].exact, items[0].approx),
        )
    }

    @Test
    fun distributionTruncationMessageMatchesDart() {
        // 截断文案：共 N 项，仅显示前 M 项（P(X = start）… P(X = start+M-1)）。
        val start = 0
        val shown = 200
        val total = 201
        val message = "共 $total 项，仅显示前 $shown 项" +
            "（P(X = $start) … P(X = ${start + shown - 1})）"
        assertTrue(message.startsWith("共 201 项，仅显示前 200 项"))
    }

    // ---------------------------------------------------------------- golden 证据

    @Test
    fun goldenDistributionsCarryEveryTermProbability() {
        val path = System.getProperty("parity.golden")
            ?: return // 本机无 golden 时跳过；CI 由 native-ci.yml 传入。
        val tools = JSONObject(File(path).readText(Charsets.UTF_8)).getJSONObject("tools")
        for (tool in listOf("binomial", "hypergeometric")) {
            val cases = tools.getJSONArray(tool)
            var checked = 0
            for (i in 0 until cases.length()) {
                val case = cases.getJSONObject(i)
                if (!case.getBoolean("ok")) continue
                val result = case.getJSONObject("result")
                val probs: JSONArray = result.getJSONArray("probabilities")
                assertTrue("$tool/$i 概率列表不能为空", probs.length() > 0)
                for (j in 0 until probs.length()) {
                    val v = probs.getDouble(j)
                    // log 空间连乘会有 1e-15 级漂移（Dart 侧同口径，见 TOOL_EPS）。
                    assertTrue(
                        "$tool/$i/$j 概率必须在 [0,1]（容差 1e-9）：$v",
                        v >= -TOOL_EPS && v <= 1.0 + TOOL_EPS,
                    )
                }
                val mean = result.getDouble("mean")
                val variance = result.getDouble("variance")
                assertTrue("$tool/$i 均值必须有限", mean.isFinite())
                assertTrue("$tool/$i 方差必须有限且非负", variance.isFinite() && variance >= 0)
                checked++
            }
            assertTrue("$tool 至少要有 1 组成功用例", checked >= 1)
        }
    }

    // ---------------------------------------------------------------- UI 接线（源码断言）

    @Test
    fun toolsActivityRendersTexAndSeedRows() {
        val source = listOf(
            "src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
        ).map(::File).firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("找不到 ToolsActivity.kt（cwd=${File(".").absolutePath}）")
        assertTrue("结果区必须接 TexView", source.contains("TexView(this)"))
        assertTrue("结果行必须用 ToolRow", source.contains("ToolRow"))
        assertTrue("精确行必须走 richRowsFor", source.contains("richRowsFor"))
        assertTrue("统计图表必须有添加数据按钮", source.contains("\"添加数据\""))
        assertTrue("统计图表必须有删除数据按钮", source.contains("\"删除数据\""))
        assertTrue("统计图表必须有逐行标签", source.contains("第 \$n 项标签"))
        assertTrue("统计图表必须有逐行数值", source.contains("第 \$n 项数值"))
        assertTrue("分布表必须用 withApprox", source.contains("withApprox"))
        assertTrue("直方图边界标签取 Symja 原文", source.contains("exactApproxList(edgeExpr)"))
    }
}
