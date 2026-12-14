import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_math_fork/flutter_math.dart';
import 'package:provider/provider.dart';

import 'console_commands.dart';
import 'curve_plot.dart';
import 'mcp.dart';
import 'result_viewport.dart';
import 'session_store.dart';
import 'settings.dart';
import 'symja.dart';
import 'symja_functions.dart';
import 'symja_mode.dart';
import 'theme/md3_tokens.dart';

/// 补全列表最多显示几行。老板要求不超过 6 条，多了反而挡视线。
const int _maxSuggestions = 6;

// 帮助页「命令」节的核心命令；其余命令归到「图形与工具」节。
// 这里只决定分组，命令名 / 用法 / 说明都从 kConsoleCommands 取，不再各写一份。
const Set<String> _coreCommandNames = <String>{
  'help',
  'clear',
  'reset',
  'history',
  'vars',
};

// 结构化数据：每节是「标题 + 条目」，条目分命令和纯要点两种形态。
// 不用一整块空格对齐的文本 —— 中文在等宽字体里占两个字符宽，英文占一个，
// 靠空格凑出来的列在手机上必然错位；列宽交给 Row + SizedBox 去保证。
//
// 用 final 而不是 const：下面用 for + if 从 kConsoleCommands 生成命令条目，
// 保证帮助页与 _runCommand 共用同一份命令清单。
final List<_HelpSection> _helpSections = [
  _HelpSection(
    title: '输入',
    items: [
      _HelpCommand('Integrate[x^2, x]', '积分示例'),
      _HelpCommand('Solve[x^2-1==0, x]', '解方程示例'),
      _HelpCommand('a = 42', '赋值示例'),
      _HelpCommand('%', '上一次求值的结果'),
      // 符号键只是操作提示，点了会往输入框塞「↑ / ↓ 」，故不可点。
      _HelpCommand('↑ / ↓', '翻看输入历史', hint: true),
    ],
  ),
  _HelpSection(
    title: '命令',
    items: [
      // 命令条目全部来自 kConsoleCommands：help/clear/... 的用法与说明
      // 只有一处定义，改命令时不会漏掉帮助页。
      for (final c in kConsoleCommands)
        if (_coreCommandNames.contains(c.name)) _HelpCommand(c.usage, c.desc),
    ],
  ),
  _HelpSection(
    title: '图形与工具',
    items: [
      // plot / N / mcp / settings 同样出自 kConsoleCommands，按列表顺序排。
      for (final c in kConsoleCommands)
        if (!_coreCommandNames.contains(c.name)) _HelpCommand(c.usage, c.desc),
    ],
  ),
  _HelpSection(
    title: '提示',
    items: [
      // 这一节是纯要点：左列塞「复制/小写/保存」这类词既不是语法也不能点，
      // 读起来重复又别扭，统一降级成带 · 的缩进说明文字。
      _HelpNote('长按结果可复制'),
      _HelpNote('命令全小写，大写的是 Symja 函数'),
      _HelpNote('变量和历史自动保存，重启恢复'),
    ],
  ),
];

class ConsolePage extends StatefulWidget {
  const ConsolePage({super.key});

  @override
  State<ConsolePage> createState() => _ConsolePageState();
}

class _ConsolePageState extends State<ConsolePage> {
  final _ctrl = TextEditingController();
  final _focus = FocusNode();
  final _scroll = ScrollController();
  final _store = SessionStore();

  /// 提交过的原始输入（含命令），供上下翻。
  final List<String> _typed = [];
  int _recall = -1;

  /// 当前该显示的补全建议。由输入框内容实时算出来，空列表即不显示。
  List<_Suggestion> _suggestions = const <_Suggestion>[];

  @override
  void initState() {
    super.initState();
    // 输入内容或光标一动就重算建议：用户打字、模板回填、历史回翻都要覆盖到，
    // 所以挂在 controller 上，而不是只写 TextField.onChanged。
    _ctrl.addListener(_refreshSuggestions);
    WidgetsBinding.instance.addPostFrameCallback((_) => _bootstrap());
  }

  @override
  void dispose() {
    _ctrl.removeListener(_refreshSuggestions);
    _ctrl.dispose();
    _focus.dispose();
    _scroll.dispose();
    super.dispose();
  }

