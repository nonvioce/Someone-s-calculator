/// 控制台的 flutter-free 核心：自动补全、帮助结构、命令解析语义。
///
/// `console_page.dart` 只负责把这些结果渲染出来并调用 SymjaSession；
/// 解析规则集中在这里，`parity/bin/generate_golden.dart` 直接调用本文件
/// 生成 golden，Kotlin 侧 `tools/ConsoleCore.kt` 重放同一份用例。
library;

import 'console_commands.dart';
import 'symja_functions.dart';

/// 补全列表最多显示几行。老板要求不超过 6 条，多了反而挡视线。
const int kConsoleMaxSuggestions = 6;

/// 帮助页「命令」节的核心命令；其余命令归到「图形与工具」节。
const Set<String> kConsoleCoreCommandNames = <String>{
  'help',
  'clear',
  'reset',
  'history',
  'vars',
};

// ------------------------------------------------------------------ 补全候选

/// 一条补全候选。命令和函数统一成这个形状，列表渲染只认这几个字段。
class ConsoleSuggestion {
  const ConsoleSuggestion({
    required this.name,
    required this.desc,
    required this.template,
    required this.cursorOffset,
    this.aliases = const <String>[],
    this.ignoreCase = false,
  });

  /// 命令候选：模板直接取清单里的，别名用于「已完整输入就不显示」的判断。
  factory ConsoleSuggestion.fromCommand(ConsoleCommand c) {
    return ConsoleSuggestion(
      name: c.name,
      desc: c.desc,
      template: c.template,
      // `N[]` 这类模板把光标放在 `[` 与 `]` 之间；其余停在末尾。
      cursorOffset: c.template.endsWith('[]')
          ? c.template.length - 1
          : c.template.length,
      aliases: c.aliases,
    );
  }

  /// 函数候选：填 `Name[]`，光标停在括号里，直接输入参数即可。
  factory ConsoleSuggestion.fromFunction(String name) {
    final template = '$name[]';
    return ConsoleSuggestion(
      name: name,
      desc: kSymjaFunctionHelp[name] ?? 'Symja 函数',
      template: template,
      cursorOffset: template.length - 1,
      // 函数检索本就忽略大小写（`expand` 会先被纠正成 `Expand`），判断「已完整输入」同理。
      ignoreCase: true,
    );
  }

  final String name;
  final String desc;
  final String template;

  /// 光标在模板内的偏移；调用方加上替换起点就是输入框里的绝对位置。
  final int cursorOffset;
  final List<String> aliases;

  /// 比较「查询词是否已等于候选」时是否忽略大小写。
  /// 命令区分大小写（大写的是 Symja 函数），函数候选则忽略。
  final bool ignoreCase;

  /// 查询词是否已经就是这个候选本身。命中则不必再弹建议。
  bool matchesExactly(String query) {
    final lower = query.toLowerCase();
    bool same(String s) => ignoreCase ? s.toLowerCase() == lower : s == query;
    return same(name) || aliases.any(same);
  }
}

/// 光标所在的词：光标前最后一个空格之后、光标后第一个空格之前。
/// 只补**第一个 token** —— 前面已经有命令/表达式时直接返回空，
/// 免得在 `plot x` 的参数位置弹出一堆函数建议。
String consoleQueryToken(String text, int cursor) {
  var c = cursor;
  if (c < 0 || c > text.length) c = text.length;

  final before = text.substring(0, c);
  final start = before.lastIndexOf(RegExp(r'\s')) + 1;
  // start 之前除了空白还有内容，说明已经在第二个 token 上，不补全。
  if (text.substring(0, start).trim().isNotEmpty) return '';

  final rest = text.substring(c);
  final ws = RegExp(r'\s').firstMatch(rest);
  final end = ws == null ? text.length : c + ws.start;

  return text.substring(start, end);
}

