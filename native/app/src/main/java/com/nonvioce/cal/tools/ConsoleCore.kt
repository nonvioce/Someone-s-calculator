package com.nonvioce.cal.tools

import java.util.Locale

/** 与 Dart/ECMAScript `\s` 对齐的空白判定（含 U+00A0、U+3000、U+FEFF 等 Unicode 空白）。 */
private fun isConsoleWhitespace(c: Char): Boolean =
    c.isWhitespace() || c == ' ' || c == '﻿'

private val CONSOLE_WS = Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

private fun consoleTrim(s: String): String = s.trim(::isConsoleWhitespace)

/**
 * 控制台命令层（批次 60：按 Giac 语法重写命令表）。
 *
 * 命令全小写；其余输入一律交给 Giac 求值（函数调用用 `name(args)`）。
 * 批次 5 的旧命令表（N / mcp / clear 变量）按新表替换。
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
        usage = "clear / cls",
        desc = "清空控制台历史",
        template = "clear ",
        aliases = listOf("cls"),
    ),
    ConsoleCommand(
        name = "vars",
        usage = "vars",
        desc = "列出当前变量",
        template = "vars ",
    ),
    ConsoleCommand(
        name = "reset",
        usage = "reset",
        desc = "清空全部变量和历史，不可撤销",
        template = "reset ",
    ),
    ConsoleCommand(
        name = "del",
        usage = "del <变量名>",
        desc = "删除单个变量或函数定义",
        template = "del ",
    ),
    ConsoleCommand(
        name = "approx",
        usage = "approx on|off",
        desc = "切换近似（小数）显示模式",
        template = "approx ",
    ),
    ConsoleCommand(
        name = "history",
        usage = "history",
        desc = "列出输入过的表达式",
        template = "history ",
    ),
    ConsoleCommand(
        name = "plot",
        usage = "plot <表达式>",
        desc = "绘制单变量函数，x ∈ [-6.3, 6.3]",
        template = "plot ",
    ),
    ConsoleCommand(
        name = "settings",
        usage = "settings",
        desc = "打开设置面板",
        template = "settings ",
    ),
)

const val CONSOLE_MAX_SUGGESTIONS = 6

val CONSOLE_CORE_COMMAND_NAMES: Set<String> =
    setOf("help", "clear", "vars", "reset", "del", "approx", "history")

/** 按名字或别名查命令。命令全小写、大小写敏感。 */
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
                cursorOffset = c.template.length,
                aliases = c.aliases,
            )

        fun fromFunction(entry: FunctionEntry): ConsoleSuggestion {
            val name = entry.name
            val template = "$name()"
            return ConsoleSuggestion(
                name = name,
                desc = entry.help,
                template = template,
                cursorOffset = name.length + 1,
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
        if (c.name.startsWith(query) || c.aliases.any { it.startsWith(query) }) addCommand(c)
    }
    for (c in CONSOLE_COMMANDS) {
        if (c.name.contains(query) || c.aliases.any { it.contains(query) }) addCommand(c)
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

/** 展示用语法串 → 输入框模板。 */
fun consoleHelpTemplate(syntax: String): String {
    val first = syntax.split(" / ").first()
    val m = Regex("[\\s\\u00A0\\u3000][<\\[]").find(first)
    val head = if (m == null) first else first.substring(0, m.range.first)
    return "$head "
}

val CONSOLE_HELP_SECTIONS: List<ConsoleHelpSection> = listOf(
    ConsoleHelpSection(
        title = "输入（Giac 语法，函数调用用圆括号）",
        items = listOf(
            ConsoleHelpCommand("integrate(x^2, x)", "积分示例"),
            ConsoleHelpCommand("solve(x^2-1, x)", "解方程示例"),
            ConsoleHelpCommand("sin(x)", "三角函数示例"),
            ConsoleHelpCommand("a := 42  或  a = 42", "赋值示例"),
            ConsoleHelpCommand("ans", "上一次求值的结果"),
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
            ConsoleHelpNote("命令全小写；函数名也用小写：sin / cos / log / integrate / solve"),
            ConsoleHelpNote("变量和历史自动保存，重启恢复"),
        ),
    ),
)

// ------------------------------------------------------------------ 命令语义

enum class ConsoleOp(val wireName: String) {
    HELP("help"),
    CLEAR_HISTORY("clearHistory"),
    CLEAR_VARIABLE("clearVariable"),
    RESET("reset"),
    HISTORY("history"),
    VARS("vars"),
    APPROX("approx"),
    OPEN_SETTINGS("openSettings"),
    PLOT("plot"),
}

data class ConsoleCommandPlan(
    val command: ConsoleCommand,
    val op: ConsoleOp,
    val input: String,
    val token: String,
    val args: List<String>,
    val varName: String? = null,
    val expr: String? = null,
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

private val VAR_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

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
        text = text,
        error = error,
    )

    return when (cmd.name) {
        "help" -> plan(ConsoleOp.HELP, text = "帮助")
        "clear" -> plan(ConsoleOp.CLEAR_HISTORY)
        "reset" -> plan(ConsoleOp.RESET, text = "已清空全部变量与历史")
        "history" -> plan(ConsoleOp.HISTORY, text = consoleHistoryListing(typed))
        "vars" -> plan(ConsoleOp.VARS, text = consoleVarsListing(vars))
        "del" -> {
            val name = args.firstOrNull()
            if (name == null || !VAR_NAME.matches(name)) {
                plan(ConsoleOp.CLEAR_VARIABLE, error = "用法：del <变量名>")
            } else {
                plan(ConsoleOp.CLEAR_VARIABLE, varName = name, text = "已删除 $name")
            }
        }
        "approx" -> {
            val mode = args.firstOrNull()?.lowercase(Locale.ROOT)
            when (mode) {
                "on", "off" -> plan(
                    ConsoleOp.APPROX,
                    expr = mode,
                    text = if (mode == "on") "近似模式：开" else "近似模式：关",
                )
                else -> plan(ConsoleOp.APPROX, error = "用法：approx on|off")
            }
        }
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
        else -> null
    }
}

// ------------------------------------------------------------------ 函数头大小写纠正

data class NormalizeResult(val expr: String, val note: String?)

private val NORMALIZE_COMMAND_WORDS: Set<String> =
    CONSOLE_COMMANDS.flatMap { listOf(it.name) + it.aliases }.toSet()

private val NORMALIZE_ASSIGNMENT = Regex("(?<![=!]):?=(?!=)")
private val NORMALIZE_FUNC_HEAD = Regex("(?<![A-Za-z0-9_])([A-Za-z][A-Za-z0-9_]*)(?=\\s*[\\[(])")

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
    return NormalizeResult(expr, "（已按 Giac 语法改写为 $expr）")
}
