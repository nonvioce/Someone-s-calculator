import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_math_fork/flutter_math.dart';
import 'package:provider/provider.dart';

import 'expr_editor.dart';
import 'expr_node.dart';
import 'nav_rail.dart';
import 'result_viewport.dart';
import 'settings.dart';
import 'solution_rules.dart';
import 'symja.dart';
import 'symja_functions.dart';
import 'theme/md3_tokens.dart';

/// 科学计算器（默认主界面）。
///
/// 输入用**结构化节点树**（见 lib/expr_node.dart），不是字符串：
/// 按键把节点插进当前光标槽，分数竖排、指数上标、多参数函数各有自己的槽。
/// 纯文本输入留给控制台。
class CalculatorPage extends StatefulWidget {
  const CalculatorPage({
    super.key,
    this.navItems = const [],
    this.railExpanded = false,
    this.onToggleRail,
    this.eInk = false,
  });

  /// 顶栏图标条的入口；单测直接构造页面时留空即可。
  final List<NavRailItem> navItems;
  final bool railExpanded;
  final VoidCallback? onToggleRail;
  final bool eInk;

  @override
  State<CalculatorPage> createState() => _CalculatorPageState();
}

class _CalculatorPageState extends State<CalculatorPage> {
  final _doc = ExprDoc();

  /// 结果区竖向滚动的控制器（普通结果与解列表共用）。
  ///
  /// 必须有 controller 才能让 [Scrollbar] 的 `thumbVisibility` 常显
  /// （Flutter 不允许没有 controller 的 Scrollbar 常显）。
  final _resultScroll = ScrollController();

  SymjaResult? _preview;
  SymjaResult? _committed;
  String? _error;

  Timer? _debounce;
  int _seq = 0;

  @override
  void dispose() {
    _debounce?.cancel();
    _resultScroll.dispose();
    super.dispose();
  }

  // ------------------------------------------------------------------ 求值