  /// 重新计算补全建议。只取光标所在的词（最后一个空格之后）当查询词 ——
  /// 输入 `plot si` 时应当补 `si` 对应的函数，而不是把 `plot` 再补一遍。
  void _refreshSuggestions() {
    if (!mounted) return;
    final next = _computeSuggestions(_ctrl.value);
    setState(() => _suggestions = next);
  }

  List<_Suggestion> _computeSuggestions(TextEditingValue value) {
    final query = _queryToken(value);
    if (query.trim().isEmpty) return const <_Suggestion>[];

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
      final items = commands.map(_Suggestion.fromCommand).toList();
      // 完整敲出一个唯一命令（如 `vars`）就不再挡视线；还有别的候选时继续显示，
      // 方便用户在 clear / cls 这类相近写法之间挑。
      if (items.length == 1 && items.first.matchesExactly(query)) {
        return const <_Suggestion>[];
      }
      return items.take(_maxSuggestions).toList();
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

    final items = functions.map(_Suggestion.fromFunction).toList();
    if (items.length == 1 && items.first.matchesExactly(query)) {
      return const <_Suggestion>[];
    }
    return items.take(_maxSuggestions).toList();
  }

  /// 光标所在的词：光标前最后一个空格之后、光标后第一个空格之前。
  /// 按需求只补**第一个 token** —— 前面已经有命令/表达式时直接返回空，
  /// 免得在 `plot x` 的参数位置弹出一堆函数建议。
  String _queryToken(TextEditingValue value) {
    final text = value.text;
    var cursor = value.selection.baseOffset;
    if (cursor < 0 || cursor > text.length) cursor = text.length;

    final before = text.substring(0, cursor);
    final start = before.lastIndexOf(RegExp(r'\s')) + 1;
    // start 之前除了空白还有内容，说明已经在第二个 token 上，不补全。
    if (text.substring(0, start).trim().isNotEmpty) return '';

    final rest = text.substring(cursor);
    final ws = RegExp(r'\s').firstMatch(rest);
    final end = ws == null ? text.length : cursor + ws.start;

    return text.substring(start, end);
  }

  // ------------------------------------------------------------------ 启动恢复

  Future<void> _bootstrap() async {
    if (!mounted) return;
    final session = context.read<SymjaSession>();
    final data = await _store.load();
    if (data != null) {
      final defs = ((data['defs'] as List?) ?? const [])
          .map((e) => '$e')
          .toList();
      final r = await session.importSession(defs);

      final hist = (data['history'] as List?) ?? const [];
      session.restoreHistory(
        hist.map((h) {
          final m = h as Map;
          return (
            input: '${m['input']}',
            text: '${m['text']}',
            ms: (m['ms'] as num?)?.toInt() ?? 0,
          );
        }),
      );

      if (defs.isNotEmpty && mounted) {
        session.addLocal(
          '（会话恢复）',
          text:
              '恢复了 ${r.applied} 个定义'
              '${r.failed.isEmpty ? '' : '，${r.failed.length} 个失败'}',
        );
      }
    }
    await session.refreshVariables();
    if (mounted) _scrollToEnd();
  }

  // ------------------------------------------------------------------ 持久化

  /// 注意：session 由调用方传进来，不在这里 context.read ——
  /// 本方法会在 await 之后被调用，那时页面可能已经销毁。
  Future<void> _persist(SymjaSession session) async {
    final defs = await session.exportSession();
    await _store.save(<String, dynamic>{
      'defs': defs,
      'history': session.history
          .where((e) => e.result != null)
          .map(
            (e) => <String, dynamic>{
              'input': e.input,
              'text': e.result!.text,
              'ms': e.result!.elapsedMs,
            },
          )
          .toList(),
    });
  }

  // ------------------------------------------------------------------ 输入

  void _recallPrev() {
    if (_typed.isEmpty) return;
    setState(() {
      _recall = _recall < 0
          ? _typed.length - 1
          : (_recall - 1).clamp(0, _typed.length - 1);
      _ctrl.text = _typed[_recall];
      _ctrl.selection = TextSelection.collapsed(offset: _ctrl.text.length);
    });
  }

