package com.nonvioce.cal

import com.nonvioce.cal.parity.SessionHistoryStore
import com.nonvioce.cal.parity.SymjaApproxFormatter
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.tools.McpBackend
import com.nonvioce.cal.tools.McpProtocol
import com.nonvioce.cal.tools.PlotSampler
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeBinomialRows
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeCycleColoringRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator
import java.io.File
import java.nio.file.Files

/** 批次 23：ocr2 第二次评审的 high 项回归（纯 JVM + 源码契约）。 */
class Ocr2HighFixesTest {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    private fun repoFile(relative: String): String = listOf(
        relative,
        "../$relative",
        "../../$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到仓库文件 $relative（cwd=${File(".").absolutePath}）")

    private inline fun expectInputError(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    // ---------------------------------------------------------------- A 内核

    @Test
    fun mcpServiceReissuesForegroundOnDuplicateStart() {
        val src = source("java/com/nonvioce/cal/McpService.kt")
        assertTrue(
            "重复 startForegroundService 也必须重新 startForeground",
            src.contains("重复触发（快速双击 / 端口未变）也必须再发一次前台通知"),
        )
        assertTrue(
            "首次启动与重复触发都调用 startForeground",
            Regex("startForeground\\(NOTIFICATION_ID, buildNotification\\(port, failed = false\\)\\)")
                .findAll(src).count() >= 2,
        )
        assertFalse("lastError!! 非空断言已移除", src.contains("lastError!!"))
    }

    @Test
    fun symjaEngineDisablesFilesystemAndResetsEvaluatorOnTimeout() {
        val src = source("java/com/nonvioce/cal/SymjaEngine.kt")
        assertFalse(
            "不得进程级开启 Symja 文件 IO（Import/Export 可读写应用私有文件）",
            src.contains("Config.FILESYSTEM_ENABLED = true"),
        )
        assertTrue("超时后重建求值器", src.contains("resetEvaluator()"))
        assertTrue("清掉 worker 中断标记", src.contains("Thread.interrupted()"))
        assertFalse("不得 cancel(true) 中断共享 worker", src.contains("f.cancel(true)"))
        assertTrue(
            "清空变量只清有赋值的用户符号",
            src.contains("it.value.hasAssignedSymbolValue()"),
        )
        assertTrue(
            "先 clearValue 再 Clear[name]，避免异常跳过兜底",
            src.indexOf("sym.clearValue()") < src.indexOf("evaluator().evaluate(\"Clear[\$name]\")"),
        )
    }

    @Test
    fun approxFormatterKeepsLargeIntegersAndRejectsComplex() {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val big = evaluator.evaluate("2^60")
        assertEquals("1152921504606846976", SymjaApproxFormatter.format(big, 10))
        val complex = evaluator.evaluate("N[Sqrt[-2]]")
        assertNull("复数只取实部会静默变成 0，必须返回 null", SymjaApproxFormatter.format(complex, 10))
        val engine = source("java/com/nonvioce/cal/SymjaEngine.kt")
        assertTrue("整数精确结果跳过近似第二段", engine.contains("integerLiteral"))
    }

    @Test
    fun solutionFormatterMultilineAndTexViewSupportsLines() {
        val (text, _) = formatCalculatorResult("{{x->-1},{x->1}}", null)
        assertEquals("x_1 = -1\nx_2 = 1", text)
        val view = source("java/com/nonvioce/cal/ui/TexView.kt")
        assertTrue("TexView 按行拆开纯文本", view.contains("plain.split('\\n')"))
        assertTrue("TexView 逐行绘制", view.contains("for ((i, line) in plainLines.withIndex())"))
        assertTrue("结果设置无障碍文本", view.contains("contentDescription = plainText"))
    }

    @Test
    fun calculatorAndConsoleShareHistoryStore() {
        val dir = Files.createTempDirectory("cal-shared-history").toFile()
        try {
            val a = SessionHistoryStore.shared(dir)
            val b = SessionHistoryStore.shared(dir)
            assertSame("主计算页与控制台必须共用同一实例", a, b)
            a.record("1+1", "2", 1)
            assertTrue(b.history().any { it.input == "1+1" })
        } finally {
            dir.deleteRecursively()
        }
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        val store = source("java/com/nonvioce/cal/parity/SessionHistoryStore.kt")
        assertTrue(calc.contains("SessionHistoryStore.shared(filesDir)"))
        assertTrue(console.contains("SessionHistoryStore.shared(filesDir)"))
        assertTrue("CalculatorActivity onResume 刷新历史预览", calc.contains("updateHistoryPreview()"))
        assertTrue(store.contains("writeLock"))
        assertTrue("save 默认保留磁盘已有 defs", store.contains("optJSONArray(\"defs\")"))
    }

    // ---------------------------------------------------------------- B UI / 工具

    @Test
    fun keypadExposesVirtualNodesAndHandlesMultiTouch() {
        val src = source("java/com/nonvioce/cal/keypad/KeypadView.kt")
        assertTrue("提供虚拟按键节点", src.contains("getAccessibilityNodeProvider"))
        assertTrue(src.contains("AccessibilityNodeProvider"))
        assertTrue("虚拟节点支持点击", src.contains("ACTION_CLICK"))
        assertTrue("抬手调用 performClick", src.contains("performClick()"))
        assertTrue("按 pointerId 跟踪手势", src.contains("activePointerId"))
        assertTrue("处理第二根手指按下", src.contains("ACTION_POINTER_DOWN"))
        assertTrue("处理第二根手指抬起", src.contains("ACTION_POINTER_UP"))
        val strings = source("res/values/strings.xml")
        assertTrue(strings.contains("keypad_content_description"))
    }

    @Test
    fun mcpRejectsNonLoopbackHostAndOrigin() {
        assertTrue(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost("127.0.0.1:8734"))
        assertTrue(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost("localhost:8734"))
        assertTrue(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost("[::1]:8734"))
        assertFalse(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost("evil.example.com"))
        assertFalse(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost("127.0.0.1.evil.com:8734"))
        assertFalse(com.nonvioce.cal.tools.McpBindPolicy.isAllowedHost(null))
        val server = source("java/com/nonvioce/cal/McpServer.kt")
        assertTrue(server.contains("McpBindPolicy.isAllowedHost"))
        assertTrue(server.contains("forbiddenResponse"))
        assertTrue(server.contains("application/json"))
        val protocol = source("java/com/nonvioce/cal/tools/McpProtocol.kt")
        assertTrue(protocol.contains("fun isAllowedHost"))
    }

    @Test
    fun mcpHttpProtocolRequiresInitializeBeforeToolsCall() {
        val backend = object : McpBackend {
            override fun evaluate(expression: String): String = "4"
        }
        val protocol = McpProtocol(backend, requireInitialized = true)
        val call = org.json.JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put(
                "params",
                org.json.JSONObject()
                    .put("name", "evaluate")
                    .put("arguments", org.json.JSONObject().put("expression", "2+2")),
            )
        .toString()
        val before = org.json.JSONObject(protocol.handle(call).body!!)
        assertTrue("未握手 tools/call 必须拒绝：$before", before.has("error"))
        protocol.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        val after = org.json.JSONObject(protocol.handle(call).body!!)
        assertFalse("握手后 tools/call 正常执行：$after", after.has("error"))
        val server = source("java/com/nonvioce/cal/McpServer.kt")
        assertTrue(server.contains("requireInitialized = true"))
    }

    @Test
    fun plotSamplerHasTimeoutAndRejectsNonFinitePoints() {
        val err = runCatching {
            PlotSampler.sampleAt("x^2", "x", listOf(0.0, Double.NaN))
        }.exceptionOrNull()
        assertTrue("非有限采样点必须拒绝：$err", err is ToolInputException)
        val src = source("java/com/nonvioce/cal/tools/PlotSampler.kt")
        assertTrue("Table 路径走 evaluateWithTimeout", src.contains("evaluateWithTimeout"))
        assertFalse("不得 catch Throwable 吞掉 OOM/栈溢出", src.contains("catch (t: Throwable)"))
        assertTrue("超时作为错误抛出", src.contains("采样超时"))
        assertTrue("两条路径都失败时抛出可读错误", src.contains("采样失败："))
    }

    @Test
    fun inputLayoutFillViewportMatchesResultRow() {
        val xml = source("res/layout/activity_calculator.xml")
        val input = xml.substringAfter("android:id=\"@+id/inputScroll\"")
            .substringBefore("</HorizontalScrollView>")
        assertTrue("表达式输入行宽度撑满视口才能右对齐", input.contains("android:fillViewport=\"true\""))
    }

    @Test
    fun bisectionAndCombinatoricPagesEnforceBounds() {
        assertEquals(
            "最大迭代次数过大（上限 100000）",
            expectInputError { computeBisectionRows(listOf("x", "1", "2", "0.0001", "100001")) },
        )
        assertEquals(
            "精度 tolerance 必须大于 0",
            expectInputError { computeBisectionRows(listOf("x", "1", "2", "0", "100")) },
        )
        assertEquals(
            "精度 tolerance 必须大于 0",
            expectInputError { computeBisectionRows(listOf("x", "1", "2", "abc", "100")) },
        )
        assertEquals(
            "n 过大（上限 20）",
            expectInputError { computeGroupAllocationRows(listOf("21", "1"), 10) },
        )
        assertEquals(
            "k 过大（上限 20）",
            expectInputError { computeGroupAllocationRows(listOf("5", "21"), 10) },
        )
        assertEquals(
            "n 过大（上限 63）",
            expectInputError { computeCycleColoringRows(listOf("64", "3"), 10) },
        )
        assertEquals("2", computeCycleColoringRows(listOf("64", "2"), 10)[0].text)
        val cuoWei = expectInputError { computeCuoWeiRows(listOf("1", "0", "2", "1024"), 6) }
        assertTrue("错位相减指数偏移上限：$cuoWei", cuoWei.contains("|m+1|"))
        val logic = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        assertTrue("二分法 c 初始化并先计数再判退出", logic.contains("c=(aa+bb)/2"))
        assertTrue("对称变换行数不足不越界", logic.contains("if (exact.size < 3)"))
        assertTrue("未知模式快速失败", logic.contains("未知对称变换模式"))
    }

    @Test
    fun binomialSkipsExactColumnForHugeN() {
        val r = computeBinomialRows(listOf("2001", "1"), 6)
        val p0 = r.rows.first { it.label == "P(X = 0)" }
        assertEquals("超过上限后只展示数值列，不再输出精确分数", "0", p0.text)
        val pages = source("java/com/nonvioce/cal/tools/ToolPages.kt")
        assertTrue(pages.contains("BINOMIAL_EXACT_MAX_N"))
        val dart = repoFile("lib/tools/binomial_distribution.dart")
        assertTrue("Dart 侧同步上限", dart.contains("kBinomialExactMaxN"))
    }

    // ---------------------------------------------------------------- C 工程

    @Test
    fun auditRootCoversAppUsedSymjaMembers() {
        val src = repoFile("symja-audit/src/main/java/AuditRoot.java")
        assertTrue(src.contains("hasAssignedSymbolValue"))
        assertTrue(src.contains("assignedValue()"))
        assertTrue(src.contains("evalf()"))
        assertTrue(src.contains("getContext()"))
        assertTrue(src.contains("for (IExpr child : ast)"))
        assertFalse("去掉无超时兜底求值", src.contains("evaluator.evaluate(command)"))
        assertFalse("审计根也不开启文件 IO", src.contains("Config.FILESYSTEM_ENABLED = true"))
    }

    @Test
    fun releasePrereleaseFlagDerivedFromTag() {
        val yml = repoFile(".github/workflows/build-apk.yml")
        val step = yml.substringAfter("发布 Release（附 arm64 APK）")
            .substringBefore("警告：预发布使用调试签名")
        assertTrue(
            "正式 tag 必须发布正式 Release，不能硬编码 prerelease: true",
            step.contains("prerelease: \${{ contains(github.ref_name, '-') }}"),
        )
        assertFalse(step.contains("prerelease: true"))
    }
}