/// 根据输入框内容和光标位置计算补全建议。
List<ConsoleSuggestion> consoleSuggestionsFor(String text, int cursor) {
  final query = consoleQueryToken(text, cursor);
  if (query.trim().isEmpty) return const <ConsoleSuggestion>[];

  // ---- 第一优先：命令。前缀 > 包含 > 别名 > 中文说明包含 ----
  // 命令按**区分大小写**匹配：项目约定大写开头的是 Symja 函数，
  // 若这里也忽略大小写，输入 `S` 会先弹出 `settings` 而不是 `Sin`/`Solve`。
  final commands = <ConsoleCommand>[];
  void addCommand(ConsoleCommand c) {
    if (!commands.contains(c)) commands.add(c);
  }

  for (final c in kConsoleCommands) {
    if (c.name.startsWith(query) ||
        c.aliases.any((a) => a.startsWith(query))) {
      addCommand(c);
    }
  }
  for (final c in kConsoleCommands) {
    if (c.name.contains(query) || c.aliases.any((a) => a.contains(query))) {
      addCommand(c);
    }
  }
  for (final c in kConsoleCommands) {
    if (c.desc.contains(query)) addCommand(c);
  }

  if (commands.isNotEmpty) {
    final items = commands.map(ConsoleSuggestion.fromCommand).toList();
    // 完整敲出一个唯一命令（如 `vars`）就不再挡视线；还有别的候选时继续显示，
    // 方便用户在 clear / cls 这类相近写法之间挑。
    if (items.length == 1 && items.first.matchesExactly(query)) {
      return const <ConsoleSuggestion>[];
    }
    return items.take(kConsoleMaxSuggestions).toList();
  }

  // ---- 没有命令命中，再匹配 Symja 函数（大小写不敏感 + 中文说明）----
  final lower = query.toLowerCase();
  final functions = <String>[];
  void addFunction(String name) {
    if (!functions.contains(name)) functions.add(name);
  }

  for (final name in kSymjaFunctions) {
    if (name.toLowerCase().startsWith(lower)) addFunction(name);
  }
  for (final name in kSymjaFunctions) {
    if (name.toLowerCase().contains(lower)) addFunction(name);
  }
  for (final name in kSymjaFunctions) {
    final help = kSymjaFunctionHelp[name];
    if (help != null && help.contains(query)) addFunction(name);
  }

  final items = functions.map(ConsoleSuggestion.fromFunction).toList();
  if (items.length == 1 && items.first.matchesExactly(query)) {
    return const <ConsoleSuggestion>[];
  }
  return items.take(kConsoleMaxSuggestions).toList();
}

/// 把光标所在的词替换成候选模板，返回新文本与光标绝对位置。
/// 前面已输入的内容（如 `plot `）保留下来；模板以 `[]` 结尾时把光标停在括号中间。
({String text, int cursor}) applyConsoleSuggestion(
  String text,
  int cursor,
  ConsoleSuggestion s,
) {
  var c = cursor;
  if (c < 0 || c > text.length) c = text.length;

  final before = text.substring(0, c);
  final start = before.lastIndexOf(RegExp(r'\s')) + 1;
  final rest = text.substring(c);
  final ws = RegExp(r'\s').firstMatch(rest);
  final end = ws == null ? text.length : c + ws.start;

  final next = text.substring(0, start) + s.template + text.substring(end);
  return (text: next, cursor: start + s.cursorOffset);
}

// ------------------------------------------------------------------ 帮助结构

/// 帮助条目只有两种形态：可点的命令/示例，或纯要点。
sealed class ConsoleHelpItem {
  const ConsoleHelpItem();
}

/// 可点的命令/示例：左列语法（monospace），右列说明。
class ConsoleHelpCommand extends ConsoleHelpItem {
  const ConsoleHelpCommand(this.syntax, this.desc, {this.hint = false});

  final String syntax;
  final String desc;

  /// 符号键提示（如 ↑ / ↓）不是命令，没有可填进输入框的模板。
  final bool hint;
}

/// 纯要点：没有语法列，整行不可点，只占一条带 · 的缩进文字。
class ConsoleHelpNote extends ConsoleHelpItem {
  const ConsoleHelpNote(this.text);

  final String text;
}

/// 一节帮助：标题 + 若干条目。
class ConsoleHelpSection {
  const ConsoleHelpSection({required this.title, required this.items});

  final String title;
  final List<ConsoleHelpItem> items;
}