  void _recallNext() {
    if (_recall < 0) return;
    setState(() {
      _recall++;
      if (_recall >= _typed.length) {
        _recall = -1;
        _ctrl.text = '';
      } else {
        _ctrl.text = _typed[_recall];
        _ctrl.selection = TextSelection.collapsed(offset: _ctrl.text.length);
      }
    });
  }

  /// 帮助条目被点击：把模板填进输入框，光标留在末尾方便接着输入。
  /// 控制器和焦点都属于页面，所以只通过回调下发，不往 widget 里传 context。
  void _pick(String template) {
    _ctrl.text = template;
    _ctrl.selection = TextSelection.collapsed(offset: _ctrl.text.length);
    _focus.requestFocus();
  }

  /// 点补全建议：只替换光标所在的词，前面已输入的内容（如 `plot `）保留下来；
  /// 模板以 `[]` 结尾时把光标停在括号中间，否则停在末尾。
  void _pickSuggestion(_Suggestion s) {
    final text = _ctrl.text;
    var cursor = _ctrl.selection.baseOffset;
    if (cursor < 0 || cursor > text.length) cursor = text.length;

    final before = text.substring(0, cursor);
    final start = before.lastIndexOf(RegExp(r'\s')) + 1;
    final rest = text.substring(cursor);
    final ws = RegExp(r'\s').firstMatch(rest);
    final end = ws == null ? text.length : cursor + ws.start;

    final next = text.substring(0, start) + s.template + text.substring(end);
    final offset = start + s.cursorOffset;

    _ctrl.value = TextEditingValue(
      text: next,
      selection: TextSelection.collapsed(offset: offset),
    );
    // 回填后 _refreshSuggestions 会把列表收起（查询词已与模板不再匹配）；
    // 焦点留在输入框，用户可以接着打字。
    _focus.requestFocus();
  }

  Future<void> _submit(String raw) async {
    final input = raw.trim();
    if (input.isEmpty) return;
    final session = context.read<SymjaSession>();

    _typed.add(input);
    _recall = -1;
    _ctrl.clear();

    final handled = await _runCommand(input, session);
    if (!handled) {
      // Symja 大小写敏感，`expand[...]` 里的 `expand` 是未知符号、会被原样吐回，
      // 用户只会看到「这个函数没用」。所以在交给内核之前把函数头的大小写纠正掉，
      // 并把改写明明白白写在结果下面 —— 悄悄改会让人以为自己敲错了。
      final (expr, note) = normalizeFunctionCase(input);
      try {
        await session.evaluate(expr);
      } on SymjaException {
        // 失败已记进 session.history，不需要额外处理
      }
      if (note != null) session.addLocal(input, text: note);
      await session.refreshVariables();
    }
    await _persist(session);
    _scrollToEnd();
  }

