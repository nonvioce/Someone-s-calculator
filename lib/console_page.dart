import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_math_fork/flutter_math.dart';
import 'package:provider/provider.dart';

import 'console_core.dart';
import 'curve_plot.dart';
import 'mcp.dart';
import 'result_viewport.dart';
import 'session_store.dart';
import 'settings.dart';
import 'symja.dart';
import 'symja_mode.dart';
import 'theme/md3_tokens.dart';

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
  List<ConsoleSuggestion> _suggestions = const <ConsoleSuggestion>[];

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

  /// 重新计算补全建议。逻辑在 flutter-free 的 console_core.dart。
  void _refreshSuggestions() {
    if (!mounted) return;
    final value = _ctrl.value;
    final next = consoleSuggestionsFor(
      value.text,
      value.selection.baseOffset,
    );
    setState(() => _suggestions = next);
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
  void _pickSuggestion(ConsoleSuggestion s) {
    final result = applyConsoleSuggestion(
      _ctrl.text,
      _ctrl.selection.baseOffset,
      s,
    );
    _ctrl.value = TextEditingValue(
      text: result.text,
      selection: TextSelection.collapsed(offset: result.cursor),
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
    // 解析语义全部在 flutter-free 的 console_core.dart，这里只执行副作用。
    final plan = planConsoleCommand(
      input,
      typed: _typed,
      vars: [
        for (final v in s.variables) (name: v.name, value: v.value),
      ],
    );
    if (plan == null) return false;

    if (plan.error != null) {
      s.addLocal(input, error: plan.error);
      return true;
    }

    switch (plan.op) {
      case ConsoleOp.help:
        s.addLocal(input, text: plan.text);
        return true;

      case ConsoleOp.clearHistory:
        s.clearHistory();
        return true;

      case ConsoleOp.clearVariable:
        await s.clearVariable(plan.varName!);
        s.addLocal(input, text: plan.text);
        return true;

      case ConsoleOp.reset:
        await s.clearAll();
        _typed.clear();
        await _persist(s);
        s.addLocal(input, text: plan.text);
        return true;

      case ConsoleOp.history:
        s.addLocal(input, text: plan.text);
        return true;

      case ConsoleOp.vars:
        await s.refreshVariables();
        s.addLocal(
          input,
          text: consoleVarsListing([
            for (final v in s.variables) (name: v.name, value: v.value),
          ]),
        );
        return true;

      case ConsoleOp.openMcp:
        if (mounted) await showMcpPanel(context);
        return true;

      case ConsoleOp.openSettings:
        if (mounted) await showSettingsPanel(context);
        return true;

      case ConsoleOp.plot:
        final ok = await _plot(s, plan.expr!);
        if (ok) s.addLocal(input, text: plan.text);
        return true;

      case ConsoleOp.n:
        try {
          await s.evaluate(plan.evalExpr!);
        } on SymjaException {
          // 失败已记进 session.history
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
        maxHeight: kConsoleMaxSuggestions * Md3Space.space600,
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

/// 帮助条目只有两种形态，用 sealed class 而不是 dynamic：
/// 字段都有固定类型，_HelpView 里判一次 is 就能安全地分别渲染。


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
    for (var i = 0; i < kConsoleHelpSections.length; i++) {
      final section = kConsoleHelpSections[i];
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

  Widget _item(ConsoleHelpItem item, ColorScheme scheme) {
    if (item is ConsoleHelpCommand) {
      return _command(item.syntax, item.desc, item.hint, scheme);
    }
    // sealed class 只有两种实现，到这里必然是 ConsoleHelpNote。
    final note = item as ConsoleHelpNote;
    return _note(note.text, scheme);
  }

  Widget _command(String syntax, String desc, bool hint, ColorScheme scheme) {
    return InkWell(
      // 整行可点：手机上点左侧语法比点零散文字更容易命中；
      // 符号提示没有可填的模板，onTap 留 null —— InkWell 无 onTap 时没有波纹。
      onTap: hint ? null : () => onPick(consoleHelpTemplate(syntax)),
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

  /// 展示用的语法串 → 模板的规则在 console_core.dart 的 consoleHelpTemplate。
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