/// 展示用的语法串 → 能直接填进输入框的模板。
/// 合并行（help / ?）只取第一种写法；占位符（前面带空格的 <表达式> /
/// [位数] / [变量]）只留命令名并补一个空格；函数调用里的 `[` 紧跟函数名，
/// 不是占位符，整条保留。
String consoleHelpTemplate(String syntax) {
  final first = syntax.split(' / ').first;
  final m = RegExp(r'\s[<\[]').firstMatch(first);
  final head = m == null ? first : first.substring(0, m.start);
  return '$head ';
}

/// help / ? 的结构化帮助内容。命令名 / 用法 / 说明全部来自 kConsoleCommands。
final List<ConsoleHelpSection> kConsoleHelpSections = <ConsoleHelpSection>[
  const ConsoleHelpSection(
    title: '输入',
    items: <ConsoleHelpItem>[
      ConsoleHelpCommand('Integrate[x^2, x]', '积分示例'),
      ConsoleHelpCommand('Solve[x^2-1==0, x]', '解方程示例'),
      ConsoleHelpCommand('a = 42', '赋值示例'),
      ConsoleHelpCommand('%', '上一次求值的结果'),
      ConsoleHelpCommand('↑ / ↓', '翻看输入历史', hint: true),
    ],
  ),
  ConsoleHelpSection(
    title: '命令',
    items: <ConsoleHelpItem>[
      for (final c in kConsoleCommands)
        if (kConsoleCoreCommandNames.contains(c.name))
          ConsoleHelpCommand(c.usage, c.desc),
    ],
  ),
  ConsoleHelpSection(
    title: '图形与工具',
    items: <ConsoleHelpItem>[
      for (final c in kConsoleCommands)
        if (!kConsoleCoreCommandNames.contains(c.name))
          ConsoleHelpCommand(c.usage, c.desc),
    ],
  ),
  const ConsoleHelpSection(
    title: '提示',
    items: <ConsoleHelpItem>[
      ConsoleHelpNote('长按结果可复制'),
      ConsoleHelpNote('命令全小写，大写的是 Symja 函数'),
      ConsoleHelpNote('变量和历史自动保存，重启恢复'),
    ],
  ),
];

// ------------------------------------------------------------------ 命令语义

/// 控制台命令对应的动作类型。Widget 按它执行副作用，核心只决定「做什么」。
enum ConsoleOp {
  help,
  clearHistory,
  clearVariable,
  reset,
  history,
  vars,
  openMcp,
  openSettings,
  plot,
  n,
}

/// 一次控制台命令的纯解析结果。
class ConsoleCommandPlan {
  const ConsoleCommandPlan({
    required this.command,
    required this.op,
    required this.input,
    required this.token,
    required this.args,
    this.varName,
    this.expr,
    this.digits,
    this.evalExpr,
    this.text,
    this.error,
  });

  /// 规范命令名（别名已归一，如 `?` → help、`cls` → clear）。
  final ConsoleCommand command;
  final ConsoleOp op;

  /// 去掉首尾空白后的整行输入。
  final String input;

  /// 原始首个 token（用于区分 `cls` 与 `clear`）。
  final String token;
  final List<String> args;

  /// clear 要删除的变量名。
  final String? varName;

  /// plot / N 的表达式部分。
  final String? expr;

  /// N 的位数参数（默认 30）。
  final String? digits;

  /// 需要送进 Symja 求值的完整表达式（`N[expr, digits]`）。
  final String? evalExpr;

  /// 立即写入历史的成功输出（help / history / clear / reset / vars / plot 提示）。
  final String? text;

  /// 立即写入历史的错误文案（用法错误）。
  final String? error;
}

/// 历史列表格式：无输入时 `(无)`，否则 `[1] xxx` 每行一条。
String consoleHistoryListing(List<String> typed) {
  if (typed.isEmpty) return '(无)';
  return [
    for (var i = 0; i < typed.length; i++) '[${i + 1}] ${typed[i]}',
  ].join('\n');
}

/// 变量列表格式：无变量时 `(无变量)`，否则 `name = value` 每行一条。
String consoleVarsListing(Iterable<({String name, String value})> vars) {
  final list = vars.toList(growable: false);
  if (list.isEmpty) return '(无变量)';
  return list.map((v) => '${v.name} = ${v.value}').join('\n');
}

