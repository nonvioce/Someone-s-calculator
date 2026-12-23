/// 控制台命令的唯一定义处（批次 60：Giac 语法，命令全小写）。
class ConsoleCommand {
  const ConsoleCommand({
    required this.name,
    required this.usage,
    required this.desc,
    required this.template,
    this.aliases = const <String>[],
  });

  final String name;
  final String usage;
  final String desc;
  final String template;
  final List<String> aliases;
}

const List<ConsoleCommand> kConsoleCommands = <ConsoleCommand>[
  ConsoleCommand(
    name: 'help',
    usage: 'help / ?',
    desc: '显示这份帮助',
    template: 'help ',
    aliases: <String>['?'],
  ),
  ConsoleCommand(
    name: 'clear',
    usage: 'clear / cls',
    desc: '清空控制台历史',
    template: 'clear ',
    aliases: <String>['cls'],
  ),
  ConsoleCommand(
    name: 'vars',
    usage: 'vars',
    desc: '列出当前变量',
    template: 'vars ',
  ),
  ConsoleCommand(
    name: 'reset',
    usage: 'reset',
    desc: '清空全部变量和历史，不可撤销',
    template: 'reset ',
  ),
  ConsoleCommand(
    name: 'del',
    usage: 'del <变量名>',
    desc: '删除单个变量或函数定义',
    template: 'del ',
  ),
  ConsoleCommand(
    name: 'approx',
    usage: 'approx on|off',
    desc: '切换近似（小数）显示模式',
    template: 'approx ',
  ),
  ConsoleCommand(
    name: 'history',
    usage: 'history',
    desc: '列出输入过的表达式',
    template: 'history ',
  ),
  ConsoleCommand(
    name: 'plot',
    usage: 'plot <表达式>',
    desc: '绘制单变量函数，x ∈ [-6.3, 6.3]',
    template: 'plot ',
  ),
  ConsoleCommand(
    name: 'settings',
    usage: 'settings',
    desc: '打开设置面板',
    template: 'settings ',
  ),
];

/// 按名字或别名查命令。命令全小写、大小写敏感。
ConsoleCommand? consoleCommandFor(String token) {
  for (final c in kConsoleCommands) {
    if (c.name == token || c.aliases.contains(token)) return c;
  }
  return null;
}
