package com.nonvioce.cal.tools

import java.util.Locale

/** 与 Dart/ECMAScript `\s` 对齐的空白判定（含 U+00A0、U+3000、U+FEFF 等 Unicode 空白）。 */
private fun isConsoleWhitespace(c: Char): Boolean =
    c.isWhitespace() || c == '\u00A0' || c == '\uFEFF'

private val CONSOLE_WS = Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

private fun consoleTrim(s: String): String = s.trim(::isConsoleWhitespace)

/**
 * 控制台 flutter-free 核心的 Kotlin 对照实现（批次 5）。
 *
 * 语义以 Dart 版 `lib/console_commands.dart` + `lib/console_core.dart` 为准：
 * 命令清单、自动补全、帮助结构、N/plot/clear/history/vars 解析、函数头大小写纠正。
 * golden `console` 段由 Dart 现场生成，`ConsoleCoreTest` 逐条重放比对。
 */
data class ConsoleCommand(
    val name: String,
    val usage: String,
    val desc: String,
    val template: String,
    val aliases: List<String> = emptyList(),
)

val CONSOLE_COMMANDS: List<ConsoleCommand> = listOf(
    ConsoleCommand(
        name = "help",
        usage = "help / ?",
        desc = "显示这份帮助",
        template = "help ",
        aliases = listOf("?"),
    ),
    ConsoleCommand(
        name = "clear",
        usage = "clear [变量] / cls",
        desc = "清空历史或删除指定变量",
        template = "clear ",
        aliases = listOf("cls"),
    ),
    ConsoleCommand(
        name = "reset",
        usage = "reset",
        desc = "清空全部变量和历史，不可撤销",
        template = "reset ",
    ),
    ConsoleCommand(
        name = "history",
        usage = "history",
        desc = "列出输入过的表达式",
        template = "history ",
    ),
    ConsoleCommand(
        name = "vars",
        usage = "vars",
        desc = "列出当前变量",
        template = "vars ",
    ),
    ConsoleCommand(
        name = "plot",
        usage = "plot <表达式>",
        desc = "绘制单变量函数，x ∈ [-6.3, 6.3]",
        template = "plot ",
    ),
    ConsoleCommand(
        name = "N",
        usage = "N <表达式> [位数]",
        desc = "取近似值，第二参数可选，默认 30 位",
        template = "N[]",
    ),
    ConsoleCommand(
        name = "mcp",
        usage = "mcp",
        desc = "打开 MCP 服务器面板",
        template = "mcp ",
    ),
    ConsoleCommand(
        name = "settings",
        usage = "settings",
        desc = "打开设置面板",
        template = "settings ",
    ),
)

const val CONSOLE_MAX_SUGGESTIONS = 6
const val CONSOLE_DEFAULT_N_DIGITS = "30"

val CONSOLE_CORE_COMMAND_NAMES: Set<String> =
    setOf("help", "clear", "reset", "history", "vars")

/** 按名字或别名查命令。大小写敏感（大写开头的是 Symja 函数）。 */
fun consoleCommandFor(token: String): ConsoleCommand? =
    CONSOLE_COMMANDS.firstOrNull { it.name == token || token in it.aliases }

// ------------------------------------------------------------------ 补全候选

data class ConsoleSuggestion(
    val name: String,
    val desc: String,
    val template: String,
    val cursorOffset: Int,
    val aliases: List<String> = emptyList(),
    val ignoreCase: Boolean = false,
) {
    fun matchesExactly(query: String): Boolean {
        val lower = query.lowercase(Locale.ROOT)
        fun same(s: String): Boolean =
            if (ignoreCase) s.lowercase(Locale.ROOT) == lower else s == query
        return same(name) || aliases.any(::same)
    }

    companion object {
        fun fromCommand(c: ConsoleCommand): ConsoleSuggestion =
            ConsoleSuggestion(
                name = c.name,
                desc = c.desc,
                template = c.template,
                cursorOffset = if (c.template.endsWith("[]")) {
                    c.template.length - 1
                } else {
                    c.template.length
                },
                aliases = c.aliases,
            )

        fun fromFunction(entry: FunctionEntry): ConsoleSuggestion {
            val template = "${entry.name}[]"
            return ConsoleSuggestion(
                name = entry.name,
                desc = entry.help,
                template = template,
                cursorOffset = template.length - 1,
                ignoreCase = true,
            )
        }
    }
}

