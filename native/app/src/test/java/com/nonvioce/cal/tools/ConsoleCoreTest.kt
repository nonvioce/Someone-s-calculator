package com.nonvioce.cal.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 批次 5：控制台核心 Dart / Kotlin 一致性。
 *
 * golden `console` 段由 `parity/bin/generate_golden.dart` 调用 Dart 的
 * `lib/console_core.dart` + `lib/console_commands.dart` 现场生成；本测试逐条重放
 * 补全、点击回填、N 参数解析、命令解析、帮助结构与函数头大小写纠正。
 * 覆盖原 Dart 测试 `console_autocomplete_test.dart` 与 `console_n_args_test.dart`
 * 里的全部用例（逐条搬，不新增自定义口径）。
 */
class ConsoleCoreTest {

    private lateinit var root: JSONObject
    private lateinit var console: JSONObject
    private lateinit var catalog: FunctionCatalog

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
        console = root.getJSONObject("console")
        val asset = listOf(
            File("src/main/assets/functions.json"),
            File("app/src/main/assets/functions.json"),
            File("native/app/src/main/assets/functions.json"),
        ).firstOrNull { it.isFile }
            ?: error("找不到 assets/functions.json：${File(".").absolutePath}")
        catalog = FunctionCatalog.parse(asset.readText(Charsets.UTF_8))
    }

    @Test
    fun commandsMatchDart() {
        val commands = console.getJSONArray("commands")
        assertEquals(CONSOLE_COMMANDS.size, commands.length())
        for (i in 0 until commands.length()) {
            val c = commands.getJSONObject(i)
            val actual = CONSOLE_COMMANDS[i]
            assertEquals(c.getString("name"), actual.name)
            assertEquals(c.getString("usage"), actual.usage)
            assertEquals(c.getString("desc"), actual.desc)
            assertEquals(c.getString("template"), actual.template)
            assertEquals(
                c.getJSONArray("aliases").let { a -> List(a.length()) { a.getString(it) } },
                actual.aliases,
            )
        }
        assertEquals(console.getInt("maxSuggestions"), CONSOLE_MAX_SUGGESTIONS)
        assertEquals(console.getString("defaultNDigits"), CONSOLE_DEFAULT_N_DIGITS)
        assertNull(consoleCommandFor("Help"))
        assertEquals("help", consoleCommandFor("?")?.name)
        assertEquals("clear", consoleCommandFor("cls")?.name)
    }

    @Test
    fun suggestionsMatchDart() {
        val cases = console.getJSONArray("suggestions")
        assertTrue("至少要有 console_autocomplete_test 的 6 条用例", cases.length() >= 6)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val text = c.getString("text")
            val cursor = c.getInt("cursor")
            val where = "console/suggestions[$i] '$text'@$cursor"
            assertEquals(
                "$where：查询词不一致",
                c.getString("query"),
                consoleQueryToken(text, cursor),
            )
            val expected = c.getJSONArray("suggestions")
            val actual = consoleSuggestionsFor(text, cursor, catalog)
            assertEquals("$where：候选数量不一致", expected.length(), actual.size)
            for (j in 0 until expected.length()) {
                val e = expected.getJSONObject(j)
                val a = actual[j]
                assertEquals("$where[$j].name", e.getString("name"), a.name)
                assertEquals("$where[$j].desc", e.getString("desc"), a.desc)
                assertEquals("$where[$j].template", e.getString("template"), a.template)
                assertEquals(
                    "$where[$j].cursorOffset",
                    e.getInt("cursorOffset"),
                    a.cursorOffset,
                )
                assertEquals(
                    "$where[$j].ignoreCase",
                    e.getBoolean("ignoreCase"),
                    a.ignoreCase,
                )
                val aliases = e.getJSONArray("aliases")
                assertEquals(
                    "$where[$j].aliases",
                    List(aliases.length()) { aliases.getString(it) },
                    a.aliases,
                )
            }
        }
        // 直接钉住 console_autocomplete_test.dart 里的界面断言：
        assertTrue(
            consoleSuggestionsFor("pl", 2, catalog).any { it.name == "plot" },
        )
        assertTrue(
            consoleSuggestionsFor("Expa", 4, catalog).any { it.name == "Expand" },
        )
        assertTrue(consoleSuggestionsFor("zzz", 3, catalog).isEmpty())
        assertTrue(consoleSuggestionsFor("", 0, catalog).isEmpty())
        assertTrue(consoleSuggestionsFor("   ", 3, catalog).isEmpty())
        assertTrue(consoleSuggestionsFor("vars", 4, catalog).isEmpty())
    }

    @Test
    fun picksMatchDart() {
        val picks = console.getJSONArray("picks")
        assertTrue(picks.length() >= 4)
        for (i in 0 until picks.length()) {
            val c = picks.getJSONObject(i)
            val s = c.getJSONObject("suggestion")
            val sug = ConsoleSuggestion(
                name = s.getString("name"),
                desc = s.getString("desc"),
                template = s.getString("template"),
                cursorOffset = s.getInt("cursorOffset"),
                aliases = s.getJSONArray("aliases").let { a ->
                    List(a.length()) { a.getString(it) }
                },
                ignoreCase = s.getBoolean("ignoreCase"),
            )
            val r = applyConsoleSuggestion(
                c.getString("text"),
                c.getInt("cursor"),
                sug,
            )
            assertEquals(c.getString("resultText"), r.text)
            assertEquals(c.getInt("resultCursor"), r.cursor)
        }
        // 回归：点击 plot 后填入 `plot ` 并收起焦点留在输入框（光标在末尾）。
        val plot = consoleSuggestionsFor("pl", 2, catalog).first { it.name == "plot" }
        assertEquals(ConsolePickResult("plot ", 5), applyConsoleSuggestion("pl", 2, plot))
        val expand = consoleSuggestionsFor("Expa", 4, catalog).first { it.name == "Expand" }
        assertEquals(
            ConsolePickResult("Expand[]", 7),
            applyConsoleSuggestion("Expa", 4, expand),
        )
    }

    @Test
    fun nArgsCoverAllDartCases() {
        val cases = console.getJSONArray("nArgs")
        assertTrue(
            "N 参数解析至少覆盖 console_n_args_test.dart 的 12 条用例",
            cases.length() >= 12,
        )
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val args = c.getJSONArray("args").let { a ->
                List(a.length()) { a.getString(it) }
            }
            val r = parseNArgs(args)
            assertEquals("nArgs[$i] args=$args expr", c.getString("expr"), r.expr)
            assertEquals("nArgs[$i] args=$args digits", c.getString("digits"), r.digits)
        }
        // 逐条钉死 Dart 测试里的两个回归点。
        assertEquals(NArgs("Sin[1] + 2", "30"), parseNArgs(listOf("Sin[1]", "+", "2")))
        assertEquals(NArgs("Sin[1] + Cos[1]", "8"), parseNArgs(listOf("Sin[1]", "+", "Cos[1]", "8")))
        assertEquals(NArgs("5", "30"), parseNArgs(listOf("5")))
        assertEquals(NArgs("", "30"), parseNArgs(emptyList()))
    }

    @Test
    fun commandPlansMatchDart() {
        val cases = console.getJSONArray("commandPlans")
        assertTrue("至少要有 20 条命令解析用例", cases.length() >= 20)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val input = c.getString("input")
            val typed = c.getJSONArray("typed").let { a ->
                List(a.length()) { a.getString(it) }
            }
            val varsJson = c.getJSONArray("vars")
            val vars = List(varsJson.length()) { idx ->
                val v = varsJson.getJSONObject(idx)
                v.getString("name") to v.getString("value")
            }
            val actual = planConsoleCommand(input, typed, vars)
            if (c.isNull("plan")) {
                assertNull("commandPlans[$i] '$input' 不应识别为命令", actual)
                continue
            }
            assertNotNull("commandPlans[$i] '$input' 应识别为命令", actual)
            val plan = actual!!
            val p = c.getJSONObject("plan")
            val where = "console/plan[$i] '$input'"
            assertEquals("$where.commandName", p.getString("commandName"), plan.command.name)
            assertEquals("$where.op", p.getString("op"), plan.op.wireName)
            assertEquals("$where.input", p.getString("input"), plan.input)
            assertEquals("$where.token", p.getString("token"), plan.token)
            assertEquals(
                "$where.args",
                p.getJSONArray("args").let { a -> List(a.length()) { a.getString(it) } },
                plan.args,
            )
            assertOptString(where, "varName", p, plan.varName)
            assertOptString(where, "expr", p, plan.expr)
            assertOptString(where, "digits", p, plan.digits)
            assertOptString(where, "evalExpr", p, plan.evalExpr)
            assertOptString(where, "text", p, plan.text)
            assertOptString(where, "error", p, plan.error)
        }
    }

    @Test
    fun helpSectionsMatchDart() {
        val sections = console.getJSONArray("helpSections")
        assertEquals(CONSOLE_HELP_SECTIONS.size, sections.length())
        for (i in 0 until sections.length()) {
            val s = sections.getJSONObject(i)
            val actual = CONSOLE_HELP_SECTIONS[i]
            assertEquals(s.getString("title"), actual.title)
            val items = s.getJSONArray("items")
            assertEquals(items.length(), actual.items.size)
            for (j in 0 until items.length()) {
                val item = items.getJSONObject(j)
                val a = actual.items[j]
                if (item.getString("kind") == "command") {
                    assertTrue("$i/$j 应为命令项", a is ConsoleHelpCommand)
                    val cmd = a as ConsoleHelpCommand
                    assertEquals(item.getString("syntax"), cmd.syntax)
                    assertEquals(item.getString("desc"), cmd.desc)
                    assertEquals(item.getBoolean("hint"), cmd.hint)
                    assertEquals(item.getString("template"), consoleHelpTemplate(cmd.syntax))
                } else {
                    assertTrue("$i/$j 应为要点", a is ConsoleHelpNote)
                    assertEquals(item.getString("text"), (a as ConsoleHelpNote).text)
                }
            }
        }
        // console_autocomplete_test.dart 的 help 回归：四节齐全，plot 可点模板；
        assertEquals(
            listOf("输入", "命令", "图形与工具", "提示"),
            CONSOLE_HELP_SECTIONS.map { it.title },
        )
        assertEquals("plot ", consoleHelpTemplate("plot <表达式>"))
        assertEquals("help ", consoleHelpTemplate("help / ?"))
        assertEquals("N ", consoleHelpTemplate("N <表达式> [位数]"))
    }

    @Test
    fun normalizeFunctionCaseMatchesDart() {
        val cases = console.getJSONArray("normalize")
        assertTrue(cases.length() >= 6)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val input = c.getString("input")
            val r = normalizeFunctionCase(input, catalog)
            assertEquals("normalize[$i] '$input' expr", c.getString("expr"), r.expr)
            if (c.isNull("note")) {
                assertNull("normalize[$i] '$input' note", r.note)
            } else {
                assertEquals("normalize[$i] '$input' note", c.getString("note"), r.note)
            }
        }
    }

    private fun assertOptString(
        where: String,
        key: String,
        p: JSONObject,
        actual: String?,
    ) {
        if (p.isNull(key)) {
            assertNull("$where.$key 应为 null", actual)
        } else {
            assertEquals("$where.$key", p.getString(key), actual)
        }
    }
}
