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
