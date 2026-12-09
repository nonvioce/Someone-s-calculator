/// 控制台命令的唯一定义处。
///
/// 以前命令名散在 `_runCommand` 的 switch 和 `_helpSections` 两处，改一处忘另一处
/// 就会「帮助里有、敲了却不认」或者反过来。现在两处都从这里取，新增命令只改这一份。
class ConsoleCommand {
  const ConsoleCommand({
    required this.name,
    required this.usage,
    required this.desc,
    required this.template,
    this.aliases = const <String>[],
  });

  /// 命令的规范名，`_runCommand` 按它分派。
  final String name;

  /// 帮助页左列展示的用法，保留占位符（如 `plot <表达式>`）。
  final String usage;

  /// 一句中文说明，帮助页与自动补全都用。
  final String desc;

  /// 点选后填进输入框的骨架。`[]` 结尾表示光标落在括号中间。
  final String template;

  /// 同一命令的其它写法（如 help 的 `?`、clear 的 `cls`）。
  final List<String> aliases;
}

const List<ConsoleCommand> kConsoleCommands = <ConsoleCommand>[
  ConsoleCommand(
    name: 'help',
    usage: 'help / ?',
    desc: '显示这份帮助',
    // 帮助本身不需要参数，补一个空格只是让用户能接着敲，不改变语义。
    template: 'help ',
    aliases: <String>['?'],
  ),
  ConsoleCommand(
    name: 'clear',
    usage: 'clear [变量] / cls',
    desc: '清空历史或删除指定变量',
    template: 'clear ',
    aliases: <String>['cls'],
  ),
  ConsoleCommand(
    name: 'reset',
    usage: 'reset',
    desc: '清空全部变量和历史，不可撤销',
    template: 'reset ',
  ),
  ConsoleCommand(
    name: 'history',
    usage: 'history',
    desc: '列出输入过的表达式',
    template: 'history ',
  ),
  ConsoleCommand(
    name: 'vars',
    usage: 'vars',
    desc: '列出当前变量',
    template: 'vars ',
  ),
  ConsoleCommand(
    name: 'plot',
    usage: 'plot <表达式>',
    desc: '绘制单变量函数，x ∈ [-6.3, 6.3]',
    template: 'plot ',
  ),
  ConsoleCommand(
    name: 'N',
    usage: 'N <表达式> [位数]',
    desc: '取近似值，第二参数可选，默认 30 位',
    // 光标停在 [] 中间：用户直接输入表达式，位数可以不管，也可以跳出去补。
    template: 'N[]',
  ),
  ConsoleCommand(
    name: 'mcp',
    usage: 'mcp',
    desc: '打开 MCP 服务器面板',
    template: 'mcp ',
  ),
  ConsoleCommand(
    name: 'settings',
    usage: 'settings',
    desc: '打开设置面板',
    template: 'settings ',
  ),
];

/// 按名字或别名查命令。**大小写敏感**，与原来 switch 的精确匹配保持一致：
/// 大写开头的是 Symja 函数，不能被当成命令吞掉。
ConsoleCommand? consoleCommandFor(String token) {
  for (final c in kConsoleCommands) {
    if (c.name == token || c.aliases.contains(token)) return c;
  }
  return null;
}

/// `N <表达式> [位数]` 的默认位数（不写位数时用）。
const String kDefaultNDigits = '30';

/// 位数只认**纯数字**（不带符号、不带小数点）—— `-5` 更像是表达式的一部分。
final RegExp _digitsToken = RegExp(r'^\d+$');

/// 表达式是不是「还没写完」。
///
/// 用来区分「末尾那个数是位数」和「末尾那个数是表达式的一部分」：
/// `N Sin[1] + 2` 去掉末尾的 `2` 剩下 `Sin[1] +`，停在运算符上，明显没写完，
/// 那个 `2` 属于表达式。
bool _looksIncomplete(String expr) {
  final t = expr.trim();
  if (t.isEmpty) return true;
  // 括号没配平同样说明没写完（如 `N {1, 2 3`）。
  var depth = 0;
  for (var i = 0; i < t.length; i++) {
    final c = t[i];
    if (c == '[' || c == '(' || c == '{') depth++;
    if (c == ']' || c == ')' || c == '}') depth--;
  }
  if (depth != 0) return true;
  // 结尾停在运算符 / 开括号上，后面那个数必然属于表达式。
  const tails = <String>{
    '+', '-', '*', '/', '^', ',', '(', '[', '{', '=', '<', '>', '!', '&', '|',
  };
  return tails.contains(t[t.length - 1]);
}

/// 解析 `N` 命令的参数部分（**已去掉**命令词本身）。
///
/// 以前是无条件把最后一个空格分隔的 token 当位数，于是 `N Sin[1] + 2` 被截成
/// `N[Sin[1] +, 2]` —— 表达式缺了一半，用户只看到一句语法错误。现在末尾那个
/// token 要同时满足两条才算位数：
///  1. 是纯数字；
///  2. 去掉它之后剩下的表达式**是完整的**（括号配平、不停在运算符上）。
/// 否则整段都算表达式，位数用默认 30。
///
/// 参数只剩一段时也不当位数：`N 5` 里的 `5` 显然是要算的表达式。
({String expr, String digits}) parseNArgs(List<String> args) {
  if (args.isEmpty) return (expr: '', digits: kDefaultNDigits);
  final last = args.last;
  if (args.length >= 2 && _digitsToken.hasMatch(last)) {
    final head = args.sublist(0, args.length - 1).join(' ');
    if (!_looksIncomplete(head)) return (expr: head, digits: last);
  }
  return (expr: args.join(' '), digits: kDefaultNDigits);
}
