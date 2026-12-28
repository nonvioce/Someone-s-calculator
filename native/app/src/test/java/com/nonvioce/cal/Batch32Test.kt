package com.nonvioce.cal

import com.nonvioce.cal.parity.SessionHistoryStore
import com.nonvioce.cal.parity.SessionStore
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.TexDelim
import com.nonvioce.cal.parity.TexParser
import com.nonvioce.cal.parity.TexScript
import com.nonvioce.cal.parity.TexSeq
import com.nonvioce.cal.tools.SymjaEvalPool
import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.TOOL_EPS
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeGroupAllocation
import com.nonvioce.cal.tools.computeHistogram
import com.nonvioce.cal.tools.formatNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 批次 32：ocr2 剩余 medium（共享求值内核、Symja 稳定性、会话 defs、解析/UI/CI/Dart 边界）。 */
class Batch32Test {
    init {
        TestEngineBridge.install()
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun repoFile(relative: String): String = listOf(
        relative,
        "../$relative",
        "../../$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到仓库文件 $relative")

    private fun expectInputError(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    @Test
    fun formatNumberMatchesDartTwelveSignificantDigitOutput() {
        assertEquals("0", formatNumber(0.0))
        assertEquals("0", formatNumber(-0.0))
        assertEquals("NaN", formatNumber(Double.NaN))
        assertEquals("Infinity", formatNumber(Double.POSITIVE_INFINITY))
        assertEquals("-Infinity", formatNumber(Double.NEGATIVE_INFINITY))
        assertEquals("1", formatNumber(1.0))
        assertEquals("0.333333333333", formatNumber(1.0 / 3.0))
        assertEquals("123.456", formatNumber(123.456))
        assertEquals("123456789012", formatNumber(123456789012.0))
        assertEquals("1.00000000000e+12", formatNumber(1e12))
        assertEquals("1.23456789012e+15", formatNumber(1.23456789012345e15))
        assertEquals("1.00000000000e-7", formatNumber(1e-7))
        assertEquals("0.00000123456789012", formatNumber(1.23456789012345e-6))

        val dart = repoFile("lib/tools/core_util.dart")
        assertTrue("Dart formatNumber 保持 12 位有效数字", dart.contains("v.toStringAsPrecision(12)"))
        assertTrue("Dart 注释说明指数阈值", dart.contains("< -6 或 >= 12"))
    }

    @Test
    fun toolEpsIsAbsoluteAndConsistentAcrossDartKotlin() {
        assertEquals(1e-9, TOOL_EPS, 0.0)
        // 1e-10 的偏差在绝对容差内接受；1e-7 的偏差拒绝。
        val ok = computeHistogram(0.0, 1.0, listOf(0.9999999999), null)
        assertEquals(1, ok.heights.size)
        val err = expectInputError { computeHistogram(0.0, 1.0, listOf(0.9999999), null) }
        assertTrue(err.contains("各组频率之和必须为 1"))
        val dart = repoFile("lib/tools/core_util.dart")
        assertTrue("Dart 注释明确是绝对容差", dart.contains("**绝对** 1e-9"))
        val kit = repoFile("lib/tools/tool_kit.dart")
        assertTrue("tool_kit 复用 toolEps 而不是硬编码 1e-9", kit.contains("toolEps * (1 + x.abs())"))
    }

    @Test
    fun texParserTreatsBracketedGroupsAsScriptBase() {
        val paren = TexParser("(x+1)^2").parse()
        val pScript = paren.children.single() as TexScript
        val delim = pScript.base as TexDelim
        assertEquals("(", delim.open)
        assertEquals(")", delim.close)
        assertEquals("括号内三个字符整体作底", 3, delim.body.children.size)

        val brace = TexParser("{ab}^2").parse()
        val bScript = brace.children.single() as TexScript
        val group = bScript.base as TexSeq
        assertEquals("花括号组整体作底", 2, group.children.size)

        val bracket = TexParser("[x]^3").parse()
        val kScript = bracket.children.single() as TexScript
        assertEquals("[", (kScript.base as TexDelim).open)
    }

    @Test
    fun symjaModeTwoStageSkipsIntegerResults() {
        var secondCalled = false
        val r = SymjaMode.twoStage(
            expr = "40+2",
            approximate = true,
            digits = 10,
            evalExact = { "42" },
            evalApprox = {
                secondCalled = true
                "42.0"
            },
            textOf = { it },
        )
        assertFalse("整数结果不应发起近似第二段", secondCalled)
        assertEquals("42", r)
    }

    @Test
    fun symjaEngineAndToolsShareEvaluatorAndDefs() {
        val engine = source("java/com/nonvioce/cal/SymjaEngine.kt")
        assertFalse("SymjaEngine 不再自建求值 worker", engine.contains("Executors.newSingleThreadExecutor"))
        assertTrue("超时由独立看门狗线程兜底", engine.contains("giac-watchdog"))
        assertTrue("SymjaEngine 复用 SymjaEvalPool 内核", engine.contains("SymjaEvalPool.kernelExecutor"))
        assertTrue("预览有令牌丢弃旧请求", engine.contains("previewToken") && engine.contains("PREVIEW_TIMEOUT_MS"))
        assertTrue("clearAll 走 Giac 上下文重置", engine.contains("GiacCore.clearAll()"))
        assertTrue("近似两段式走 SymjaMode.twoStage", engine.contains("SymjaMode.twoStage("))
        assertTrue("E 键科学计数法送 Symja 前归一化", engine.contains("SymjaScientific.normalize"))
        assertEquals("2000", SymjaEvalPool.evaluate("2E3").toString())

        try {
            // 工具池写入变量 → SymjaEngine 可见；反向同理。
            assertEquals("42", SymjaEvalPool.evaluate("zzb32shared = 42").toString())
            assertEquals("42", SymjaEngine.evaluateSync("zzb32shared"))
            assertEquals("7", SymjaEngine.evaluateSync("zzb32engine = 7"))
            assertEquals("7", SymjaEvalPool.evaluate("zzb32engine").toString())

            val defs = SymjaEngine.exportDefsSync() ?: error("导出会话定义失败")
            assertTrue("导出应包含工具池/引擎写入的定义：$defs", defs.any { it.contains("zzb32engine") })
            SymjaEvalPool.evaluate("Clear[zzb32engine]")
            val (applied, failed) = SymjaEngine.importDefsSync(listOf("zzb32engine = 11"))
            assertEquals(1, applied)
            assertTrue("恢复不应失败：$failed", failed.isEmpty())
            assertEquals("11", SymjaEvalPool.evaluate("zzb32engine").toString())
        } finally {
            SymjaEvalPool.evaluate("Clear[zzb32shared]")
            SymjaEvalPool.evaluate("Clear[zzb32engine]")
        }
    }

    @Test
    fun clearAllAsyncReportsSuccessAndClearsAssignedSymbols() {
        SymjaEvalPool.evaluate("zzb32clear = 5")
        val latch = CountDownLatch(1)
        var ok: Boolean? = null
        SymjaEngine.clearAllAsync { r ->
            ok = r.ok
            latch.countDown()
        }
        assertTrue("clearAllAsync 应在 10s 内回调", latch.await(10, TimeUnit.SECONDS))
        assertEquals(true, ok)
        assertEquals("zzb32clear", SymjaEvalPool.evaluate("zzb32clear").toString())
    }

    @Test
    fun sessionHistoryStoreExportsRestoresAndPreservesDefs() {
        val dir = Files.createTempDirectory("cal-batch32-defs").toFile()
        try {
            fun store() = SessionHistoryStore(SessionStore(dir, "session.json"))
            val first = store()
            first.load()
            val defs = listOf("a = 5", "f[x_] := x^2 + 1")
            first.save(defs = defs)
            val second = store()
            assertTrue(second.load().isEmpty())
            assertEquals(defs, second.savedDefs())
            second.record("1+1", "2", 1)
            second.save()
            assertEquals("save() 不丢已保存 defs", defs, store().apply { load() }.savedDefs())
            second.save(defs = emptyList())
            assertTrue(store().apply { load() }.savedDefs().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun uiContractsRippleIncrementalConsoleActionButtonsAndNoStaleAssets() {
        val nav = source("java/com/nonvioce/cal/ui/NavRailView.kt")
        assertTrue("NavRail 按钮带 RippleDrawable", nav.contains("RippleDrawable") && nav.contains("rippleBackground("))
        val keypad = source("java/com/nonvioce/cal/keypad/KeypadView.kt")
        assertFalse("KeypadView 死代码 showChoiceDialog 已删除", keypad.contains("showChoiceDialog"))
        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue("统一按钮工厂", tools.contains("private fun actionButton(") && tools.contains("minHeight = dp(48)"))
        assertTrue("E-Ink 按钮白底黑字黑描边", tools.contains("backgroundTintList = ColorStateList.valueOf(Color.WHITE)") &&
            tools.contains("strokeColor = ColorStateList.valueOf(Color.BLACK)"))
        assertFalse("只保留工厂内一处 MaterialButton(this) 构造", tools.contains("runButton = MaterialButton(this)"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("Console 增量渲染新条目", console.contains("renderedEntries") && console.contains("addEntryView("))
        assertTrue("Console 启动恢复 defs", console.contains("store.savedDefs()") && console.contains("importDefsSync"))
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("Calculator 启动读取挪后台", calc.contains("startupExecutor.execute") &&
            calc.contains("SessionHistoryStore.shared(filesDir)"))
        assertTrue("Calculator 保存时导出 defs", calc.contains("exportDefsSync()"))
        assertTrue("drawable/ic_launcher.xml 无引用已删除",
            listOf(
                "native/app/src/main/res/drawable/ic_launcher.xml",
                "src/main/res/drawable/ic_launcher.xml",
                "app/src/main/res/drawable/ic_launcher.xml",
            ).none { File(it).exists() })
        assertTrue("manifest 仍指向 mipmap", source("AndroidManifest.xml").contains("@mipmap/ic_launcher"))
    }

    @Test
    fun ciAndAuditGatesAreRobustAndCoverMain() {
        val wf = repoFile(".github/workflows/native-ci.yml")
        assertFalse("不再用固定文本 split 切 job", wf.contains("wf.split('\\n  release:\\n'"))
        assertTrue("按缩进切 job 块", wf.contains("def job_block(name):"))
        val lines = wf.lines()
        fun block(name: String): String {
            val start = lines.indexOfFirst { it == "  $name:" }
            assertTrue("缺 job $name", start >= 0)
            var end = lines.size
            for (j in start + 1 until lines.size) {
                val l = lines[j]
                if (l.startsWith("  ") && !l.startsWith("   ") && l.trim().isNotEmpty() &&
                    !l.trimStart().startsWith("#") && l.trimEnd().endsWith(":")
                ) {
                    end = j
                    break
                }
            }
            return lines.subList(start + 1, end).joinToString("\n")
        }
        for (name in listOf("release", "release-handoff", "report")) {
            assertTrue("$name 应覆盖 main 分支", block(name).contains("refs/heads/main"))
        }
        val proguard = repoFile("native/app/proguard-rules.pro")
        assertTrue("保留 Giac JNI 入口", proguard.contains("com.nonvioce.cal.engine.GiacNative"))
        assertFalse("旧 Symja keep 已移除", proguard.contains("org.matheclipse"))
    }

    @Test
    fun dartPageAndGoldenBoundariesFixed() {
        val page = repoFile("lib/tools/group_allocation.dart")
        assertTrue("Dart 页面同步 n 上限 20", page.contains("if (n > 20)") && page.contains("n 过大（上限 20）"))
        assertTrue("Dart 页面同步 k 上限 20", page.contains("if (k > 20)") && page.contains("k 过大（上限 20）"))
        assertEquals(
            "n 过大（上限 20）",
            expectInputError { computeGroupAllocation(21, 1) },
        )
        val golden = repoFile("parity/bin/generate_golden.dart")
        assertTrue("空槽 golden 至少有一个可重放操作", golden.contains("_docCase('空槽序列化成 Null', [_clear])"))
    }
}
