package com.nonvioce.cal.mathplugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.plugin.PluginTheme
import com.nonvioce.cal.tools.GiacMath
import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.ToolHints
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeBisectionPolynomial
import com.nonvioce.cal.tools.computeBisectionRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 65：高中数学工具插件入口与 manifest 契约。 */
class MathToolsPluginTest {

    private class FakeHost(
        private val evaluation: (String) -> String = { "" },
    ) : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("单测不访问 Android Context")

        val pages = mutableListOf<RegisteredPage>()
        val commands = mutableListOf<Triple<String, String, (String) -> String>>()

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(RegisteredPage(id, name, description, factory))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
            commands.add(Triple(name, help, handler))
        }

        override fun evaluate(expr: String): String = evaluation(expr)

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

    private data class RegisteredPage(
        val id: String,
        val name: String,
        val description: String,
        val factory: (Context) -> View,
    )

    @Test
    fun registersSeventeenToolPagesWithUniqueIds() {
        val host = FakeHost()
        MathToolsPlugin().onCreate(host)
        assertEquals(17, host.pages.size)
        assertEquals(17, host.pages.map { it.id }.toSet().size)
        assertEquals(17, host.pages.map { it.name }.toSet().size)
        assertTrue(host.pages.all { it.description.isNotBlank() })
        assertTrue(host.pages.all { it.name.isNotBlank() })
        assertEquals("错位相减法", host.pages.first().name)
        assertEquals("参数方程绘图", host.pages.last().name)
        assertTrue(host.commands.isEmpty())
    }

    @Test
    fun pluginEvalDelegatesToHostEvaluate() {
        val host = FakeHost { expr -> "host:$expr" }
        MathToolsPlugin().onCreate(host)
        try {
            assertEquals("host:1+1", PluginEval.evaluate("1+1"))
        } finally {
            PluginEval.host = null
        }
    }

    @Test
    fun pluginEvalDoesNotFakeTimeout() {
        val host = FakeHost { expr ->
            if (expr == "boom") throw IllegalStateException("引擎错误") else "ok:$expr"
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            assertEquals("ok:1+1", PluginEval.evaluate("1+1", 15_000L))
            assertEquals("ok:1+1", PluginEval.evaluateWithTimeout("1+1", 15_000L))
            val err = runCatching { PluginEval.evaluateWithTimeout("boom", 1L) }.exceptionOrNull()
            assertTrue("同步求值异常应原样上抛：$err", err is IllegalStateException)
            assertEquals("引擎错误", err?.message)
        } finally {
            PluginEval.host = previous
        }
        val src = File("src/main/java/com/nonvioce/cal/tools/PluginEval.kt").readText(Charsets.UTF_8)
        assertFalse("不得再伪造插件侧超时异常", src.contains("PluginEvalTimeoutException"))
    }

    @Test
    fun manifestMatchesPluginEntryAndApiVersion() {
        val manifest = File("src/main/assets/manifest.json").readText(Charsets.UTF_8)
        assertTrue(manifest.contains("\"id\": \"math-tools\""))
        assertTrue(manifest.contains("\"name\": \"高中数学工具\""))
        assertTrue(manifest.contains("\"version\": \"1.1.4\""))
        assertTrue(manifest.contains("\"apiVersion\": 2"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.0.0-beta.6\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.mathplugin.MathToolsPlugin\""))
        assertTrue(manifest.contains("\"description\""))
        assertFalse(manifest.contains("\"entry\": \"com.nonvioce.cal\""))
        assertTrue(
            "插件打包版本号与 manifest 同步",
            File("build.gradle.kts").readText(Charsets.UTF_8)
                .contains("val pluginVersion = \"1.1.4\""),
        )
    }

    @Test
    fun allPluginToolFieldHintsFitNarrowColumnsWithoutTruncation() {
        val source = File("src/main/java/com/nonvioce/cal/ToolsActivity.kt")
            .readText(Charsets.UTF_8)
        val fieldHints = Regex("FieldSpec\\(\"[^\"]*\",\\s*\"([^\"]*)\"")
            .findAll(source).map { it.groupValues[1] }.toList()
        assertTrue("应覆盖全部工具字段提示（实际 ${fieldHints.size}）", fieldHints.size >= 60)
        for (hint in fieldHints) {
            assertTrue(
                "placeholder「$hint」半角宽 ${ToolHints.halfWidth(hint)} 超过窄列上限",
                ToolHints.fitsHint(hint),
            )
        }
        // 动态行（统计图表 / 卷积 / 函数图像）的直接字面量提示也受同一约束。
        val literals = Regex("newFieldEdit\\(\"([^\"]*)\"\\)")
            .findAll(source).map { it.groupValues[1] }.toList() +
            Regex("column\\(\"[^\"]*\",\\s*\"([^\"]*)\",")
                .findAll(source).map { it.groupValues[1] }.toList()
        assertTrue("应覆盖动态输入行提示", literals.size >= 4)
        for (hint in literals) {
            assertTrue(
                "动态 placeholder「$hint」半角宽 ${ToolHints.halfWidth(hint)} 超过上限",
                ToolHints.fitsHint(hint),
            )
        }
        // 被截断过的旧长文案不得回归到 placeholder。
        for (banned in listOf(
            "例如 2/3、sqrt(2)、pi",
            "Ax + By + C = 0 的 A",
            "分数如 1/2，或小数",
            "输入分数如 1/2，或多个值用空格分隔",
        )) {
            assertFalse("长说明应移到标签/页面说明行：$banned", source.contains(banned))
        }
    }

    @Test
    fun longExplanationsLiveInPageNotesAndHintsUseSmallerTwoLineLayout() {
        val source = File("src/main/java/com/nonvioce/cal/ToolsActivity.kt")
            .readText(Charsets.UTF_8)
        // 三点法向量 / 对称变换的长示例保留在页面说明行。
        assertTrue(source.contains("坐标可填分数、sqrt(2)、pi 等表达式"))
        assertTrue(source.contains("直线填 Ax+By+C=0 的系数 A、B、C"))
        assertTrue(source.contains("对称轴填 Ax+By+C=0 的系数 A、B、C"))
        // placeholder 小一号字 + 最多两行 + 不省略号；输入换行被过滤，仍当单行文本处理。
        assertTrue(source.contains("ToolHints.HINT_TEXT_SIZE_SP"))
        assertTrue(source.contains("maxLines = ToolHints.HINT_MAX_LINES"))
        assertTrue(source.contains("ellipsize = null"))
        assertTrue(source.contains("AbsoluteSizeSpan"))
        assertTrue(source.contains("replace('\\n', ' ')"))
    }

    @Test
    fun toolHintWidthRuleMatchesReportedCases() {
        assertTrue(ToolHints.fitsHint("如 2/3"))
        assertTrue(ToolHints.fitsHint("如 1/2"))
        assertTrue(ToolHints.fitsHint("如 1"))
        assertTrue(ToolHints.fitsHint("如 x^3-x-2"))
        assertFalse(ToolHints.fitsHint("例如 2/3、sqrt(2)、pi"))
        assertFalse(ToolHints.fitsHint("Ax + By + C = 0 的 A"))
        assertFalse(ToolHints.fitsHint("分数如 1/2，或小数"))
        assertEquals(6, ToolHints.halfWidth("如 1/2"))
        assertEquals(10, ToolHints.MAX_HINT_HALF_WIDTH)
        assertEquals(2, ToolHints.HINT_MAX_LINES)
    }

    @Test
    fun normalizeInputKeepsExistingMathCasesAndMapsKeypadSymbols() {
        // 原有输入用例保持不变
        assertEquals("2/3", GiacMath.normalizeInput("2/3"))
        assertEquals("-1", GiacMath.normalizeInput("-1"))
        assertEquals("1.5", GiacMath.normalizeInput("1.5"))
        assertEquals("(1+2)/3", GiacMath.normalizeInput("(1+2)/3"))
        assertEquals("sqrt(2)", GiacMath.normalizeInput("sqrt(2)"))
        assertEquals("pi", GiacMath.normalizeInput("pi"))
        // 数字键盘符号写法归一化
        assertEquals("sqrt(2)", GiacMath.normalizeInput("√2"))
        assertEquals("sqrt(2)", GiacMath.normalizeInput("√(2)"))
        assertEquals("sqrt(x)", GiacMath.normalizeInput("√x"))
        assertEquals("2*sqrt(2)", GiacMath.normalizeInput("2√2"))
        assertEquals("pi/2", GiacMath.normalizeInput("π/2"))
        assertEquals("2*pi", GiacMath.normalizeInput("2π"))
        assertEquals("2*3/4", GiacMath.normalizeInput("2×3÷4"))
        assertEquals("(-1)", GiacMath.normalizeInput("（-1）"))
    }

    @Test
    fun toolInputsUseNumericKeyboard() {
        val source = File("src/main/java/com/nonvioce/cal/ToolsActivity.kt").readText(Charsets.UTF_8)
        assertTrue(source.contains("InputType.TYPE_CLASS_NUMBER"))
        assertTrue(source.contains("InputType.TYPE_NUMBER_FLAG_DECIMAL"))
        assertTrue(source.contains("InputType.TYPE_NUMBER_FLAG_SIGNED"))
        assertFalse(source.contains("TYPE_CLASS_TEXT"))
        assertTrue(source.contains("√π"))
        assertTrue(source.contains("GiacMath.normalizeInput"))
    }

    @Test
    fun exactLiteralRationalizesDecimalsAndDecimalFractions() {
        assertEquals("(2/10)", GiacMath.exactLit("0.2"))
        assertEquals("(50/100)", GiacMath.exactLit("0.50"))
        assertEquals("0", GiacMath.exactLit("0.00"))
        assertEquals("((-1)/(2))", GiacMath.exactLit("-1/2"))
        assertEquals("((2/10)/(4/10))", GiacMath.exactLit("0.2/0.4"))
    }

    @Test
    fun plotSamplerSamplesThroughHostEvaluate() {
        val exprs = mutableListOf<String>()
        val host = FakeHost { expr ->
            exprs.add(expr)
            "[0, 0.25, 1]"
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val ys = PlotSampler.sampleExplicit("x^2", "x", 0.0, 1.0, 3)
            assertEquals(listOf(0.0, 0.25, 1.0), ys)
            assertEquals("3 个采样点合并为一次批量求值", 1, exprs.size)
            assertEquals("evalf([(0.0)^2,(0.5)^2,(1.0)^2], 15)", exprs[0])
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotSamplerRejectsNonFiniteAndMapsUndefinedToNaN() {
        val host = FakeHost { expr ->
            if (expr.startsWith("evalf([")) {
                "[-1, undef, 1]"
            } else {
                when {
                    expr.contains("(-1.0)") -> "-1"
                    expr.contains("(0.0)") -> "undef"
                    expr.contains("(1.0)") -> "1"
                    else -> "NaN"
                }
            }
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val ys = PlotSampler.sampleAt("1/x", "x", listOf(-1.0, 0.0, 1.0))
            assertEquals(-1.0, ys[0], 0.0)
            assertTrue("非数值结果应映射为 NaN", ys[1].isNaN())
            assertEquals(1.0, ys[2], 0.0)

            val err = runCatching {
                PlotSampler.sampleAt("x^2", "x", listOf(0.0, Double.NaN))
            }.exceptionOrNull()
            assertTrue("非有限采样点必须拒绝：$err", err is ToolInputException)
            assertFalse("Giac 的 {...} 是集合不是列表", PlotSampler.isListResult("{1,2}", 2))
            assertTrue(PlotSampler.isListResult("[1,2]", 2))
            assertTrue(PlotSampler.isListResult("list[1,2]", 2))
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotSamplerBatchesLargeRequestsWithinBatchSize() {
        val exprs = mutableListOf<String>()
        val host = FakeHost { expr ->
            exprs.add(expr)
            assertTrue("应只走批量调用：$expr", expr.startsWith("evalf([") && expr.endsWith("], 15)"))
            val n = countTopLevelElements(expr)
            "[" + List(n) { "0.5" }.joinToString(",") + "]"
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val ys = PlotSampler.sampleExplicit("x^2", "x", 0.0, 1.0, 2000)
            assertEquals(2000, ys.size)
            assertTrue(ys.all { it == 0.5 })
            // 2000 点按批拆分：16 次批量调用，而不是 2000 次逐点调用。
            assertEquals(16, exprs.size)
            assertTrue("每批不超过 128 个采样点", exprs.all { countTopLevelElements(it) <= 128 })
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun parametricSamplingBatchesBothComponents() {
        val exprs = mutableListOf<String>()
        val host = FakeHost { expr ->
            exprs.add(expr)
            val n = countTopLevelElements(expr)
            if (expr.contains("cos(")) {
                "[" + List(n) { "1" }.joinToString(",") + "]"
            } else {
                "[" + List(n) { "0" }.joinToString(",") + "]"
            }
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            // 参数方程采样路径：x(t)、y(t) 各调一次 sampleExplicit。
            val xs = PlotSampler.sampleExplicit("cos(t)", "t", 0.0, 1.0, 300)
            val ys = PlotSampler.sampleExplicit("sin(t)", "t", 0.0, 1.0, 300)
            assertEquals(300, xs.size)
            assertEquals(300, ys.size)
            assertTrue(xs.all { it == 1.0 })
            assertTrue(ys.all { it == 0.0 })
            // 每条曲线 300 点拆 3 批，两条共 6 次调用（而不是 600 次）。
            assertEquals(6, exprs.size)
            assertTrue(exprs.all { it.startsWith("evalf([") && it.endsWith("], 15)") })
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotSamplerBatchHandlesNonFiniteElements() {
        val host = FakeHost { "[-1, NaN, 1, infinity, -Infinity, undef]" }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val ys = PlotSampler.sampleAt("1/x", "x", listOf(-1.0, 0.0, 1.0, 2.0, 3.0, 4.0))
            assertEquals(-1.0, ys[0], 0.0)
            assertTrue("NaN 应保持 NaN", ys[1].isNaN())
            assertEquals(1.0, ys[2], 0.0)
            assertTrue("+Inf 仍按原逻辑标记为 NaN", ys[3].isNaN())
            assertTrue("-Inf 仍按原逻辑标记为 NaN", ys[4].isNaN())
            assertTrue("undef 仍按原逻辑标记为 NaN", ys[5].isNaN())
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotSamplerBatchParserSplitsOnlyTopLevelCommas() {
        assertEquals(listOf("1", "2", "3"), PlotSampler.parseBatchElements("[1, 2, 3]"))
        assertEquals(listOf("1", "2"), PlotSampler.parseBatchElements("list[1, 2]"))
        assertNull("Giac 的 {...} 是集合不是列表", PlotSampler.parseBatchElements("{1, 2}"))
        assertEquals(
            listOf("max(1, 2)", "[3, 4]", "{5, 6}", "sqrt(7, 8)"),
            PlotSampler.parseBatchElements("[max(1, 2), [3, 4], {5, 6}, sqrt(7, 8)]"),
        )
        assertEquals(
            listOf("\"a,b\"", "\"c\\\"d,e\"", "1"),
            PlotSampler.parseBatchElements("[\"a,b\", \"c\\\"d,e\", 1]"),
        )
        assertEquals(emptyList<String>(), PlotSampler.parseBatchElements("[]"))
        assertEquals(emptyList<String>(), PlotSampler.parseBatchElements("list[]"))
        assertNull("缺右括号应判解析失败", PlotSampler.parseBatchElements("[1, 2"))
        assertNull("多余右括号应判解析失败", PlotSampler.parseBatchElements("[1, 2]]"))
        assertNull("字符串引号未闭合应判解析失败", PlotSampler.parseBatchElements("[1, \"abc]"))
        assertNull("空元素应判解析失败", PlotSampler.parseBatchElements("[1,]"))
        assertNull("非列表应判解析失败", PlotSampler.parseBatchElements(""))
        assertNull("null 应判解析失败", PlotSampler.parseBatchElements(null))
        assertTrue(PlotSampler.isListResult("[1, 2]", 2))
        assertTrue(PlotSampler.isListResult("list[1, 2]", 2))
        assertFalse(PlotSampler.isListResult("[1, 2]", 3))
    }

    @Test
    fun plotSamplerFallsBackToPointwiseWhenBatchCannotBeParsed() {
        for (badResult in listOf("garbage", "[1, 2]", "[1, 2, 3, 4]", "undef")) {
            val exprs = mutableListOf<String>()
            val host = FakeHost { expr ->
                exprs.add(expr)
                if (expr.startsWith("evalf([")) {
                    badResult
                } else {
                    when {
                        expr.contains("(0.0)") -> "0"
                        expr.contains("(0.5)") -> "0.25"
                        expr.contains("(1.0)") -> "1"
                        else -> "NaN"
                    }
                }
            }
            val previous = PluginEval.host
            PluginEval.host = host
            try {
                val ys = PlotSampler.sampleAt("x^2", "x", listOf(0.0, 0.5, 1.0))
                assertEquals("批量结果「$badResult」应退化为逐点求值", listOf(0.0, 0.25, 1.0), ys)
                assertEquals("1 次批量 + 3 次逐点", 4, exprs.size)
                assertTrue(exprs[0].startsWith("evalf(["))
                assertEquals("evalf((0.0)^2, 15)", exprs[1])
                assertEquals("evalf((0.5)^2, 15)", exprs[2])
                assertEquals("evalf((1.0)^2, 15)", exprs[3])
            } finally {
                PluginEval.host = previous
            }
        }
    }

    @Test
    fun plotSamplerBatchFailureReportsErrorWithoutPointwiseFlood() {
        val exprs = mutableListOf<String>()
        val host = FakeHost { expr ->
            exprs.add(expr)
            throw IllegalStateException("引擎超时")
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val err = runCatching {
                PlotSampler.sampleAt("x^2", "x", listOf(0.0, 0.5, 1.0))
            }.exceptionOrNull()
            assertTrue("批量失败应保持原采样失败语义：$err", err is ToolInputException)
            assertEquals("采样失败：引擎超时", err?.message)
            assertEquals("批量调用失败后不应再逐点轰炸 Giac 线程", 1, exprs.size)
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotSamplerTreatsHostErrorTextAsFailureWithoutPointwiseFlood() {
        val exprs = mutableListOf<String>()
        val host = FakeHost { expr ->
            exprs.add(expr)
            "Error: 求值内核仍在执行上一次超时的表达式"
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val err = runCatching {
                PlotSampler.sampleAt("x^2", "x", listOf(0.0, 0.5, 1.0))
            }.exceptionOrNull()
            assertTrue("宿主错误文本应按失败处理：$err", err is ToolInputException)
            assertEquals(
                "采样失败：求值内核仍在执行上一次超时的表达式",
                err?.message,
            )
            assertEquals("宿主错误文本不得退化为逐点轰炸", 1, exprs.size)
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun bisectionDoesNotLeaveLegacyHelpersInUserSession() {
        val calls = mutableListOf<String>()
        val fn = "pua_legacy_bis_f_66"
        val run = "pua_legacy_bis_66"
        val host = FakeHost { expr ->
            calls.add(expr)
            when {
                expr.startsWith("purge(") -> "0"
                expr.contains("$fn(x) :=") -> "0"
                expr.contains("$run(a,b,tol,maxi) :=") -> "0"
                expr.startsWith("$run(") ->
                    "[1.5,2,0.25,[[1,1,2,1.5,0.25],[2,1,1.5,1.25,-0.5]]]"
                else -> throw IllegalStateException("未预期调用：$expr")
            }
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val r = computeBisectionPolynomial(listOf(-1.0, 1.0), 0.0, 2.0, 0.001, 10)
            // 功能与结果保持不变
            assertEquals(1.5, r.root, 0.0)
            assertEquals(2, r.iterations)
            assertEquals(0.25, r.error, 0.0)
            assertEquals(2, r.rows.size)
            assertEquals(1.5, r.rows[0].c, 0.0)
            assertEquals(1.25, r.rows[1].c, 0.0)
            // 定义前先 purge 残留，结束后再 purge 两个内部函数
            assertEquals("purge($fn)", calls[0])
            assertEquals("purge($run)", calls[1])
            assertEquals("purge($fn)", calls[calls.size - 2])
            assertEquals("purge($run)", calls[calls.size - 1])
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun bisectionPurgesLegacyHelpersEvenOnFailure() {
        val fn = "pua_legacy_bis_f_66"
        val run = "pua_legacy_bis_66"
        for (failOn in listOf("define", "run")) {
            val calls = mutableListOf<String>()
            val host = FakeHost { expr ->
                calls.add(expr)
                when {
                    expr.startsWith("purge(") -> "0"
                    expr.contains("$fn(x) :=") -> "0"
                    expr.contains("$run(a,b,tol,maxi) :=") ->
                        if (failOn == "define") "ERROR: 定义失败" else "0"
                    expr.startsWith("$run(") ->
                        if (failOn == "run") "ERROR: 求值失败" else "[1.5,2,0.25,[]]"
                    else -> "0"
                }
            }
            val previous = PluginEval.host
            PluginEval.host = host
            try {
                val err = runCatching {
                    computeBisectionPolynomial(listOf(-1.0, 1.0), 0.0, 2.0, 0.001, 10)
                }.exceptionOrNull()
                assertTrue("失败路径应抛 ToolInputException：$err", err is ToolInputException)
                assertEquals("purge($fn)", calls[calls.size - 2])
                assertEquals("purge($run)", calls[calls.size - 1])
            } finally {
                PluginEval.host = previous
            }
        }
    }

    @Test
    fun bisectionRowsPurgeInternalProgramsEvenOnFailure() {
        val calls = mutableListOf<String>()
        val host = FakeHost { expr ->
            calls.add(expr)
            when {
                expr.startsWith("purge(") -> "0"
                expr.contains("((0) - 1)") -> "-1"
                expr.contains("((2) - 1)") -> "1"
                expr.contains("pua_bis_f_66(x) :=") -> "0"
                expr.contains("pua_bis_run_66(a,b,tol,maxi) :=") -> "0"
                expr.startsWith("pua_bis_run_66(") -> "ERROR: 求值失败"
                expr.startsWith("evalf(") -> if (expr.contains("(2)")) "2" else "0"
                else -> "0"
            }
        }
        val previous = PluginEval.host
        PluginEval.host = host
        try {
            val err = runCatching {
                computeBisectionRows(listOf("x - 1", "0", "2", "0.001", "10"))
            }.exceptionOrNull()
            assertTrue("求值失败应转为 ToolInputException：$err", err is ToolInputException)
            assertEquals("purge(pua_bis_f_66)", calls[calls.size - 2])
            assertEquals("purge(pua_bis_run_66)", calls[calls.size - 1])
        } finally {
            PluginEval.host = previous
        }
    }

    @Test
    fun plotCoreSplitsBreaksAndScalesMargins() {
        val normal = plotMargins(1000, 800, 10f, 1f)
        assertEquals(50f, normal.left, 0.001f)
        assertEquals(12f, normal.top, 0.001f)
        assertEquals(988f, normal.right, 0.001f)
        assertEquals(774f, normal.bottom, 0.001f)
        val large = plotMargins(1000, 800, 40f, 1f)
        assertTrue("大字体左边距随字号增大", large.left > normal.left)
        assertTrue("大字体底边距给标签留更多空间", large.bottom < normal.bottom)

        val series = buildExplicitSeries(listOf(1.0, 2.0, Double.NaN, 4.0), 0.0, 3.0)
        assertEquals(listOf(2), series.breaks)
        assertEquals(2, series.segments.size)
        assertFalse(segmentsHaveFinitePoints(listOf(listOf(PlotPoint(Double.NaN, 0.0)))))
        assertTrue(segmentsHaveFinitePoints(listOf(listOf(PlotPoint(0.0, 1.0)))))
    }

    @Test
    fun pluginOwnsPlotStackWithoutHostPlotClasses() {
        val sampler = File("src/main/java/com/nonvioce/cal/mathplugin/PlotSampler.kt").readText(Charsets.UTF_8)
        assertTrue("采样走插件求值桥", sampler.contains("PluginEval.evaluateWithTimeout"))
        assertTrue("采样按批拼一次向量 evalf", sampler.contains("evalf(["))
        assertFalse("不再伪造插件侧超时", sampler.contains("PluginEvalTimeoutException"))
        assertFalse("不依赖宿主 SymjaEvalPool", sampler.contains("SymjaEvalPool"))
        val core = File("src/main/java/com/nonvioce/cal/mathplugin/PlotCore.kt").readText(Charsets.UTF_8)
        assertTrue(core.contains("package com.nonvioce.cal.mathplugin"))
        val view = File("src/main/java/com/nonvioce/cal/mathplugin/PlotView.kt").readText(Charsets.UTF_8)
        assertTrue(view.contains("package com.nonvioce.cal.mathplugin"))
        val tools = File("src/main/java/com/nonvioce/cal/ToolsActivity.kt").readText(Charsets.UTF_8)
        assertTrue(tools.contains("PlotSampler.sampleExplicit"))
        assertTrue(tools.contains("PlotView(hostContext)"))
    }

    /** 从 `evalf([...], 15)` 的向量参数里数顶层元素个数（fake host 按需生成同长度返回）。 */
    private fun countTopLevelElements(expr: String): Int {
        val start = expr.indexOf('[')
        val end = expr.lastIndexOf(']')
        require(start >= 0 && end > start) { "不是批量向量表达式：$expr" }
        val body = expr.substring(start + 1, end)
        var depth = 0
        var count = 1
        for (c in body) {
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                ',' -> if (depth == 0) count++
            }
        }
        return count
    }

}