/// 解析 `plot` 命令的表达式部分（命令词之后）。
/// 返回 null 表示写法合法；否则返回错误文案。
String? consolePlotError(String input, String commandName) {
  final expr = input.trim().substring(commandName.length).trim();
  if (expr.isEmpty) return '用法：plot <表达式>';
  return null;
}

/// 解析 `N` 命令的参数（参数是已去掉命令词的部分）。返回 null 表示正常。
/// 异常文案与 console_page.dart 一致。
({String? error, String? evalExpr}) consoleNPlan(List<String> args) {
  if (args.isEmpty) {
    return (error: '用法：N <表达式> [位数]', evalExpr: null);
  }
  final (:expr, :digits) = parseNArgs(args);
  return (error: null, evalExpr: 'N[$expr, $digits]');
}

/// 解析一行控制台输入；不是命令时返回 null。
///
/// [typed] 是提交过的原始输入（history 命令用），[vars] 是当前变量表（vars 命令用）。
ConsoleCommandPlan? planConsoleCommand(
  String rawInput, {
  List<String> typed = const <String>[],
  List<({String name, String value})> vars = const <({String name, String value})>[],
}) {
  final input = rawInput.trim();
  if (input.isEmpty) return null;
  final parts = input.split(RegExp(r'\s+'));
  final token = parts.first;
  // 先查清单确认是不是命令（含 ? / cls 两个别名），再按规范名分派。
  final cmd = consoleCommandFor(token);
  if (cmd == null) return null;

  ConsoleCommandPlan plan({
    required ConsoleOp op,
    String? varName,
    String? expr,
    String? digits,
    String? evalExpr,
    String? text,
    String? error,
  }) => ConsoleCommandPlan(
    command: cmd,
    op: op,
    input: input,
    token: token,
    args: parts.sublist(1),
    varName: varName,
    expr: expr,
    digits: digits,
    evalExpr: evalExpr,
    text: text,
    error: error,
  );

  switch (cmd.name) {
    case 'help':
      // 照旧记一条进历史，方便滚动回看；帮助正文由 kConsoleHelpSections 渲染。
      return plan(op: ConsoleOp.help, text: '帮助');

    case 'clear':
      // cls 是 clear 的无参简写：旧代码里 `cls foo` 也是清空历史、忽略 foo。
      // 必须按原始 token 区分，不能把 cls 当 clear 去删变量。
      if (token == 'cls' || parts.length == 1) {
        return plan(op: ConsoleOp.clearHistory);
      }
      final name = parts[1];
      return plan(
        op: ConsoleOp.clearVariable,
        varName: name,
        text: '已清除 $name',
      );

    case 'reset':
      return plan(op: ConsoleOp.reset, text: '已清空全部变量与历史');

    case 'history':
      return plan(op: ConsoleOp.history, text: consoleHistoryListing(typed));

    case 'vars':
      return plan(op: ConsoleOp.vars, text: consoleVarsListing(vars));

    case 'mcp':
      return plan(op: ConsoleOp.openMcp);

    case 'settings':
      return plan(op: ConsoleOp.openSettings);

    case 'plot':
      final expr = input.substring(cmd.name.length).trim();
      if (expr.isEmpty) {
        return plan(op: ConsoleOp.plot, error: '用法：plot <表达式>');
      }
      return plan(
        op: ConsoleOp.plot,
        expr: expr,
        text: '$expr  （x ∈ [-6.3, 6.3]，240 个采样点）',
      );

    case 'N':
      if (parts.length < 2) {
        return plan(op: ConsoleOp.n, error: '用法：N <表达式> [位数]');
      }
      // 末尾那个 token 只有是纯数字、且去掉它之后表达式还完整，才当位数；
      // 否则整行都是表达式（`N Sin[1] + 2` 不能被截成 `N[Sin[1] +, 2]`）。
      final (:expr, :digits) = parseNArgs(parts.sublist(1));
      return plan(
        op: ConsoleOp.n,
        expr: expr,
        digits: digits,
        evalExpr: 'N[$expr, $digits]',
      );
  }
  return null;
}
