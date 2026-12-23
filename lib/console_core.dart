/// 控制台的 flutter-free 核心（批次 60：Giac 命令表与函数补全）。
library;

import 'console_commands.dart';
import 'symja_functions.dart';

const int kConsoleMaxSuggestions = 6;

const Set<String> kConsoleCoreCommandNames = <String>{
  'help', 'clear', 'vars', 'reset', 'del', 'approx', 'history',
};

class ConsoleSuggestion {
  const ConsoleSuggestion({
    required this.name,
    required this.desc,
    required this.template,
    required this.cursorOffset,
    this.aliases = const <String>[],
    this.ignoreCase = false,
  });

  factory ConsoleSuggestion.fromCommand(ConsoleCommand c) {
    return ConsoleSuggestion(
      name: c.name,
      desc: c.desc,
      template: c.template,
      cursorOffset: c.template.length,
      aliases: c.aliases,
    );
  }

  factory ConsoleSuggestion.fromFunction(String name) {
    final template = '$name()';
    return ConsoleSuggestion(
      name: name,
      desc: kSymjaFunctionHelp[name] ?? 'Giac 函数',
      template: template,
      cursorOffset: name.length + 1,
      ignoreCase: true,
    );
  }

  final String name;
  final String desc;
  final String template;
  final int cursorOffset;
  final List<String> aliases;
  final bool ignoreCase;

  bool matchesExactly(String query) {
    final lower = query.toLowerCase();
    bool same(String s) => ignoreCase ? s.toLowerCase() == lower : s == query;
    return same(name) || aliases.any(same);
  }
}

final RegExp _ws = RegExp(r'\s');

int _lastWhitespaceIndex(String s) {
  for (var i = s.length - 1; i >= 0; i--) {
    if (_ws.hasMatch(s[i])) return i;
  }
  return -1;
}

int _firstWhitespaceIndex(String s) {
  for (var i = 0; i < s.length; i++) {
    if (_ws.hasMatch(s[i])) return i;
  }
  return -1;
}

String consoleQueryToken(String text, int cursor) {
  var c = cursor;
  if (c < 0 || c > text.length) c = text.length;
  final before = text.substring(0, c);
  final start = _lastWhitespaceIndex(before) + 1;
  if (text.substring(0, start).trim().isNotEmpty) return '';
  final rest = text.substring(c);
  final ws = _firstWhitespaceIndex(rest);
  final end = ws < 0 ? text.length : c + ws;
  return text.substring(start, end);
}

