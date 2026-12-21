package com.nonvioce.cal

import com.nonvioce.cal.parity.SessionHistoryEntry
import com.nonvioce.cal.parity.restoreConsoleTypedHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator
import java.io.File

/** 批次 46：任务 A 控制台历史回翻 + 任务 B 函数面板条目 JVM 双路径诊断。 */
class Batch46Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    @Test
    fun restoreTypedFromHistoryKeepsOldToNewAndLimit() {
        val history = listOf(
            SessionHistoryEntry("1+1", "2"),
            SessionHistoryEntry("2+2", "4"),
            SessionHistoryEntry("3+3", "6"),
        )
        assertEquals(listOf("1+1", "2+2", "3+3"), restoreConsoleTypedHistory(history, 200))
        assertEquals("超上限时保留最新（旧→新）", listOf("2+2", "3+3"), restoreConsoleTypedHistory(history, 2))
        assertTrue(restoreConsoleTypedHistory(emptyList(), 200).isEmpty())
    }

    @Test
    fun recallAfterRestoreStepsThroughHistory() {
        // 与 ConsoleActivity recallPrev/recallNext 同口径：recall 从 -1 开始上下翻。
        val typed = restoreConsoleTypedHistory(
            listOf(SessionHistoryEntry("a=1", "1"), SessionHistoryEntry("b=2", "2")),
            200,
        )
        assertTrue("重进后 typed 不能为空", typed.isNotEmpty())
        var recall = -1
        recall = if (recall < 0) typed.size - 1 else (recall - 1).coerceAtLeast(0)
        assertEquals("按 ↑ 先拿到最新一条", "b=2", typed[recall])
        recall = (recall - 1).coerceAtLeast(0)
        assertEquals("再按 ↑ 拿到上一条", "a=1", typed[recall])
        recall++
        assertEquals("按 ↓ 回到较新一条", "b=2", typed[recall])
    }

    @Test
    fun activityBackfillsTypedOnFreshLaunch() {
        val src = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(
            "启动加载历史后应在 typed 为空时回填",
            Regex(
                """if \(typed\.isEmpty\(\)\) \{\s*typed\.addAll\(restoreConsoleTypedHistory\(loadedHistory, TYPED_MAX\)\)\s*recall = -1\s*\}""",
            ).containsMatchIn(src),
        )
        assertTrue(
            "回填放在 runOnUiThread 加载块内（loadedHistory 可用之后）",
            src.indexOf("restoreConsoleTypedHistory(loadedHistory") > src.indexOf("val loadedHistory = store.history()"),
        )
        assertTrue(
            "回填应位于 startupReady = true 之前",
            src.indexOf("restoreConsoleTypedHistory(loadedHistory") < src.indexOf("startupReady = true"),
        )
    }

    @Test
    fun diagnoseFunctionPanelExamplesOnPlainJvm() {
        val examples = listOf(
            "LaplaceTransform[Exp[a*t], t, s]",
            "InverseLaplaceTransform[1/s, s, t]",
            "ZTransform[1/(1-x), x, n]",
            "FourierTransform[Exp[-t^2], t, w]",
            "DSolve[y'[x] == y[x], y[x], x]",
            "Minimize[x^2 - 2*x, x]",
            "Fit[{{1,2},{2,3}}, {1,x}, x]",
        )
        val evaluator = ExprEvaluator(false, 100.toShort())
        for (example in examples) {
            val direct = runCatching { evaluator.evaluate(example)?.toString() }
                .fold({ it ?: "null" }, { "THROW ${it.javaClass.simpleName}: ${it.message}" })
            val sync = runCatching { SymjaEngine.evaluateSync(example) }
                .fold({ it }, { "THROW ${it.javaClass.simpleName}: ${it.message}" })
            println("BATCH46 EXPR | $example | ExprEvaluator=$direct")
            println("BATCH46 SYNC | $example | evaluateSync=$sync")
            if (example.startsWith("Minimize") || example.startsWith("Fit")) {
                println("::warning::BATCH46 EXPR | $example | ExprEvaluator=${direct.replace('\n', ' ')}")
                println("::warning::BATCH46 SYNC | $example | evaluateSync=${sync.replace('\n', ' ')}")
            }
        }
    }
}