  /// 编辑器每次变化都走这里：清掉上次的提交态，防抖后重算预览。
  void _onDocChanged() {
    setState(() {
      _committed = null;
      _error = null;
    });
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 500), _runPreview);
  }

  String get _source => _doc.toSymja();

  /// 大运算符上下限只填了一边时的提示；填完了就是 null。
  String? get _incompleteBounds => _doc.incompleteBoundsError;

  void _snack(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(msg)));
  }

  Future<void> _copy(String text, String what) async {
    await Clipboard.setData(ClipboardData(text: text));
    _snack('已复制$what：$text');
  }

  Future<void> _runPreview() async {
    final expr = _source;
    if (expr.isEmpty || expr == 'Null') {
      if (mounted) setState(() => _preview = null);
      return;
    }
    // 上下限只填了一边：序列化出来是 `Sum[f, {x, Null, n}]`，不能送进内核。
    if (_incompleteBounds != null) {
      if (mounted) {
        setState(() {
          _preview = null;
          _error = _incompleteBounds;
        });
      }
      return;
    }
    final session = context.read<SymjaSession>();
    final id = ++_seq;
    final r = await session.preview(expr);
    if (!mounted || id != _seq) return; // 已有更新的预览在路上
    setState(() => _preview = r);
  }

  Future<void> _commit() async {
    final expr = _source;
    if (expr.isEmpty || expr == 'Null') return;
    // 同上：半成品表达式不进内核，直接告诉用户哪里没填完。
    if (_incompleteBounds != null) {
      setState(() {
        _error = _incompleteBounds;
        _committed = null;
        _preview = null;
      });
      return;
    }
    _debounce?.cancel();
    final session = context.read<SymjaSession>();
    final id = ++_seq; // 让在途的预览作废
    try {
      final r = await session.evaluate(expr);
      if (!mounted || id != _seq) return;
      setState(() {
        _committed = r;
        _preview = null;
        _error = null;
      });
    } on SymjaException catch (e) {
      if (!mounted || id != _seq) return;
      setState(() {
        _error = '$e';
        _committed = null;
        _preview = null;
      });
    }
    await session.refreshVariables();
  }

  // ------------------------------------------------------------------ 按键

  /// ⇧ 层是否开着。按一次只生效一次（跟计算器上的 shift 一样）。
  bool _shift = false;

  void _press(_Key raw) {
    // shift 键本身：切一下层，不往表达式里写东西
    if (raw.act == _Act.shift) {
      setState(() => _shift = !_shift);
      return;
    }
    // 开着 shift 且这个键有 shift 层：按 shift 层那个动作，然后复位
    final k = (_shift && raw.shifted != null) ? raw.shifted! : raw;
    if (_shift) setState(() => _shift = false);

    switch (k.act) {
      case _Act.shift:
        return; // 上面已经处理过，这里只是让 switch 穷尽

      case _Act.char:
        if (k.mergeDigit) {
          // 数字键并入左边那个数字字面量，`42` 才是一个数而不是两个节点
          _doc.insertChar(k.payload);
        } else {
          _doc.insert(LitNode(k.payload, display: k.display));
        }
      case _Act.fn:
        _doc.makeFunction(k.payload);
      case _Act.fnPrefixed:
        // 像 D 这种，第一个参数留空给用户填，其余预置好
        _doc.makeFunction(k.payload, prefill: k.prefill);
      case _Act.bigOp:
        // ∫ / Σ / lim：上下限单独成槽，才画得到习惯位置
        final p = k.prefill;
        _doc.makeBigOp(
          k.payload,
          variable: p.isNotEmpty ? p[0] : 'x',
          lower: p.length > 1 ? p[1] : '',
          upper: p.length > 2 ? p[2] : '',
        );
      case _Act.sqrt:
        _doc.makeFunction('Sqrt');
      case _Act.group:
        _doc.makeGroup();
      case _Act.power:
        _doc.makePower();
      case _Act.subst:
        // 代入骨架：`/. x -> `，光标落在最后，接着打要代进去的值就行。
        // 变量是 x 的占多数；要代 t/y 就点一下那个 x 改掉。
        _doc.insert(LitNode('/. '));
        _doc.insert(LitNode('x'));
        _doc.insert(LitNode(' -> '));
      case _Act.brace:
        _doc.makeBrace();
      case _Act.frac:
        _doc.makeFraction();
      case _Act.comma:
        // 在函数参数里 → 切到下一个参数；在花括号里（矩阵行）→ 插一个逗号
        if (!_doc.nextArgument()) _doc.insert(LitNode(','));
      case _Act.left:
        _doc.moveCursor(-1);
      case _Act.right:
        _doc.moveCursor(1);
      case _Act.back:
        _doc.backspace();
      case _Act.clear:
        _doc.clear();
      case _Act.commit:
        _commit();
        return; // 提交不改文档，不用刷新
    }
    _onDocChanged();
  }

  Future<void> _showPalette() async {
    final picked = await showModalBottomSheet<({String value, bool isFn})>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => const _FunctionPalette(),
    );
    if (picked == null) return;
    if (picked.isFn) {
      _doc.makeFunction(picked.value);
    } else {
      _doc.insert(LitNode(picked.value));
    }
    _onDocChanged();
  }

  // ------------------------------------------------------------------ UI

  @override
  Widget build(BuildContext context) {
    final session = context.watch<SymjaSession>();

    return Scaffold(
      appBar: AppBar(
        // 顶栏压扁 —— 省下来的竖向空间给键盘。菜单按钮在 title 的图标条里，
        // leading 留空；展开的图标条只占这一条，不挤下面的键盘。
        toolbarHeight: 44,
        titleSpacing: 0,
        leading: null,
        title: NavRail(
          items: widget.navItems,
          expanded: widget.railExpanded,
          onToggle: widget.onToggleRail ?? () {},
          eInk: widget.eInk,
        ),
        actions: [
          // 精确 / 近似 切换。默认精确：`1/3` 就是 `1/3`，这是符号计算的意义所在。
          TextButton(
            onPressed: () {
              session.approximate = !session.approximate;
              _onDocChanged(); // 立刻按新模式重算预览
            },
            child: Text(
              session.approximate ? '≈ 近似' : '精确',
              // 按钮文字走 labelLarge；颜色交给 TextButton 默认前景色（primary），
              // E-Ink 下主题会把 primary 压成黑色，这里不用再写一次颜色。
              style: Md3TypeScale.labelLarge.copyWith(fontFamily: 'monospace'),
            ),
          ),
          IconButton(
            tooltip: '函数面板',
            icon: const Icon(Icons.functions),
            onPressed: _showPalette,
          ),
        ],
      ),
      // 结果区的高度上限要看**整块可用高度**，而 Column 给非 Expanded 子节点
      // 的是无界高度 —— 所以在 body 这一层量，再把数值传给 _display。
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) => Column(
            children: [
              _display(context, availableHeight: constraints.maxHeight),
              const Divider(height: 1),
              Expanded(child: _keypad(context)),
            ],
          ),
        ),
      ),
    );
  }

  Widget _display(BuildContext context, {required double availableHeight}) {
    final scheme = Theme.of(context).colorScheme;
    final shown = _committed ?? _preview;
    // 只看形状识别「规则列表」，认不出来就是 null —— 普通结果一个字都不动。
    final solutions =
        (shown == null || _error != null) ? null : parseSolutionRules(shown.text);

    // 解列表：按行数估高度，但上限跟可用高度走（见 _solutionMaxHeight）。
    // 普通结果保持固定 52 高，不参与这套计算。
    final solutionLimit = _solutionMaxHeight(availableHeight);
    final solutionDesired =
        solutions == null ? 0.0 : _solutionDesiredHeight(solutions.length);
    final solutionHeight = solutions == null
        ? 52.0
        // 单行解不缩到比普通结果还矮；超高时让上限决定（此时会走竖向滚动）。
        : math.max(52.0, math.min(solutionDesired, solutionLimit));
    final solutionOverflows =
        solutions != null && solutionDesired > solutionLimit;

    return Container(
      width: double.infinity,
      // 132 是显示区的固定版式高度，不是间距，保持不变。
      constraints: const BoxConstraints(minHeight: 132),
      padding: const EdgeInsets.fromLTRB(
        Md3Space.space150,
        Md3Space.space125,
        Md3Space.space150,
        Md3Space.space125,
      ),
      color: scheme.surfaceContainerLow,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          // 固定高度 + 超高时纵向滚动。
          // 不固定的话，表达式一变高（分式、Σ 带上下限）编辑区就撑大，
          // 下面的键盘整体往下跳，手指刚瞄好的键就换位置了。
          SizedBox(
            height: 104,
            child: SingleChildScrollView(
              scrollDirection: Axis.vertical,
              reverse: true, // 内容超高时把底部（光标那侧）留在视野里
              child: ExprEditor(
                doc: _doc,
                onChanged: _onDocChanged,
              ),
            ),
          ),
          const SizedBox(height: Md3Space.space75),
          // 常显。它就是真正送进引擎的那串文本（也是"复制表达式"复制走的内容），
          // 空槽会写成 Null、隐含括号也会露出来。
          Text(
            _source,
            textAlign: TextAlign.right,
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: Md3TypeScale.labelSmall.copyWith(
              fontFamily: 'monospace',
              color: scheme.outline,
            ),
          ),
          const SizedBox(height: Md3Space.space75),
          SizedBox(
            height: solutionHeight,
            width: double.infinity,
            child: GestureDetector(
              key: const ValueKey('calc-result'),
              // 点结果 = 复制结果（复制的永远是**原始文本**，不是排版后的那一列）
              onTap: shown == null ? null : () => _copy(shown.text, '结果'),
              behavior: HitTestBehavior.opaque,
              // 所有结果走同一个滚动容器（见 _resultArea）：
              // 超宽 / 超高都靠滚动查看，不再用 FittedBox 把字号缩小硬塞。
              child: _resultArea(
                context,
                shown,
                solutions,
                overflows: solutionOverflows,
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// 一行解在结果框里大约占的高度（Math.tex headlineSmall + 行距）。
  static const double _solutionRowHeight = 34.0;

  /// 结果框上下留白之和。
  static const double _solutionBoxPadding = 14.0;

  /// 解列表按行数需要的高度。
  ///
  /// 这是**估算值**：行高来自实际渲染出来的 headlineSmall 一行，不是拍脑袋的
  /// 固定封顶。估多了最多多留几像素空白，估少了会让最后一行被裁掉。
  double _solutionDesiredHeight(int lines) =>
      _solutionRowHeight * lines + _solutionBoxPadding;

  /// 解列表的框高上限：可用高度的 45%，且至少放得下两行。
  ///
  /// 旧实现硬封顶 160，5 行解需要约 184，直接被裁掉一行多。上限必须跟屏幕
  /// 可用高度走，否则小屏和大屏只能二选一。
  double _solutionMaxHeight(double availableHeight) {
    final fraction = availableHeight * 0.45;
    final twoRows = _solutionRowHeight * 2 + _solutionBoxPadding;
    return math.max(fraction, twoRows);
  }

  /// 结果区统一入口：普通结果与解列表共用同一套滚动容器。
  ///
  /// 竖向在外层滚动兜底（解列表估算超出上限时再套常显滚动条）；
  /// 横向下沉到每一行（普通结果就是整行），手势按轴分工，互不抢。
  /// 普通结果不再走 `FittedBox(scaleDown)`——长结果只滚动，不缩字号。
  Widget _resultArea(
    BuildContext context,
    SymjaResult? shown,
    List<SolutionGroup>? solutions, {
    required bool overflows,
  }) {
    final Widget content;
    final Key scrollKey;
    final Key? barKey;
    if (solutions == null) {
      scrollKey = const ValueKey('result-scroll');
      barKey = null;
      content = scrollableResultLine(
        key: const ValueKey('plain-result-scroll'),
        child: _resultView(context, shown, null),
      );
    } else {
      scrollKey = const ValueKey('solution-list-scroll');
      barKey = const ValueKey('solution-list-scrollbar');
      content = _resultView(context, shown, solutions);
    }

    final scroll = SingleChildScrollView(
      key: scrollKey,
      controller: _resultScroll,
      child: content,
    );
    if (!overflows) return scroll;
    return Scrollbar(
      key: barKey,
      controller: _resultScroll,
      thumbVisibility: true,
      child: scroll,
    );
  }

  Widget _resultView(
    BuildContext context,
    SymjaResult? shown,
    List<SolutionGroup>? solutions,
  ) {
    final scheme = Theme.of(context).colorScheme;

    if (_error != null) {
      return SelectableText(
        _error!,
        style: Md3TypeScale.bodyMedium.copyWith(
          fontFamily: 'monospace',
          color: scheme.error,
        ),
      );
    }
    if (shown == null) return const SizedBox.shrink();

    final Widget body;
    if (solutions != null) {
      body = _solutionView(context, solutions);
    } else {
      // 用 Text 而不是 SelectableText：点结果是"复制"，选中文字反而挡住点击
      final plain = Text(
        shown.text,
        style: Md3TypeScale.titleLarge.copyWith(fontFamily: 'monospace'),
      );
      final tex = shown.tex;
      body = tex == null
          ? plain
          : Math.tex(
              tex,
              mathStyle: MathStyle.display,
              textStyle: Md3TypeScale.headlineSmall.copyWith(color: scheme.onSurface),
              onErrorFallback: (_) => plain,
            );
    }

    // 解列表必须撑满整行宽度：每一行自己的横向滚动视口要有确定的宽度，
    // 否则行内容会按无限宽度排版，"滚动"就无从谈起。普通结果也放进同样的
    // 横向滚动视口（外层 scrollableResultLine），这里只按内容取 min 宽度。
    final isSolutionList = solutions != null;

    return Row(
      mainAxisSize: isSolutionList ? MainAxisSize.max : MainAxisSize.min,
      crossAxisAlignment: isSolutionList
          ? CrossAxisAlignment.start
          : CrossAxisAlignment.center,
      children: [
        if (_committed != null) ...[
          Icon(Icons.check_circle, size: Md3Space.space200, color: scheme.primary),
          const SizedBox(width: Md3Space.space75),
          Text('${_committed!.elapsedMs} ms',
              style: Md3TypeScale.labelSmall.copyWith(color: scheme.outline)),
          const SizedBox(width: Md3Space.space125),
        ],
        if (isSolutionList) Expanded(child: body) else body,
      ],
    );
  }

  /// 解列表：每行一个解，竖排。
  ///
  /// 只用于**显示** —— 老板明确说了不要回填，所以这里没有任何点击回填的入口；
  /// 点整块结果仍然是复制原始文本（由外层 GestureDetector 负责）。
  Widget _solutionView(BuildContext context, List<SolutionGroup> groups) {
    final scheme = Theme.of(context).colorScheme;

    if (groups.isEmpty) {
      // `{}` 是「无解」，不是「空列表」—— 空列表用户会以为是算错了。
      // 结果区现在撑满整行宽度（让每行有确定的滚动视口），这里要自己靠右。
      return Align(
        alignment: Alignment.centerRight,
        child: Text(
          '无解',
          style: Md3TypeScale.titleLarge.copyWith(
            fontFamily: 'monospace',
            color: scheme.onSurface,
          ),
        ),
      );
    }

    // 撑满结果区宽度，让每一行的横向滚动视口有确定的宽度（见 _solutionRow）。
    return SizedBox(
      width: double.infinity,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (var i = 0; i < groups.length; i++)
            _solutionRow(context, groups, i),
        ],
      ),
    );
  }

  /// 一行解：横向独立滚动，**默认从左边看起**（不要 reverse）。
  ///
  /// 每一行自己包一个横向 SingleChildScrollView，而不是整列包一个：
  /// 一整列共用滚动的话，滑长行会把所有行一起推走。
  /// 手势按轴分工 —— 竖向拖动归外层列表，横向拖动归这一行。
  Widget _solutionRow(BuildContext context, List<SolutionGroup> groups, int i) {
    final scheme = Theme.of(context).colorScheme;
    final plain = Text(
      solutionPlainLine(groups, i),
      // 退路必须是**一行**：软换行会把竖排解列表折乱，还会让外层横向滚动失效。
      // 只裁到一行、允许画到框外，剩下的交给这一行的横向滚动条。
      maxLines: 1,
      softWrap: false,
      overflow: TextOverflow.visible,
      style: Md3TypeScale.titleLarge.copyWith(fontFamily: 'monospace'),
    );
    final tex = solutionLineTex(groups, i);
    // 值里有认不出的形状就整行退回纯文本 —— 宁可朴素，也不要渲染出错的东西。
    final line = tex == null
        ? plain
        : Math.tex(
            tex,
            mathStyle: MathStyle.display,
            textStyle: Md3TypeScale.headlineSmall.copyWith(color: scheme.onSurface),
            onErrorFallback: (_) => plain,
          );

    return scrollableResultLine(
      key: ValueKey('solution-row-$i'),
      child: line,
    );
  }

  Widget _keypad(BuildContext context) {
    return LayoutBuilder(
      builder: (context, box) {
        final rows = <List<_Key>>[
          // 1 大运算符。∫ 收在 d/dx 的 shift 里 —— 求和/求积一层、求导/求积分一层，
          //   同族的放一起，比原来"∫ 自己一个键、shift 却是 ∏"顺。
          [
            _Key('Σ', _Act.bigOp,
                tier: _KeyTier.function,
                payload: 'Sum', prefill: ['n', '1', 'Infinity'],
                shifted: _Key('∏', _Act.bigOp,
                    tier: _KeyTier.function,
                    payload: 'Product', prefill: ['n', '1', 'Infinity'])),
            _Key('d/dx', _Act.fnPrefixed,
                tier: _KeyTier.function, payload: 'D', prefill: ['', 'x'],
                shifted: _Key('∫', _Act.bigOp,
                    tier: _KeyTier.function,
                    payload: 'Integrate', prefill: ['x'])),
            _Key('lim', _Act.bigOp,
                tier: _KeyTier.function,
                payload: 'Limit', prefill: ['x', '0']),
            _Key('solve', _Act.fnPrefixed,
                tier: _KeyTier.function, payload: 'Solve',
                prefill: ['', 'x'],
                shifted: _Key('nsolve', _Act.fnPrefixed,
                    tier: _KeyTier.function, payload: 'NSolve',
                    prefill: ['', 'x'])),
            _Key('√', _Act.sqrt,
                tier: _KeyTier.function,
                shifted: _Key('|x|', _Act.fn,
                    tier: _KeyTier.function, payload: 'Abs')),
          ],
          // 2 函数。组合数直接显示，shift 是排列数
          [
            _Key('sin', _Act.fn,
                tier: _KeyTier.function, payload: 'Sin',
                shifted: _Key('asin', _Act.fn,
                    tier: _KeyTier.function, payload: 'ArcSin')),
            _Key('cos', _Act.fn,
                tier: _KeyTier.function, payload: 'Cos',
                shifted: _Key('acos', _Act.fn,
                    tier: _KeyTier.function, payload: 'ArcCos')),
            _Key('tan', _Act.fn,
                tier: _KeyTier.function, payload: 'Tan',
                shifted: _Key('atan', _Act.fn,
                    tier: _KeyTier.function, payload: 'ArcTan')),
            _Key('ln', _Act.fn,
                tier: _KeyTier.function, payload: 'Log',
                shifted: _Key('lg', _Act.fn,
                    tier: _KeyTier.function, payload: 'Log10')),
            // 组合数直接显示，shift 才是排列数
            _Key('C', _Act.fnPrefixed,
                tier: _KeyTier.function, payload: 'Binomial',
                prefill: ['', ''],
                shifted: _Key('P', _Act.fnPrefixed,
                    tier: _KeyTier.function,
                    payload: 'FactorialPower', prefill: ['', ''])),
          ],
          // 3 变量。原来那排运算符（赋值、等号、代入、逗号、矩阵）收进它们的 shift，
          //   于是整排省掉一个 —— 键盘从 9 排压到 8 排，键也更高。
          [
            _Key('x', _Act.char, payload: 'x', mathVar: true,
                shifted: _Key('=', _Act.char,
                    tier: _KeyTier.operator, payload: '=')),
            _Key('y', _Act.char, payload: 'y', mathVar: true,
                shifted: _Key('==', _Act.char,
                    tier: _KeyTier.operator, payload: '==')),
            _Key('a', _Act.char, payload: 'a', mathVar: true,
                shifted: _Key('/.→', _Act.subst, tier: _KeyTier.operator)),
            _Key('t', _Act.char, payload: 't', mathVar: true,
                shifted: _Key(',', _Act.comma)),
            _Key('n', _Act.char, payload: 'n', mathVar: true,
                shifted: _Key('{', _Act.brace)),
          ],
          // 4 数字与括号。i 收进 `(` 的 shift、π 收进 e 的 shift，`!` 从键盘
          //   上去掉（阶乘用得少，函数面板里有 Factorial）—— 省下的两个位置
          //   给了第 7 排的 ←/→。
          [
            _Key('7', _Act.char, payload: '7', mergeDigit: true),
            _Key('8', _Act.char, payload: '8', mergeDigit: true),
            _Key('9', _Act.char, payload: '9', mergeDigit: true),
            _Key('(', _Act.group,
                shifted:
                    _Key('i', _Act.char, payload: 'I', display: 'i')),
            // 常量。编辑框显示 e / π，送进引擎的是 E / Pi（和 ANS 同一套机制）
            _Key('e', _Act.char, payload: 'E', display: 'e',
                shifted: _Key('π', _Act.char,
                    payload: 'Pi', display: 'π')),
          ],
          [
            _Key('4', _Act.char, payload: '4', mergeDigit: true),
            _Key('5', _Act.char, payload: '5', mergeDigit: true),
            _Key('6', _Act.char, payload: '6', mergeDigit: true),
            _Key('×', _Act.char, tier: _KeyTier.operator, payload: '*'),
            _Key('/', _Act.frac, tier: _KeyTier.operator),
          ],
          [
            _Key('1', _Act.char, payload: '1', mergeDigit: true),
            _Key('2', _Act.char, payload: '2', mergeDigit: true),
            _Key('3', _Act.char, payload: '3', mergeDigit: true),
            _Key('+', _Act.char, tier: _KeyTier.operator, payload: '+'),
            _Key('−', _Act.char, tier: _KeyTier.operator, payload: '-'),
          ],
          [
            _Key('0', _Act.char, payload: '0', mergeDigit: true),
            _Key('.', _Act.char, payload: '.', mergeDigit: true),
            _Key('^', _Act.power, tier: _KeyTier.operator),
            // 光标左右移。结构化输入里"退一格"不一定在屏幕左边（分母的下一
            // 位在上方的分子里），这两个键按阅读顺序走，永远有定义。
            _Key('←', _Act.left, tier: _KeyTier.function),
            _Key('→', _Act.right, tier: _KeyTier.function),
          ],
          [
            // ⇧ 开着的时候这个键是深色的 —— 一眼能看出"现在是 shift 层"
            _Key('⇧', _Act.shift, tier: _KeyTier.function),
            _Key('⌫', _Act.back, tier: _KeyTier.function),
            _Key('CLR', _Act.clear, tier: _KeyTier.function),
            _Key('ANS', _Act.char,
                tier: _KeyTier.function, payload: '%', display: 'ANS'),
            // 键盘负责"敲字符"，✓ 负责"执行"。两者都叫 = 会撞车。
            _Key('✓', _Act.commit, tier: _KeyTier.accent),
          ],
        ];

        // 行数**按实际排数算**（改键盘时加减一排不用回来改这里 ——
        // 之前写死 9，缩到 8 排之后底下就空出一条）。
        // box.maxHeight 是 padding **之前**的高度，漏掉会溢出。
        final h = (box.maxHeight -
                Md3Space.space150 -
                (rows.length - 1) * Md3Space.space75) /
            rows.length;
        return Padding(
          padding: const EdgeInsets.all(Md3Space.space75),
          child: Column(
            children: [
              for (var r = 0; r < rows.length; r++) ...[
                if (r > 0) const SizedBox(height: Md3Space.space75),
                SizedBox(
                  height: h,
                  child: Row(
                    children: [
                      for (var c = 0; c < rows[r].length; c++) ...[
                        if (c > 0) const SizedBox(width: Md3Space.space75),
                        Expanded(child: _keyButton(rows[r][c])),
                      ],
                    ],
                  ),
                ),
              ],
            ],
          ),
        );
      },
    );
  }

  Widget _keyButton(_Key raw) {
    // shift 开着就整体换成 shift 层：有 shift 层的键显示备用功能，
    // 没有的保持原样。这样"按一下看看有什么"就能发现 shift 层。
    final k = (_shift && raw.shifted != null) ? raw.shifted! : raw;
    final scheme = Theme.of(context).colorScheme;
    final eInk = context.watch<AppSettings>().eInk;
    // E-Ink 下按键的底色是白的（配色压成了白底黑字），跟背景一个颜色就看不见了，
    // 所以统一描 1px 黑边把白键从白底上框出来。
    //
    // 为什么所有键用**同一种**描边：以前功能键用黑边、数字键用浅灰边，一排里
    // 深浅混着，真机上看着像"有的深有的浅"（老板反馈的正是这个）。描边从此只负责
    // "框出边界"，全键盘一个样，不再承担区分功能键/数字键的职责。
    //
    // 也不再给功能键整片涂黑：墨水屏上一片黑底残影更明显，老板要的是"边框一致"，
    // 不是"更多黑块"。E-Ink 下只有 accent 层（提交键、按下的 ⇧）保留黑底白字，
    // 其余键一律白底黑字。
    // 配色按语义层级取角色（见 _KeyTier），不再由散落的布尔决定；
    // ⇧ 开着时它自己也升到 accent 层 —— 状态回显不靠额外一套颜色。
    final tier = (k.act == _Act.shift && _shift) ? _KeyTier.accent : k.tier;
    final accent = tier == _KeyTier.accent;
    final bg = eInk
        ? (accent ? Colors.black : Colors.white)
        : switch (tier) {
            _KeyTier.number => scheme.surfaceContainerLow,
            _KeyTier.operator => scheme.secondaryContainer,
            _KeyTier.function => scheme.surfaceContainerHigh,
            _KeyTier.accent => scheme.primary,
          };
    final fg = eInk
        ? (accent ? Colors.white : Colors.black)
        : switch (tier) {
            _KeyTier.number || _KeyTier.function => scheme.onSurface,
            _KeyTier.operator => scheme.onSecondaryContainer,
            _KeyTier.accent => scheme.onPrimary,
          };
    // 描边圆角和点击水波纹的圆角必须是同一个值，否则点下去水波纹会从
    // 描边内侧"溢出来"。10 不在 M3 十档里，取最接近的 medium（12）。
    const keyRadius = Md3ShapeTokens.mediumRadius;

    // 键帽字号从字阶取：长标签（CLR/ANS/solve…）用 labelLarge，
    // 数学变量用 titleLarge，其余单字符用 titleMedium。
    final isLong = k.label.length > 2;
    final keyStyle = (isLong
            ? Md3TypeScale.labelLarge
            : k.mathVar
                ? Md3TypeScale.titleLarge
                : Md3TypeScale.titleMedium)
        .copyWith(
      color: fg,
      fontFamily: isLong ? null : (k.mathVar ? 'serif' : 'monospace'),
      fontStyle: k.mathVar ? FontStyle.italic : FontStyle.normal,
    );

    return Material(
      // 加 key 是为了让测试能精确定位按键 —— 编辑器里渲染出的字面量（比如 'x'）
      // 和键盘上同名的按键都符合 find.text，会撞车。
      key: ValueKey('key-${k.label}'),
      color: bg,
      shape: eInk
          ? const RoundedRectangleBorder(
              borderRadius: keyRadius,
              side: BorderSide(color: Colors.black, width: 1),
            )
          : null,
      borderRadius: eInk ? null : keyRadius,
      child: InkWell(
        borderRadius: keyRadius,
        onTap: () => _press(k),
        child: Center(
          child: Text(
            k.label,
            style: keyStyle,
          ),
        ),
      ),
    );
  }
}

/// 按键的语义层级。
///
/// 配色只认这一层，不再用散落的 `tint` / `primary` 布尔决定深浅——
/// 同一排里的键属于哪一层由它的语义决定，不由手填的布尔决定。
/// 每层都取「容器角色 + 对应的 on* 角色」这一组官方保证对比度的配对。
enum _KeyTier {
  /// 数字、变量、括号、常量这类输入字符。
  number,

  /// `+ − × ÷ ^ =` 这类运算符。
  operator,

  /// 函数键与编辑控制键（Σ / sin / ← / ⌫ / CLR …）。
  function,

  /// 主操作（✓）与激活态的 ⇧。
  accent,
}

enum _Act {
  char,
  shift,
  fn,
  fnPrefixed,
  bigOp,
  subst,
  brace,
  sqrt,
  group,
  power,
  frac,
  comma,
  left,
  right,
  back,
  clear,
  commit,
}

@immutable
class _Key {
  final String label;
  final _Act act;
  final String payload;

  /// fnPrefixed 用：第一个参数留空给用户填，其余的预置。
  final List<String> prefill;

  /// 数字键：并入左边那个数字字面量，而不是各建一个节点。
  final bool mergeDigit;

  /// 编辑框里显示的名字（和真正送出去的 payload 不同时用）。
  final String? display;

  /// 是不是"数学变量"。变量键的标签用**斜体衬线**，和运算符区分开 ——
  /// 等宽字体里 `x`（变量）和 `×`（乘号）几乎一模一样，用户实测反馈过。
  final bool mathVar;

  /// 语义层级；配色按它取角色（见 [_KeyTier]）。
  final _KeyTier tier;

  /// 按了 ⇧ 之后这个键变成什么。null = 这个键没有 shift 层。
  ///
  /// 用"整个备用键"而不是几个零散字段：shift 前后的动作类型本来就可能不同
  /// （`√` 是 sqrt、shift 之后是普通函数 `Abs`），嵌套一个 _Key 最省事。
  final _Key? shifted;

  const _Key(
    this.label,
    this.act, {
    this.payload = '',
    this.prefill = const [],
    this.mergeDigit = false,
    this.display,
    this.mathVar = false,
    this.tier = _KeyTier.number,
    this.shifted,
  });
}

/// 函数面板：检索 Symja 的两百多个函数名，选中后插入一个函数节点。
class _FunctionPalette extends StatefulWidget {
  const _FunctionPalette();

  @override
  State<_FunctionPalette> createState() => _FunctionPaletteState();
}

class _FunctionPaletteState extends State<_FunctionPalette> {
  final _search = TextEditingController();
  String _q = '';

  /// 名字按大小写不敏感匹配；中文只出现在说明里，所以说明也拿来当关键词 ——
  /// 想找方差的人不该非得记住那个词叫 `Variance`。
  static bool _matches(String fn, String q) {
    if (fn.toLowerCase().contains(q.toLowerCase())) return true;
    final help = kSymjaFunctionHelp[fn];
    return help != null && help.contains(q);
  }

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final q = _q.trim();
    final fns = kSymjaFunctions
        .where((f) => q.isEmpty || _matches(f, q))
        .toList(growable: false);

    return DraggableScrollableSheet(
      expand: false,
      initialChildSize: 0.75,
      maxChildSize: 0.95,
      builder: (context, scroll) => Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(
              Md3Space.space200,
              0,
              Md3Space.space200,
              Md3Space.space100,
            ),
            child: TextField(
              controller: _search,
              autofocus: true,
              decoration: InputDecoration(
                isDense: true,
                hintText: '函数名或中文说明（共 ${kSymjaFunctions.length} 个）',
                prefixIcon: const Icon(Icons.search),
                border: const OutlineInputBorder(
                  borderRadius: Md3ShapeTokens.extraSmallRadius,
                ),
              ),
              onChanged: (v) => setState(() => _q = v),
            ),
          ),
          // 常量做成可点的 —— 它们从键盘上挪走了，得有个地方能按。
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: Md3Space.space200),
            child: Wrap(
              spacing: Md3Space.space100,
              runSpacing: Md3Space.space50,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text('常量', style: Theme.of(context).textTheme.bodySmall),
                for (final c in kSymjaConstants)
                  ActionChip(
                    label: Text(
                      c,
                      style: Md3TypeScale.labelMedium
                          .copyWith(fontFamily: 'monospace'),
                    ),
                    visualDensity: VisualDensity.compact,
                    materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    onPressed: () =>
                        Navigator.pop(context, (value: c, isFn: false)),
                  ),
              ],
            ),
          ),
          const Divider(height: Md3Space.space200),
          Expanded(
            child: fns.isEmpty
                ? const Center(child: Text('没有匹配的函数'))
                : ListView.builder(
                    controller: scroll,
                    itemCount: fns.length,
                    itemBuilder: (_, i) => ListTile(
                      dense: true,
                      title: Text(
                        fns[i],
                        style: const TextStyle(fontFamily: 'monospace'),
                      ),
                      // 一句中文说明，挂名字后面
                      subtitle: Text(
                        kSymjaFunctionHelp[fns[i]] ?? '',
                        style: Md3TypeScale.bodySmall,
                      ),
                      onTap: () => Navigator.pop(
                          context, (value: fns[i], isFn: true)),
                    ),
                  ),
          ),
        ],
      ),
    );
  }
}