private fun lastWhitespaceIndex(s: String): Int {
    for (i in s.length - 1 downTo 0) {
        if (isConsoleWhitespace(s[i])) return i
    }
    return -1
}

private fun firstWhitespaceIndex(s: String): Int {
    for (i in s.indices) {
        if (isConsoleWhitespace(s[i])) return i
    }
    return -1
}

/** 光标所在的词（只补第一个 token；已有命令/表达式时返回空串）。 */
fun consoleQueryToken(text: String, cursor: Int): String {
    val c = if (cursor < 0 || cursor > text.length) text.length else cursor
    val before = text.substring(0, c)
    val start = lastWhitespaceIndex(before) + 1
    if (text.substring(0, start).let(::consoleTrim).isNotEmpty()) return ""

    val rest = text.substring(c)
    val ws = firstWhitespaceIndex(rest)
    val end = if (ws < 0) text.length else c + ws
    return text.substring(start, end)
}

fun consoleSuggestionsFor(
    text: String,
    cursor: Int,
    catalog: FunctionCatalog,
): List<ConsoleSuggestion> {
    val query = consoleQueryToken(text, cursor)
    if (query.let(::consoleTrim).isEmpty()) return emptyList()

    val commands = mutableListOf<ConsoleCommand>()
    fun addCommand(c: ConsoleCommand) {
        if (c !in commands) commands.add(c)
    }

    for (c in CONSOLE_COMMANDS) {
        if (c.name.startsWith(query) || c.aliases.any { it.startsWith(query) }) {
            addCommand(c)
        }
    }
    for (c in CONSOLE_COMMANDS) {
        if (c.name.contains(query) || c.aliases.any { it.contains(query) }) {
            addCommand(c)
        }
    }
    for (c in CONSOLE_COMMANDS) {
        if (c.desc.contains(query)) addCommand(c)
    }

    if (commands.isNotEmpty()) {
        val items = commands.map { ConsoleSuggestion.fromCommand(it) }
        if (items.size == 1 && items.first().matchesExactly(query)) return emptyList()
        return items.take(CONSOLE_MAX_SUGGESTIONS)
    }

    val lower = query.lowercase(Locale.ROOT)
    val functions = mutableListOf<FunctionEntry>()
    fun addFunction(e: FunctionEntry) {
        if (e !in functions) functions.add(e)
    }
    for (e in catalog.functions) {
        if (e.name.lowercase(Locale.ROOT).startsWith(lower)) addFunction(e)
    }
    for (e in catalog.functions) {
        if (e.name.lowercase(Locale.ROOT).contains(lower)) addFunction(e)
    }
    for (e in catalog.functions) {
        if (e.help.contains(query)) addFunction(e)
    }

    val items = functions.map { ConsoleSuggestion.fromFunction(it) }
    if (items.size == 1 && items.first().matchesExactly(query)) return emptyList()
    return items.take(CONSOLE_MAX_SUGGESTIONS)
}

data class ConsolePickResult(val text: String, val cursor: Int)

fun applyConsoleSuggestion(
    text: String,
    cursor: Int,
    suggestion: ConsoleSuggestion,
): ConsolePickResult {
    val c = if (cursor < 0 || cursor > text.length) text.length else cursor
    val before = text.substring(0, c)
    val start = lastWhitespaceIndex(before) + 1
    val rest = text.substring(c)
    val ws = firstWhitespaceIndex(rest)
    val end = if (ws < 0) text.length else c + ws

    val next = text.substring(0, start) + suggestion.template + text.substring(end)
    return ConsolePickResult(next, start + suggestion.cursorOffset)
}

// ------------------------------------------------------------------ 帮助结构

sealed class ConsoleHelpItem

data class ConsoleHelpCommand(
    val syntax: String,
    val desc: String,
    val hint: Boolean = false,
) : ConsoleHelpItem()

data class ConsoleHelpNote(val text: String) : ConsoleHelpItem()

data class ConsoleHelpSection(
    val title: String,
    val items: List<ConsoleHelpItem>,
)

/** 展示用语法串 → 输入框模板（规则与 Dart consoleHelpTemplate 一致）。 */
fun consoleHelpTemplate(syntax: String): String {
    val first = syntax.split(" / ").first()
    val m = Regex("[\\s\\u00A0\\u3000][<\\[]").find(first)
    val head = if (m == null) first else first.substring(0, m.range.first)
    return "$head "
}

