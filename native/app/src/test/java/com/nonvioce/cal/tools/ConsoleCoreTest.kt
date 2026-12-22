package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 批次 54：控制台命令层重写后的纯逻辑测试。
 *
 * 新命令表：help / clear / vars / reset / del / approx / history；
 * 其余输入（含赋值、函数定义、% 上次结果）都作为表达式交给 SymEngine。
 * 不再保留 plot / N / settings / mcp 旧命令断言，也不依赖旧 Dart golden。
 */
class ConsoleCoreTest {

    private lateinit var catalog: FunctionCatalog

    @Before
    fun loadCatalog() {
        val asset = listOf(
            File("src/main/assets/functions.json"),
            File("app/src/main/assets/functions.json"),
            File("native/app/src/main/assets/functions.json"),
        ).firstOrNull { it.isFile }
            ?: error("找不到 assets/functions.json：${File(".").absolutePath}")
        catalog = FunctionCatalog.parse(asset.readText(Charsets.UTF_8))
    }

    @Test
    fun commandTableIsSimpleAndChineseFriendly() {
        assertEquals(
            listOf("help", "clear", "vars", "reset", "del", "approx", "history"),
            CONSOLE_COMMANDS.map { it.name },
        )
        assertEquals(CONSOLE_COMMANDS.size, CONSOLE_COMMANDS.map { it.name }.toSet().size)
        for (c in CONSOLE_COMMANDS) {
            assertTrue("${c.name} 需要说明", c.desc.isNotBlank())
            assertTrue("${c.name} 的模板要以自身开头", c.template.startsWith(c.name))
        }
        assertNull("旧命令 mcp 已删除", consoleCommandFor("mcp"))
        assertNull("旧命令 plot 已删除", consoleCommandFor("plot"))
        assertNull("旧命令 settings 已删除", consoleCommandFor("settings"))
        assertNull("N 不再作为控制台命令", consoleCommandFor("N"))
        assertEquals("help", consoleCommandFor("?")?.name)
        assertEquals("help", consoleCommandFor("h")?.name)
        assertEquals("clear", consoleCommandFor("cls")?.name)
        assertEquals("del", consoleCommandFor("delete")?.name)
        assertEquals("del", consoleCommandFor("rm")?.name)
        assertEquals("approx", consoleCommandFor("apx")?.name)
        assertEquals("history", consoleCommandFor("hist")?.name)
        assertEquals(CONSOLE_COMMANDS.map { it.name }.toSet(), CONSOLE_CORE_COMMAND_NAMES)
    }

    @Test
    fun suggestionsCoverCommandsAndFunctions() {
        val help = consoleSuggestionsFor("he", 2, catalog)
        assertTrue("he 应提示 help", help.any { it.name == "help" })
        val approx = consoleSuggestionsFor("ap", 2, catalog)
        assertTrue("ap 应提示 approx", approx.any { it.name == "approx" })
        assertTrue("de 应提示删除相关命令", consoleSuggestionsFor("de", 2, catalog).any { it.name == "del" })
        for ((prefix, name) in listOf(
            "he" to "help",
            "cl" to "clear",
            "va" to "vars",
            "re" to "reset",
            "de" to "del",
            "ap" to "approx",
            "hi" to "history",
        )) {
            assertTrue(
                "$prefix 应提示新命令表里的 $name",
                consoleSuggestionsFor(prefix, prefix.length, catalog).any { it.name == name },
            )
        }
        assertTrue("函数名大小写不敏感", consoleSuggestionsFor("Expa", 4, catalog).any { it.name == "Expand" })
        assertTrue(consoleSuggestionsFor("zzz", 3, catalog).isEmpty())
        assertTrue(consoleSuggestionsFor("", 0, catalog).isEmpty())
        assertTrue(consoleSuggestionsFor("   ", 3, catalog).isEmpty())
        assertTrue("已有完整命令时不再补全", consoleSuggestionsFor("vars", 4, catalog).isEmpty())
        assertEquals("he", consoleQueryToken("  he", 4))
        assertEquals("", consoleQueryToken("1 + si", 6))
    }

    @Test
    fun pickingSuggestionFillsTemplateAndCursor() {
        val pick = consoleSuggestionsFor("de", 2, catalog).first { it.name == "del" }
        assertEquals(ConsolePickResult("del ", 4), applyConsoleSuggestion("de", 2, pick))
        val expand = consoleSuggestionsFor("Expa", 4, catalog).first { it.name == "Expand" }
        assertEquals(ConsolePickResult("Expand[]", 7), applyConsoleSuggestion("Expa", 4, expand))
        val custom = ConsoleSuggestion(
            name = "Sin",
            desc = "",
            template = "Sin[]",
            cursorOffset = 4,
            ignoreCase = true,
        )
        assertEquals(ConsolePickResult("Sin[]", 4), applyConsoleSuggestion("si", 2, custom))
    }

