package com.nonvioce.cal

import com.nonvioce.cal.tools.CONSOLE_COMMANDS
import com.nonvioce.cal.tools.CONSOLE_HELP_SECTIONS
import com.nonvioce.cal.tools.ConsoleHelpCommand
import com.nonvioce.cal.tools.ConsoleOp
import com.nonvioce.cal.tools.consoleCommandFor
import com.nonvioce.cal.tools.planConsoleCommand
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 84：绘图代码与 console plot 移出 App 本体，只保留在插件。 */
class Batch84Test {

    private fun repoFile(relative: String): String = listOf(
        File(relative),
        File("../$relative"),
        File("../../$relative"),
    ).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("缺少仓库文件：$relative（cwd=${File(".").absolutePath}）")

    @Test
    fun appModuleContainsNoPlotSources() {
        for (rel in listOf(
            "src/main/java/com/nonvioce/cal/tools/PlotCore.kt",
            "src/main/java/com/nonvioce/cal/tools/PlotSampler.kt",
            "src/main/java/com/nonvioce/cal/ui/PlotView.kt",
            "src/main/java/com/nonvioce/cal/ui/ChartTypes.kt",
            "src/main/java/com/nonvioce/cal/ui/CurveSmoothing.kt",
        )) {
            assertFalse("App 本体不应再有 $rel", File(rel).exists())
        }
    }

    @Test
    fun consoleAndGoldenHaveNoPlotCommand() {
        assertTrue(CONSOLE_COMMANDS.none { it.name == "plot" })
        assertNull(consoleCommandFor("plot"))
        assertNull(planConsoleCommand("plot x^2"))
        assertNull(planConsoleCommand("plot"))
        val helpSyntaxes = CONSOLE_HELP_SECTIONS
            .flatMap { it.items }
            .filterIsInstance<ConsoleHelpCommand>()
            .map { it.syntax }
        assertTrue(helpSyntaxes.none { it.contains("plot") })
        assertTrue(ConsoleOp.entries.none { it.wireName == "plot" })

        val dartCore = repoFile("lib/console_core.dart")
        val dartCommands = repoFile("lib/console_commands.dart")
        assertFalse(dartCore.contains("plot"))
        assertFalse(dartCommands.contains("plot"))
        val generator = repoFile("parity/bin/generate_golden.dart")
        assertFalse("golden 不再生成 plot 段", generator.contains("_plotCases"))
        assertFalse(generator.contains("plot_sample_core"))
    }

    @Test
    fun engineAndConsoleHaveNoPlotDispatch() {
        val engine = File("src/main/java/com/nonvioce/cal/SymjaEngine.kt").readText(Charsets.UTF_8)
        assertFalse(engine.contains("plotSync"))
        assertFalse(engine.contains("fun substituteAns(expr: String)"))
        val pool = File("src/main/java/com/nonvioce/cal/tools/SymjaEvalPool.kt").readText(Charsets.UTF_8)
        assertFalse(pool.contains("evaluateWithTimeout"))
        val console = File("src/main/java/com/nonvioce/cal/ui/ConsoleActivity.kt").readText(Charsets.UTF_8)
        assertFalse(console.contains("ConsoleOp.PLOT"))
        assertFalse(console.contains("PlotSampler"))
        assertFalse(console.contains("PlotView"))
        assertFalse(console.contains("buildExplicitSeries"))
    }

    @Test
    fun pluginOwnsPlotStackAndUsesHostEvaluate() {
        val sampler = File("../plugin-math-tools/src/main/java/com/nonvioce/cal/mathplugin/PlotSampler.kt")
            .readText(Charsets.UTF_8)
        assertTrue(sampler.contains("PluginEval.evaluateWithTimeout"))
        assertFalse(sampler.contains("SymjaEvalPool"))
        for (rel in listOf("PlotCore.kt", "PlotSampler.kt", "PlotView.kt", "CurveSmoothing.kt")) {
            assertTrue(
                "插件应保留 $rel",
                File("../plugin-math-tools/src/main/java/com/nonvioce/cal/mathplugin/$rel").isFile,
            )
        }
        val runtimeCheck = repoFile("native/scripts/check_plugin_runtime.py")
        assertFalse(
            "插件运行时宿主类清单不含 Plot*",
            runtimeCheck.contains("PlotCore") ||
                runtimeCheck.contains("PlotView") ||
                runtimeCheck.contains("PlotSampler"),
        )
    }

    @Test
    fun versionIs202Build37() {
        val props = File("../version.properties").readText(Charsets.UTF_8)
        assertTrue(props.contains("versionName=2.1.0-beta.2"))
        assertTrue(props.contains("buildNumber=41"))
    }
}