val CONSOLE_HELP_SECTIONS: List<ConsoleHelpSection> = listOf(
    ConsoleHelpSection(
        title = "输入",
        items = listOf(
            ConsoleHelpCommand("Integrate[x^2, x]", "积分示例"),
            ConsoleHelpCommand("Solve[x^2-1==0, x]", "解方程示例"),
            ConsoleHelpCommand("a = 42", "赋值示例"),
            ConsoleHelpCommand("%", "上一次求值的结果"),
            ConsoleHelpCommand("↑ / ↓", "翻看输入历史", hint = true),
        ),
    ),
    ConsoleHelpSection(
        title = "命令",
        items = CONSOLE_COMMANDS
            .filter { it.name in CONSOLE_CORE_COMMAND_NAMES }
            .map { ConsoleHelpCommand(it.usage, it.desc) },
    ),
    ConsoleHelpSection(
        title = "图形与工具",
        items = CONSOLE_COMMANDS
            .filter { it.name !in CONSOLE_CORE_COMMAND_NAMES }
            .map { ConsoleHelpCommand(it.usage, it.desc) },
    ),
    ConsoleHelpSection(
        title = "提示",
        items = listOf(
            ConsoleHelpNote("长按结果可复制"),
            ConsoleHelpNote("命令全小写，大写的是 Symja 函数"),
            ConsoleHelpNote("变量和历史自动保存，重启恢复"),
        ),
    ),
)

// ------------------------------------------------------------------ N 参数解析

data class NArgs(val expr: String, val digits: String)

private val DIGITS_TOKEN = Regex("\\d+")

private val INCOMPLETE_TAILS: Set<Char> = setOf(
    '+', '-', '*', '/', '^', ',', '(', '[', '{', '=', '<', '>', '!', '&', '|',
)

private fun looksIncomplete(expr: String): Boolean {
    val t = expr.let(::consoleTrim)
    if (t.isEmpty()) return true
    var depth = 0
    for (ch in t) {
        if (ch == '[' || ch == '(' || ch == '{') depth++
        if (ch == ']' || ch == ')' || ch == '}') depth--
    }
    if (depth != 0) return true
    return t.last() in INCOMPLETE_TAILS
}

/** `N <表达式> [位数]` 的参数解析（与 Dart parseNArgs 逐条一致）。 */
fun parseNArgs(args: List<String>): NArgs {
    if (args.isEmpty()) return NArgs("", CONSOLE_DEFAULT_N_DIGITS)
    val last = args.last()
    if (args.size >= 2 && DIGITS_TOKEN.matches(last)) {
        val head = args.subList(0, args.size - 1).joinToString(" ")
        if (!looksIncomplete(head)) return NArgs(head, last)
    }
    return NArgs(args.joinToString(" "), CONSOLE_DEFAULT_N_DIGITS)
}

// ------------------------------------------------------------------ 命令语义

enum class ConsoleOp(val wireName: String) {
    HELP("help"),
    CLEAR_HISTORY("clearHistory"),
    CLEAR_VARIABLE("clearVariable"),
    RESET("reset"),
    HISTORY("history"),
    VARS("vars"),
    OPEN_MCP("openMcp"),
    OPEN_SETTINGS("openSettings"),
    PLOT("plot"),
    N("n"),
}

data class ConsoleCommandPlan(
    val command: ConsoleCommand,
    val op: ConsoleOp,
    val input: String,
    val token: String,
    val args: List<String>,
    val varName: String? = null,
    val expr: String? = null,
    val digits: String? = null,
    val evalExpr: String? = null,
    val text: String? = null,
    val error: String? = null,
)

fun consoleHistoryListing(typed: List<String>): String {
    if (typed.isEmpty()) return "(无)"
    return typed.mapIndexed { i, s -> "[${i + 1}] $s" }.joinToString("\n")
}

fun consoleVarsListing(vars: List<Pair<String, String>>): String {
    if (vars.isEmpty()) return "(无变量)"
    return vars.joinToString("\n") { (name, value) -> "$name = $value" }
}