  /// 返回 true 表示是控制台命令、已经处理掉了。
  Future<bool> _runCommand(String input, SymjaSession s) async {
    final parts = input.split(RegExp(r'\s+'));
    final token = parts.first;
    // 先查清单确认是不是命令（含 ? / cls 两个别名），再按规范名分派。
    // 命令名从此只有 kConsoleCommands 一处定义，不会再和帮助页漂移。
    final cmd = consoleCommandFor(token);
    if (cmd == null) return false;

    switch (cmd.name) {
      case 'help':
        // 照旧记一条进历史，方便滚动回看。真正的正文由 _helpSections 渲染，
        // 这里只存一个标记；重启恢复后 input 仍是 help/?，视图照样能点。
        s.addLocal(input, text: '帮助');
        return true;

      case 'clear':
        // cls 是 clear 的无参简写：旧代码里 `cls foo` 也是清空历史、忽略 foo。
        // 这里必须按原始 token 区分，不能把 cls 当 clear 去删变量。
        if (token == 'cls' || parts.length == 1) {
          s.clearHistory();
        } else {
          await s.clearVariable(parts[1]);
          s.addLocal(input, text: '已清除 ${parts[1]}');
        }
        return true;

      case 'reset':
        await s.clearAll();
        _typed.clear();
        await _persist(s);
        s.addLocal(input, text: '已清空全部变量与历史');
        return true;

      case 'history':
        s.addLocal(
          input,
          text: _typed.isEmpty
              ? '(无)'
              : [
                  for (var i = 0; i < _typed.length; i++)
                    '[${i + 1}] ${_typed[i]}',
                ].join('\n'),
        );
        return true;

      case 'vars':
        await s.refreshVariables();
        s.addLocal(
          input,
          text: s.variables.isEmpty
              ? '(无变量)'
              : s.variables.map((v) => '${v.name} = ${v.value}').join('\n'),
        );
        return true;

      case 'mcp':
        if (mounted) await showMcpPanel(context);
        return true;

      case 'settings':
        if (mounted) await showSettingsPanel(context);
        return true;

      case 'plot':
        final expr = input.substring(cmd.name.length).trim();
        if (expr.isEmpty) {
          s.addLocal(input, error: '用法：plot <表达式>');
          return true;
        }
        final ok = await _plot(s, expr);
        if (ok) {
          s.addLocal(input, text: '$expr  （x ∈ [-6.3, 6.3]，240 个采样点）');
        }
        return true;

      case 'N':
        if (parts.length < 2) {
          s.addLocal(input, error: '用法：N <表达式> [位数]');
          return true;
        }
        // 末尾那个 token 只有是纯数字、且去掉它之后表达式还完整，才当位数；
        // 否则整行都是表达式（`N Sin[1] + 2` 不能被截成 `N[Sin[1] +, 2]`）。
        final (:expr, :digits) = parseNArgs(parts.sublist(1));
        try {
          await s.evaluate('N[$expr, $digits]');
        } on SymjaException {
          // 同上
        }
        await s.refreshVariables();
        return true;
    }
    return false;
  }