List<ConsoleSuggestion> consoleSuggestionsFor(String text, int cursor) {
  final query = consoleQueryToken(text, cursor);
  if (query.trim().isEmpty) return const <ConsoleSuggestion>[];

  final commands = <ConsoleCommand>[];
  void addCommand(ConsoleCommand c) {
    if (!commands.contains(c)) commands.add(c);
  }

  for (final c in kConsoleCommands) {
    if (c.name.startsWith(query) || c.aliases.any((a) => a.startsWith(query))) {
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
    if (items.length == 1 && items.first.matchesExactly(query)) {
      return const <ConsoleSuggestion>[];
    }
    return items.take(kConsoleMaxSuggestions).toList();
  }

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

({String text, int cursor}) applyConsoleSuggestion(
  String text,
  int cursor,
  ConsoleSuggestion s,
) {
  var c = cursor;
  if (c < 0 || c > text.length) c = text.length;
  final before = text.substring(0, c);
  final start = _lastWhitespaceIndex(before) + 1;
  final rest = text.substring(c);
  final ws = _firstWhitespaceIndex(rest);
  final end = ws < 0 ? text.length : c + ws;
  final next = text.substring(0, start) + s.template + text.substring(end);
  return (text: next, cursor: start + s.cursorOffset);
}

sealed class ConsoleHelpItem {
  const ConsoleHelpItem();
}

class ConsoleHelpCommand extends ConsoleHelpItem {
  const ConsoleHelpCommand(this.syntax, this.desc, {this.hint = false});
  final String syntax;
  final String desc;
  final bool hint;
}

class ConsoleHelpNote extends ConsoleHelpItem {
  const ConsoleHelpNote(this.text);
  final String text;
}

class ConsoleHelpSection {
  const ConsoleHelpSection({required this.title, required this.items});
  final String title;
  final List<ConsoleHelpItem> items;
}

String consoleHelpTemplate(String syntax) {
  final first = syntax.split(' / ').first;
  final m = RegExp(r'[\s 　][<\[]').firstMatch(first);
  final head = m == null ? first : first.substring(0, m.start);
  return '$head ';
}

final List<ConsoleHelpSection> kConsoleHelpSections = <ConsoleHelpSection>[
  const ConsoleHelpSection(
    title: '输入（Giac 语法，函数调用用圆括号）',
    items: <ConsoleHelpItem>[
      ConsoleHelpCommand('integrate(x^2, x)', '积分示例'),
      ConsoleHelpCommand('solve(x^2-1, x)', '解方程示例'),
      ConsoleHelpCommand('sin(x)', '三角函数示例'),
      ConsoleHelpCommand('a := 42  或  a = 42', '赋值示例'),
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
      ConsoleHelpNote('命令全小写；函数名也用小写：sin / cos / log / integrate / solve'),
      ConsoleHelpNote('变量和历史自动保存，重启恢复'),
    ],
  ),
];

enum ConsoleOp {
  help,
  clearHistory,
  clearVariable,
  reset,
  history,
  vars,
  approx,
  openSettings,
  plot,
}

class ConsoleCommandPlan {
  const ConsoleCommandPlan({
    required this.command,
    required this.op,
    required this.input,
    required this.token,
    required this.args,
    this.varName,
    this.expr,
    this.text,
    this.error,
  });

  final ConsoleCommand command;
  final ConsoleOp op;
  final String input;
  final String token;
  final List<String> args;
  final String? varName;
  final String? expr;
  final String? text;
  final String? error;
}

String consoleHistoryListing(List<String> typed) {
  if (typed.isEmpty) return '(无)';
  return [
    for (var i = 0; i < typed.length; i++) '[${i + 1}] ${typed[i]}',
  ].join('\n');
}

String consoleVarsListing(Iterable<({String name, String value})> vars) {
  final list = vars.toList(growable: false);
  if (list.isEmpty) return '(无变量)';
  return list.map((v) => '${v.name} = ${v.value}').join('\n');
}

final RegExp _varName = RegExp(r'^[A-Za-z_][A-Za-z0-9_]*$');

ConsoleCommandPlan? planConsoleCommand(
  String rawInput, {
  List<String> typed = const <String>[],
  List<({String name, String value})> vars = const <({String name, String value})>[],
}) {
  final input = rawInput.trim();
  if (input.isEmpty) return null;
  final parts = input.split(RegExp(r'\s+'));
  final token = parts.first;
  final cmd = consoleCommandFor(token);
  if (cmd == null) return null;
  final args = parts.sublist(1);

  ConsoleCommandPlan plan({
    required ConsoleOp op,
    String? varName,
    String? expr,
    String? text,
    String? error,
  }) => ConsoleCommandPlan(
    command: cmd,
    op: op,
    input: input,
    token: token,
    args: args,
    varName: varName,
    expr: expr,
    text: text,
    error: error,
  );

  switch (cmd.name) {
    case 'help':
      return plan(op: ConsoleOp.help, text: '帮助');
    case 'clear':
      return plan(op: ConsoleOp.clearHistory);
    case 'reset':
      return plan(op: ConsoleOp.reset, text: '已清空全部变量与历史');
    case 'history':
      return plan(op: ConsoleOp.history, text: consoleHistoryListing(typed));
    case 'vars':
      return plan(op: ConsoleOp.vars, text: consoleVarsListing(vars));
    case 'del':
      final name = args.isEmpty ? null : args.first;
      if (name == null || !_varName.hasMatch(name)) {
        return plan(op: ConsoleOp.clearVariable, error: '用法：del <变量名>');
      }
      return plan(
        op: ConsoleOp.clearVariable,
        varName: name,
        text: '已删除 $name',
      );
    case 'approx':
      final mode = args.isEmpty ? null : args.first.toLowerCase();
      if (mode == 'on' || mode == 'off') {
        return plan(
          op: ConsoleOp.approx,
          expr: mode,
          text: mode == 'on' ? '近似模式：开' : '近似模式：关',
        );
      }
      return plan(op: ConsoleOp.approx, error: '用法：approx on|off');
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
  }
  return null;
}

// ------------------------------------------------------------------ 函数头大小写纠正

final Set<String> _commandWords = <String>{
  for (final c in kConsoleCommands) c.name,
  for (final c in kConsoleCommands) ...c.aliases,
};

final RegExp _assignment = RegExp(r'(?<![=!]):?=(?!=)');
final RegExp _funcHead = RegExp(r'(?<![A-Za-z0-9_])([A-Za-z][A-Za-z0-9_]*)(?=\s*[\[(])');

(String, String?) normalizeFunctionCase(
  String input, {
  List<String> known = kSymjaFunctions,
}) {
  if (input.trim().isEmpty) return (input, null);
  final firstWord = input.trim().split(RegExp(r'\s+')).first;
  if (_commandWords.contains(firstWord)) return (input, null);

  final assigns = _assignment.allMatches(input).toList();
  final from = assigns.isEmpty ? 0 : assigns.last.end;

  final byLower = <String, List<String>>{};
  for (final k in known) {
    byLower.putIfAbsent(k.toLowerCase(), () => <String>[]).add(k);
  }

  final sb = StringBuffer();
  var last = 0;
  var changed = false;
  for (final m in _funcHead.allMatches(input)) {
    if (m.start < from) continue;
    final head = m.group(1)!;
    if (head.length <= 1) continue;
    final hits = byLower[head.toLowerCase()];
    if (hits == null || hits.length != 1) continue;
    final right = hits.single;
    if (right == head) continue;
    sb.write(input.substring(last, m.start));
    sb.write(right);
    last = m.start + head.length;
    changed = true;
  }
  if (!changed) return (input, null);
  sb.write(input.substring(last));
  final expr = sb.toString();
  return (expr, '（已按 Giac 语法改写为 $expr）');
}