fun planConsoleCommand(
    rawInput: String,
    typed: List<String> = emptyList(),
    vars: List<Pair<String, String>> = emptyList(),
): ConsoleCommandPlan? {
    val input = rawInput.let(::consoleTrim)
    if (input.isEmpty()) return null
    val parts = input.split(CONSOLE_WS)
    val token = parts.first()
    val cmd = consoleCommandFor(token) ?: return null
    val args = parts.drop(1)

    fun plan(
        op: ConsoleOp,
        varName: String? = null,
        expr: String? = null,
        digits: String? = null,
        evalExpr: String? = null,
        text: String? = null,
        error: String? = null,
    ) = ConsoleCommandPlan(
        command = cmd,
        op = op,
        input = input,
        token = token,
        args = args,
        varName = varName,
        expr = expr,
        digits = digits,
        evalExpr = evalExpr,
        text = text,
        error = error,
    )

    return when (cmd.name) {
        "help" -> plan(ConsoleOp.HELP, text = "帮助")
        "clear" -> {
            if (token == "cls" || parts.size == 1) {
                plan(ConsoleOp.CLEAR_HISTORY)
            } else {
                plan(
                    ConsoleOp.CLEAR_VARIABLE,
                    varName = parts[1],
                    text = "已清除 ${parts[1]}",
                )
            }
        }
        "reset" -> plan(ConsoleOp.RESET, text = "已清空全部变量与历史")
        "history" -> plan(ConsoleOp.HISTORY, text = consoleHistoryListing(typed))
        "vars" -> plan(ConsoleOp.VARS, text = consoleVarsListing(vars))
        "mcp" -> plan(ConsoleOp.OPEN_MCP)
        "settings" -> plan(ConsoleOp.OPEN_SETTINGS)
        "plot" -> {
            val expr = input.substring(cmd.name.length).let(::consoleTrim)
            if (expr.isEmpty()) {
                plan(ConsoleOp.PLOT, error = "用法：plot <表达式>")
            } else {
                plan(
                    ConsoleOp.PLOT,
                    expr = expr,
                    text = "$expr  （x ∈ [-6.3, 6.3]，240 个采样点）",
                )
            }
        }
        "N" -> {
            if (parts.size < 2) {
                plan(ConsoleOp.N, error = "用法：N <表达式> [位数]")
            } else {
                val n = parseNArgs(parts.drop(1))
                plan(
                    ConsoleOp.N,
                    expr = n.expr,
                    digits = n.digits,
                    evalExpr = "N[${n.expr}, ${n.digits}]",
                )
            }
        }
        else -> null
    }
}

// ------------------------------------------------------------------ 函数头大小写纠正

data class NormalizeResult(val expr: String, val note: String?)

private val NORMALIZE_COMMAND_WORDS: Set<String> =
    CONSOLE_COMMANDS.flatMap { listOf(it.name) + it.aliases }.toSet()

private val NORMALIZE_ASSIGNMENT = Regex("(?<![=!]):?=(?!=)")
private val NORMALIZE_FUNC_HEAD = Regex("(?<![A-Za-z0-9_])([A-Za-z][A-Za-z0-9_]*)\\[")

/** `normalizeFunctionCase`：只改函数头大小写、唯一命中、长度 > 1、只看最后一个赋值号右边。 */
fun normalizeFunctionCase(input: String, catalog: FunctionCatalog): NormalizeResult {
    if (input.let(::consoleTrim).isEmpty()) return NormalizeResult(input, null)
    val firstWord = input.let(::consoleTrim).split(CONSOLE_WS).first()
    if (firstWord in NORMALIZE_COMMAND_WORDS) return NormalizeResult(input, null)

    val assigns = NORMALIZE_ASSIGNMENT.findAll(input).toList()
    val from = if (assigns.isEmpty()) 0 else assigns.last().range.last + 1

    val byLower = catalog.functions.groupBy { it.name.lowercase(Locale.ROOT) }
    val sb = StringBuilder()
    var last = 0
    var changed = false
    for (m in NORMALIZE_FUNC_HEAD.findAll(input)) {
        if (m.range.first < from) continue
        val head = m.groupValues[1]
        if (head.length <= 1) continue
        val hits = byLower[head.lowercase(Locale.ROOT)]
        if (hits == null || hits.size != 1) continue
        val right = hits.single().name
        if (right == head) continue
        sb.append(input, last, m.range.first)
        sb.append(right)
        last = m.range.first + head.length
        changed = true
    }
    if (!changed) return NormalizeResult(input, null)
    sb.append(input, last, input.length)
    val expr = sb.toString()
    return NormalizeResult(expr, "（已按 Symja 语法改写为 $expr）")
}