    @Test
    fun plansCoreCommands() {
        val help = planConsoleCommand("help")!!
        assertEquals(ConsoleOp.HELP, help.op)
        assertEquals("帮助", help.text)
        assertEquals(ConsoleOp.HELP, planConsoleCommand("?")!!.op)

        val clear = planConsoleCommand("clear")!!
        assertEquals(ConsoleOp.CLEAR_HISTORY, clear.op)
        assertEquals(ConsoleOp.CLEAR_HISTORY, planConsoleCommand("cls")!!.op)

        val vars = planConsoleCommand(
            "vars",
            vars = listOf("a" to "3", "b" to "1/2"),
        )!!
        assertEquals(ConsoleOp.VARS, vars.op)
        assertEquals("a = 3\nb = 1/2", vars.text)

        val reset = planConsoleCommand("reset")!!
        assertEquals(ConsoleOp.RESET, reset.op)
        assertTrue(reset.text!!.contains("清空"))

        val history = planConsoleCommand("history", typed = listOf("1+1", "a=2"))!!
        assertEquals(ConsoleOp.HISTORY, history.op)
        assertEquals("[1] 1+1\n[2] a=2", history.text)
    }

    @Test
    fun plansDelWithClearErrorMessages() {
        val ok = planConsoleCommand("del a")!!
        assertEquals(ConsoleOp.CLEAR_VARIABLE, ok.op)
        assertEquals("a", ok.varName)
        assertEquals("已删除 a", ok.text)
        assertNull(ok.error)

        val missing = planConsoleCommand("del")!!
        assertEquals(ConsoleOp.CLEAR_VARIABLE, missing.op)
        assertEquals("用法：del <变量名>", missing.error)

        val invalid = planConsoleCommand("del 1abc")!!
        assertNotNull(invalid.error)
        assertTrue(invalid.error!!.contains("不合法"))

        val extra = planConsoleCommand("del a b")!!
        assertNotNull(extra.error)
    }

    @Test
    fun plansApproxOnOffAndToggle() {
        val on = planConsoleCommand("approx on", currentApprox = false)!!
        assertEquals(ConsoleOp.APPROX, on.op)
        assertEquals(true, on.approxOn)
        assertEquals("近似已开启", on.text)

        val off = planConsoleCommand("approx off", currentApprox = true)!!
        assertEquals(false, off.approxOn)
        assertEquals("近似已关闭", off.text)

        val toggleOn = planConsoleCommand("approx", currentApprox = false)!!
        assertEquals(true, toggleOn.approxOn)
        val toggleOff = planConsoleCommand("approx", currentApprox = true)!!
        assertEquals(false, toggleOff.approxOn)

        val bad = planConsoleCommand("approx maybe")!!
        assertEquals(ConsoleOp.APPROX, bad.op)
        assertEquals("用法：approx <on|off>", bad.error)

        val tooMany = planConsoleCommand("approx on off")!!
        assertEquals("用法：approx <on|off>", tooMany.error)
    }

    @Test
    fun expressionsAreNotCommands() {
        assertNull(planConsoleCommand(""))
        assertNull(planConsoleCommand("   "))
        assertNull(planConsoleCommand("x^2"))
        assertNull(planConsoleCommand("a = 3"))
        assertNull(planConsoleCommand("f(x) = x^2"))
        assertNull(planConsoleCommand("N[2]"))
        assertNull(planConsoleCommand("% + 1"))
        assertNull(planConsoleCommand("mcp"))
        assertNull(planConsoleCommand("plot x^2"))
        // Unicode 空白同样切词（与旧控制台口径一致）
        for (sep in listOf("　", " ")) {
            val del = planConsoleCommand("del${sep}a")
            assertNotNull(del)
            assertEquals("del", del!!.command.name)
            assertEquals("a", del.varName)
            val approx = planConsoleCommand("approx${sep}on")
            assertEquals(true, approx?.approxOn)
            assertEquals(null, planConsoleCommand("  ${sep} "))
        }
    }

    @Test
    fun helpSectionsAndTemplatesCoverNewCommands() {
        assertEquals(listOf("输入", "命令", "提示"), CONSOLE_HELP_SECTIONS.map { it.title })
        val commandItems = CONSOLE_HELP_SECTIONS
            .flatMap { it.items }
            .filterIsInstance<ConsoleHelpCommand>()
            .map { it.syntax }
        for (c in CONSOLE_COMMANDS) {
            assertTrue("帮助里缺少命令 ${c.usage}", commandItems.any { it == c.usage })
        }
        val allText = CONSOLE_HELP_SECTIONS.flatMap { it.items }.joinToString(" ") {
            when (it) {
                is ConsoleHelpCommand -> it.syntax + " " + it.desc
                is ConsoleHelpNote -> it.text
            }
        }
        assertFalse("帮助里不再宣传 mcp", allText.contains("mcp"))
        assertFalse("帮助里不再有 plot 命令", Regex("\\bplot\\b").containsMatchIn(allText))
        assertEquals("help ", consoleHelpTemplate("help / ?"))
        assertEquals("clear ", consoleHelpTemplate("clear / cls"))
        assertEquals("del ", consoleHelpTemplate("del <变量名>"))
        assertEquals("approx ", consoleHelpTemplate("approx <on|off>"))
        assertFalse("帮助说明含 approx 提示", allText.contains("appro x"))
    }

    @Test
    fun normalizeFunctionCaseStillWorks() {
        assertEquals("del ", normalizeFunctionCase("del Sin", catalog).expr.take(4))
        val r = normalizeFunctionCase("sin[0]", catalog)
        assertEquals("Sin[0]", r.expr)
        assertNotNull(r.note)
        val assign = normalizeFunctionCase("a = sin[0]", catalog)
        assertEquals("a = Sin[0]", assign.expr)
        assertEquals("x^2", normalizeFunctionCase("x^2", catalog).expr)
        assertNull(normalizeFunctionCase("del sin", catalog).note)
    }
}