  Future<bool> _plot(SymjaSession session, String expr) async {
    try {
      final s = await session.sample(expr, from: -6.3, to: 6.3, count: 240);
      if (!mounted) return false;
      final plot = CurveSeries(
        label: expr,
        // 曲线统一走图表调色板（E-Ink 下是黑色，普通模式是 primary）。
        color: Md3ChartPalette.of(context).colorAt(0),
        points: [
          for (var i = 0; i < s.ys.length; i++) Offset(s.xAt(i), s.ys[i]),
        ],
      );
      await showDialog<void>(
        context: context,
        builder: (_) => AlertDialog(
          title: Text('$expr   （${s.ys.length} 点，${s.elapsedMs} ms）'),
          content: SizedBox(
            width: 360,
            height: 420,
            child: CurvePlot(series: [plot]),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('关闭'),
            ),
          ],
        ),
      );
      return true;
    } on SymjaException catch (e) {
      session.addLocal('plot $expr', error: '$e');
      return false;
    }
  }

  void _scrollToEnd() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scroll.hasClients) return;
      _scroll.jumpTo(_scroll.position.maxScrollExtent);
    });
  }

  // ------------------------------------------------------------------ UI

  @override
  Widget build(BuildContext context) {
    final session = context.watch<SymjaSession>();
    final entries = session.history;

    return Scaffold(
      appBar: AppBar(
        // 不显示标题 —— 这是从计算器推入的路由，顶栏只放返回键和几个操作。
        // 应用名在启动器和最近任务里都看得到，这里没必要占一行。
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          tooltip: '返回计算器',
          onPressed: () => Navigator.maybePop(context),
        ),
        actions: [
          IconButton(
            tooltip: '变量',
            icon: Badge(
              isLabelVisible: session.variables.isNotEmpty,
              label: Text('${session.variables.length}'),
              child: const Icon(Icons.functions),
            ),
            onPressed: () => _submit('vars'),
          ),
          IconButton(
            tooltip: '帮助',
            icon: const Icon(Icons.help_outline),
            onPressed: () => _submit('help'),
          ),
          IconButton(
            tooltip: '清空历史',
            icon: const Icon(Icons.cleaning_services_outlined),
            onPressed: () => _submit('cls'),
          ),
        ],
      ),
      body: Column(
        children: [
          Expanded(
            child: entries.isEmpty
                ? const Center(child: Text('输入表达式开始，或输入 help'))
                : ListView.builder(
                    controller: _scroll,
                    padding: const EdgeInsets.fromLTRB(
                      Md3Space.space150,
                      Md3Space.space150,
                      Md3Space.space150,
                      Md3Space.space50,
                    ),
                    itemCount: entries.length,
                    itemBuilder: (_, i) => _EntryTile(
                      index: i + 1,
                      entry: entries[i],
                      onPick: _pick,
                    ),
                  ),
          ),
          // 建议列表夹在历史区和输入栏之间。Expanded 在上面吃掉剩余高度，
          // 所以列表出现 / 收起只会改变历史区高度，输入栏始终贴底、不会跳动。
          if (_suggestions.isNotEmpty) _suggestionList(),
          SafeArea(top: false, child: _inputBar(session)),
        ],
      ),
    );
  }

  /// 输入框上方的补全列表，最多 _maxSuggestions 行，整体高度上限按 6 行算。
  Widget _suggestionList() {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Container(
      key: const ValueKey('console-suggestions'),
      constraints: BoxConstraints(
        maxHeight: _maxSuggestions * Md3Space.space600,
      ),
      decoration: BoxDecoration(
        border: Border(top: BorderSide(color: theme.dividerColor)),
      ),
      // 用 Material 包一层，InkWell 的点击水波纹才有地方画。
      child: Material(
        color: scheme.surfaceContainerHigh,
        child: ListView(
          shrinkWrap: true,
          padding: EdgeInsets.zero,
          children: [
            for (final s in _suggestions)
              InkWell(
                key: ValueKey('console-suggestion-${s.name}'),
                onTap: () => _pickSuggestion(s),
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: Md3Space.space150,
                    vertical: Md3Space.space125,
                  ),
                  child: Row(
                    children: [
                      SizedBox(
                        // 给名字固定一列，说明才能对齐；超长函数名用省略号。
                        width: 150,
                        child: Text(
                          s.name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: Md3TypeScale.bodyMedium.copyWith(
                            fontFamily: 'monospace',
                            color: scheme.primary,
                          ),
                        ),
                      ),
                      const SizedBox(width: Md3Space.space125),
                      Expanded(
                        child: Text(
                          s.desc,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: Md3TypeScale.bodySmall.copyWith(
                            color: scheme.onSurfaceVariant,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _inputBar(SymjaSession session) {
    return Container(
      decoration: BoxDecoration(
        border: Border(top: BorderSide(color: Theme.of(context).dividerColor)),
      ),
      padding: const EdgeInsets.fromLTRB(
        Md3Space.space100,
        Md3Space.space75,
        Md3Space.space100,
        Md3Space.space75,
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              _tinyBtn(Icons.keyboard_arrow_up, '上一条', _recallPrev),
              _tinyBtn(Icons.keyboard_arrow_down, '下一条', _recallNext),
            ],
          ),
          const SizedBox(width: Md3Space.space50),
          Text(
            '[${session.history.length + 1}]:',
            style: Md3TypeScale.bodyMedium.copyWith(fontFamily: 'monospace'),
          ),
          const SizedBox(width: Md3Space.space75),
          Expanded(
            // 用 Focus 捕获方向键做历史回翻。输入框是单行的，
            // 上下键不会被光标移动占用，所以能冒泡到这里。
            child: Focus(
              onKeyEvent: (_, e) {
                if (e is! KeyDownEvent) return KeyEventResult.ignored;
                if (e.logicalKey == LogicalKeyboardKey.arrowUp) {
                  _recallPrev();
                  return KeyEventResult.handled;
                }
                if (e.logicalKey == LogicalKeyboardKey.arrowDown) {
                  _recallNext();
                  return KeyEventResult.handled;
                }
                return KeyEventResult.ignored;
              },
              child: TextField(
                controller: _ctrl,
                focusNode: _focus,
                style: Md3TypeScale.bodyLarge.copyWith(
                  fontFamily: 'monospace',
                ),
                decoration: const InputDecoration(
                  isDense: true,
                  border: InputBorder.none,
                  hintText: '输入表达式或 help',
                ),
                onSubmitted: _submit,
              ),
            ),
          ),
          if (session.busy)
            IconButton(
              tooltip: '取消',
              icon: const Icon(Icons.stop_circle_outlined),
              onPressed: session.cancel,
            )
          else
            IconButton(
              tooltip: '求值',
              icon: const Icon(Icons.send),
              onPressed: () => _submit(_ctrl.text),
            ),
        ],
      ),
    );
  }

  Widget _tinyBtn(IconData icon, String tip, VoidCallback onTap) => InkWell(
    onTap: onTap,
    child: Tooltip(message: tip, child: Icon(icon, size: 18)),
  );
}

/// 一条补全候选。命令和函数统一成这个形状，列表渲染只认这几个字段。
class _Suggestion {
  const _Suggestion({
    required this.name,
    required this.desc,
    required this.template,
    required this.cursorOffset,
    this.aliases = const <String>[],
    this.ignoreCase = false,
  });

  /// 命令候选：模板直接取清单里的，别名用于「已完整输入就不显示」的判断。
  factory _Suggestion.fromCommand(ConsoleCommand c) {
    return _Suggestion(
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
  factory _Suggestion.fromFunction(String name) {
    final template = '$name[]';
    return _Suggestion(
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

/// 帮助条目只有两种形态，用 sealed class 而不是 dynamic：
/// 字段都有固定类型，_HelpView 里判一次 is 就能安全地分别渲染。
sealed class _HelpItem {
  const _HelpItem();
}

/// 可点的命令/示例：左列语法（monospace），右列说明。
class _HelpCommand extends _HelpItem {
  const _HelpCommand(this.syntax, this.desc, {this.hint = false});

  final String syntax;
  final String desc;

  /// 符号键提示（如 ↑ / ↓）不是命令，没有可填进输入框的模板，
  /// 点它只会把符号塞进输入框，故标记后不接 onTap。
  final bool hint;
}

/// 纯要点：没有语法列，整行不可点，只占一条带 · 的缩进文字。
class _HelpNote extends _HelpItem {
  const _HelpNote(this.text);

  final String text;
}

/// 一节帮助：标题 + 若干条目，两种形态可以混排。
class _HelpSection {
  const _HelpSection({required this.title, required this.items});

  final String title;
  final List<_HelpItem> items;
}

/// help / ? 的可点击帮助视图。
///
/// 用 Row + 固定宽度的语法列 + Expanded 说明列，而不是空格对齐：
/// 等宽字体下中文占两个字符宽、英文占一个，靠空格凑出来的列在手机上
/// 必然错位；固定列宽才能让四节的说明都从同一位置起。
class _HelpView extends StatelessWidget {
  const _HelpView({required this.onPick});

  /// 点某条后由页面把模板填进输入框 —— 控件在页面手里，不往下传 context。
  final void Function(String) onPick;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    // 手写 children 而不是 Wrap：每行都要占满整宽，点击区域也要覆盖整行，
    // Wrap 会在窄屏上把说明列挤到下一行，破坏列对齐。
    final children = <Widget>[];
    for (var i = 0; i < _helpSections.length; i++) {
      final section = _helpSections[i];
      children.add(
        Padding(
          // 第一节紧贴输入行，其余节上方留 14 与上一节分开
          padding: EdgeInsets.only(
            top: i == 0 ? Md3Space.space0 : Md3Space.space175,
            bottom: Md3Space.space75,
          ),
          child: Text(
            section.title,
            style:
                theme.textTheme.labelLarge?.copyWith(color: scheme.primary) ??
                TextStyle(color: scheme.primary),
          ),
        ),
      );
      for (var j = 0; j < section.items.length; j++) {
        // 行距 4：行间留一点呼吸，又不像列表项那样占掉太多高度
        if (j > 0) children.add(const SizedBox(height: Md3Space.space50));
        children.add(_item(section.items[j], scheme));
      }
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: children,
    );
  }

  Widget _item(_HelpItem item, ColorScheme scheme) {
    if (item is _HelpCommand) {
      return _command(item.syntax, item.desc, item.hint, scheme);
    }
    // sealed class 只有两种实现，到这里必然是 _HelpNote。
    final note = item as _HelpNote;
    return _note(note.text, scheme);
  }

  Widget _command(String syntax, String desc, bool hint, ColorScheme scheme) {
    return InkWell(
      // 整行可点：手机上点左侧语法比点零散文字更容易命中；
      // 符号提示没有可填的模板，onTap 留 null —— InkWell 无 onTap 时没有波纹。
      onTap: hint ? null : () => onPick(_template(syntax)),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            // 148 + 12px 等宽：最长的 Solve[x^2-1==0, x] 是 19 字符，
            // 再窄就会折行把右列顶歪；宁可 ellipsis 截断也不换行。
            width: 148,
            child: Text(
              syntax,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Md3TypeScale.bodySmall.copyWith(
                fontFamily: 'monospace',
                color: scheme.primary,
              ),
            ),
          ),
          Expanded(
            child: Text(
              desc,
              style: Md3TypeScale.bodyMedium.copyWith(
                color: scheme.onSurfaceVariant,
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _note(String text, ColorScheme scheme) => Padding(
    // 缩进 8 与命令左列拉开一点；整行不可点，只作辅助说明。
    padding: const EdgeInsets.only(left: Md3Space.space100),
    child: Text(
      '· $text',
      style: Md3TypeScale.bodyMedium.copyWith(
        color: scheme.onSurfaceVariant,
      ),
    ),
  );

  /// 展示用的语法串 → 能直接填进输入框的模板。
  /// 合并行（help / ?）只取第一种写法；占位符（前面带空格的 <表达式> /
  /// [位数] / [变量]）只留命令名并补一个空格；函数调用里的 `[` 紧跟函数名，
  /// 不是占位符，整条保留。
  static String _template(String syntax) {
    final first = syntax.split(' / ').first;
    final m = RegExp(r'\s[<\[]').firstMatch(first);
    final head = m == null ? first : first.substring(0, m.start);
    return '$head ';
  }
}

/// 历史里的一条：`[n]: 输入` + 结果（LaTeX 渲染 + 纯文本）或错误。
class _EntryTile extends StatelessWidget {
  const _EntryTile({
    required this.index,
    required this.entry,
    required this.onPick,
  });

  final int index;
  final SymjaEntry entry;
  final void Function(String) onPick;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    // help / ? 走结构化视图；普通命令和系统消息 tex 也是 null，但 input 不匹配，
    // 所以不会误伤其它 entry。保留 [n]: help 那一行，回看时仍能定位。
    final isHelp =
        (entry.input == 'help' || entry.input == '?') &&
        entry.ok &&
        entry.result!.tex == null;
    return Padding(
      padding: const EdgeInsets.only(bottom: Md3Space.space175),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SelectableText(
            '[$index]: ${entry.input}',
            style: Md3TypeScale.bodyMedium.copyWith(
              fontFamily: 'monospace',
              color: scheme.primary,
            ),
          ),
          const SizedBox(height: Md3Space.space75),
          if (isHelp)
            _HelpView(onPick: onPick)
          else if (entry.ok)
            _ok(context, scheme)
          else
            _err(scheme),
        ],
      ),
    );
  }

  Widget _ok(BuildContext context, ColorScheme scheme) {
    final r = entry.result!;
    final plain = SelectableText(
      r.text,
      style: Md3TypeScale.bodyLarge.copyWith(fontFamily: 'monospace'),
    );
    if (r.tex == null) return plain;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        // 与控制台/主计算器共用同一个滚动视口：长结果（大矩阵、长小数）
        // 只横向滚动，不缩字号。竖向由控制台列表自己滚。
        scrollableResultLine(
          alignment: Alignment.centerLeft,
          child: Math.tex(
            r.tex!,
            mathStyle: MathStyle.display,
            textStyle: Md3TypeScale.titleLarge.copyWith(
              color: scheme.onSurface,
            ),
            // ComplexInfinity 之类的输出不是合法 LaTeX，直接退回纯文本
            onErrorFallback: (_) => plain,
          ),
        ),
        const SizedBox(height: Md3Space.space50),
        SelectableText(
          r.text,
          style: Md3TypeScale.bodySmall.copyWith(
            fontFamily: 'monospace',
            color: scheme.onSurfaceVariant,
          ),
        ),
      ],
    );
  }

  Widget _err(ColorScheme scheme) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Icon(Icons.error_outline, size: 18, color: scheme.error),
      const SizedBox(width: Md3Space.space75),
      Expanded(
        child: SelectableText(
          entry.error ?? '未知错误',
          style: Md3TypeScale.bodyMedium.copyWith(
            fontFamily: 'monospace',
            color: scheme.error,
          ),
        ),
      ),
    ],
  );
}
