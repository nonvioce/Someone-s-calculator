package com.nonvioce.cal

import com.nonvioce.cal.keypad.KeypadLayout
import com.nonvioce.cal.keypad.KeypadSpec
import com.nonvioce.cal.tools.SymjaEvalPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 批次 29：ocr2 剩余 medium（MCP 分帧 / 共享求值池 / Console 启动异步 / Keypad 行高）。 */
class Batch29Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    // ── 2. 工具/PlotSampler 共享 evaluator ────────────────────────────

    @Test
    fun symjaEvalPoolSerializesSharedEvaluatorAndWorks() {
        assertEquals("4", SymjaEvalPool.evaluate("2+2").toString())
        assertEquals(
            "1/3",
            com.nonvioce.cal.tools.ExactApproxFormatter.evaluate("1/3", 6).exact,
        )
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 24).map { i ->
                pool.submit<String> {
                    if (i % 2 == 0) {
                        SymjaEvalPool.evaluate("2+2").toString()
                    } else {
                        SymjaEvalPool.evaluate("3*3").toString()
                    }
                }
            }
            futures.forEachIndexed { i, f ->
                assertEquals(if (i % 2 == 0) "4" else "9", f.get(30, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun toolEvaluatorsSharePoolAndNoLongerCreateEnginesPerCall() {
        val plot = source("java/com/nonvioce/cal/tools/PlotSampler.kt")
        assertTrue("PlotSampler 走共享池", plot.contains("SymjaEvalPool.evaluateWithTimeout("))
        assertTrue("PlotSampler 仍保留超时语义", plot.contains("采样超时"))
        val exact = source("java/com/nonvioce/cal/tools/ExactApproxFormatter.kt")
        assertTrue("ExactApproxFormatter 走共享池", exact.contains("SymjaEvalPool.evaluate("))
        assertTrue("ExactApprox 每次求值带超时", exact.contains("SymjaEvalPool.evaluate(expr, TIMEOUT_MS)"))
        val logic = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        val chart = source("java/com/nonvioce/cal/tools/ToolChartData.kt")
        assertTrue(logic.contains("SymjaEvalPool.evaluate("))
        assertTrue(chart.contains("SymjaEvalPool.evaluate("))
        for ((name, src) in listOf(
            "PlotSampler" to plot,
            "ExactApproxFormatter" to exact,
            "ToolPageLogic" to logic,
            "ToolChartData" to chart,
        )) {
            assertTrue("$name 不应再自建 ExprEvaluator", !src.contains("ExprEvaluator("))
        }
        val poolSrc = source("java/com/nonvioce/cal/tools/SymjaEvalPool.kt")
        assertTrue("共享池单线程", poolSrc.contains("newSingleThreadExecutor"))
        assertTrue("worker 为 daemon 线程", poolSrc.contains("isDaemon = true"))
        assertTrue("每次求值走 evaluateWithTimeout", poolSrc.contains("evaluateWithTimeout("))
        assertTrue("超时抛 SymjaEvalTimeoutException", poolSrc.contains("SymjaEvalTimeoutException"))
        assertTrue("共享会话走 SymEngineCore", poolSrc.contains("SymEngineCore.evaluateExact"))
    }

    // ── 3. Console 启动异步 IO + 失败写内存历史 ──────────────────────

    @Test
    fun consoleStartupLoadsCatalogAndHistoryOffMainThread() {
        val src = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("启动加载放到后台线程", src.contains("startupExecutor.execute"))
        assertTrue("后台读取目录", src.contains("FunctionCatalog.fromAssets(applicationContext)"))
        assertTrue("后台初始化共享 store", src.contains("SessionHistoryStore.shared(filesDir)"))
        assertTrue("目录未就绪时补全不崩", src.contains("val cat = catalog") && src.contains("if (cat == null)"))
        assertTrue("启动未完成时提交延后", src.contains("pendingSubmit") && src.contains("startupReady"))
        assertTrue("onDestroy 回收启动线程", src.contains("startupExecutor.shutdownNow()"))
        assertTrue(
            "onCreate 不再同步读 assets",
            !src.contains("catalog = FunctionCatalog.fromAssets(this)"),
        )
    }

    @Test
    fun consoleRecordsFailuresInMemoryButStoreSkipsPersistingThem() {
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("求值失败写内存历史", console.contains("historyStore?.record(raw, null, result.elapsedMs)"))
        assertTrue("命令解析失败写内存历史", console.contains("historyStore?.record(raw, null, 0)"))
        assertTrue("绘图失败写内存历史", console.contains("historyStore?.record(raw, null, 0)"))
        val store = source("java/com/nonvioce/cal/parity/SessionHistoryStore.kt")
        assertTrue("落盘只保留有结果的条目", store.contains("if (e.text == null) continue"))
        // 行为断言：record(null) 进内存 history()，save 后的 JSON 不含失败条目。
        val dir = File.createTempFile("batch29-store", "").let {
            it.delete()
            it.mkdirs()
            it
        }
        try {
            val h = com.nonvioce.cal.parity.SessionHistoryStore(
                com.nonvioce.cal.parity.SessionStore(dir, "session.json"),
            )
            h.record("bad[[", null, 1)
            h.record("1+1", "2", 3)
            h.save(defs = emptyList())
            assertEquals(2, h.history().size)
            val saved = com.nonvioce.cal.parity.SessionStore(dir, "session.json").load()
            assertNotNull(saved)
            val arr = saved!!.getJSONArray("history")
            assertEquals(1, arr.length())
            assertEquals("1+1", arr.getJSONObject(0).getString("input"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 4. KeypadView 行高不低于 48dp ─────────────────────────────────

    @Test
    fun keypadLayoutKeepsMinimumTouchHeightAndScrollsWhenTight() {
        assertEquals(KeypadSpec.KEY_MIN_TOUCH_DP, 48)
        val roomy = KeypadLayout.rowHeightPx(
            availableH = 600,
            totalRows = 7,
            rowGap = 6,
            minTouch = 48,
        )
        assertEquals((600.0 - 6 * 6) / 7.0, roomy.toDouble(), 0.001)
        val tight = KeypadLayout.rowHeightPx(
            availableH = 200,
            totalRows = 7,
            rowGap = 6,
            minTouch = 48,
        )
        assertEquals("可用高度不足时仍保持 48dp 行高", 48.0, tight.toDouble(), 0.0)
        val required = KeypadLayout.requiredHeightPx(
            topStart = 0,
            totalRows = 7,
            rowGap = 6,
            minTouch = 48,
            pad = 6,
        )
        assertEquals(7 * 48 + 6 * 6 + 2 * 6, required)

        val view = source("java/com/nonvioce/cal/keypad/KeypadView.kt")
        assertTrue("行高走纯函数并带 48dp 下限", view.contains("KeypadLayout.rowHeightPx("))
        assertTrue("测量高度取所需高度与可用高度较大值", view.contains("KeypadLayout.requiredHeightPx("))
        val xml = source("res/layout/activity_calculator.xml")
        val host = xml.substringAfter("android:id=\"@+id/keypadHost\"")
            .substringBefore(">")
        assertTrue("键面宿主改为可滚动容器", xml.contains("<ScrollView") && host.contains("fillViewport"))
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("键面按 wrap_content 放入滚动容器", calc.contains("keypadHost.addView(") && calc.contains("LayoutParams.MATCH_PARENT") && calc.contains("LayoutParams.WRAP_CONTENT"))
    }
}
