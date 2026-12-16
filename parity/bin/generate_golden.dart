// 从 Dart 的**唯一实现源**生成 golden JSON。
//
// 运行：cd parity && dart run bin/generate_golden.dart
// 输出：parity/build/golden.json
//
// Kotlin 侧 app/src/test/.../ParityGoldenTest.kt 读同一份 JSON 逐条断言。
// 这里刻意用相对导入 `../../lib/*.dart`：仓库里只有一份实现，不复制、不改写。
import 'dart:convert';
import 'dart:io';

import '../../lib/console_commands.dart';
import '../../lib/console_core.dart';
import '../../lib/expr_node.dart';
import '../../lib/expr_parse.dart';
import '../../lib/solution_rules.dart';
import '../../lib/symja_mode.dart';
import '../../lib/update_check_core.dart';
import '../lib/function_catalog.dart';
import '../../lib/tools/bisection_core.dart';
import '../../lib/tools/chi_square_core.dart';
import '../../lib/tools/circle_equation_core.dart';
import '../../lib/tools/convolution_core.dart';
import '../../lib/tools/core_util.dart';
import '../../lib/tools/cuo_wei_xiang_jian_core.dart';
import '../../lib/tools/cycle_coloring_core.dart';
import '../../lib/tools/discrete_distribution_core.dart';
import '../../lib/tools/group_allocation_core.dart';
import '../../lib/tools/histogram_core.dart';
import '../../lib/tools/mixed_variance_core.dart';
import '../../lib/tools/plot_sample_core.dart';
import '../../lib/tools/regression_core.dart';
import '../../lib/tools/statistical_charts_core.dart';
import '../../lib/tools/symmetry_core.dart';
import '../../lib/tools/vector_normal_core.dart';

/// 顶层解析用例：尽量覆盖现有 test/expr_parse_test.dart 的形状。
const parseCases = <String>[
  '2',
  '2+3',
  '2x+1',
  '2*x+1',
  '2.5',
  '1e-3',
  '2.5e+2',
  'Sin[x]',
  'Log[2x+1]',
  'Integrate[x^2, x]',
  'Sin[]',
  '{{1,2},{3,4}}',
  '{{1, 2}, {3, 4}}',
  'x^2',
  '1/3',
  '1/(x+1)',
  '(x+1)',
  '2(x+1)',
  '{n, 1, Infinity}',
  'Sum[f, {n, 1, Infinity}]',
  'Integrate[Null, x]',
  'Integrate[x^2, {x, 0, 1}]',
  'Product[f, {n, 1, m}]',
  'Limit[Sin[x]/x, x -> 0]',
  'x_',
  r'$ans',
  'a->b',
  'x==1',
  'f:=x',
  '-x^2',
  '2^3^2',
  // 失败用例：位置必须一致
  '2+',
  '2@3',
  '(1+2',
  'Sin[1,2',
];

const solutionCases = <String>[
  '{{x->-1},{x->1}}',
  '{x->-1}',
  'x->-1',
  'x->1/2',
  '{x->Sqrt[2]}',
  '{x->Root[f,1]}',
  '{ x -> -1 }',
  '{x->1,y->2}',
  '{{x->1,y->2},{x->3,y->4}}',
  '{}',
  // 认不出来 → null
  '{{x->1},y->2}',
  '{2x->1}',
  '{f[x]->1}',
  '{{x->1}',
  '{x->1}}',
  '1/2',
  '{{1,2},{3,4}}',
];

const valueTexCases = <String>[
  '1/2',
  '-1/2',
  '2*3+4',
  'Sqrt[2]',
  'Pi',
  'E',
  'I',
  'Infinity',
  'Sin[Pi/2]',
  '2*(x+1)',
  '(x+1)^2',
  '{1,2}',
  'x_1',
  'Root[f,1]',
];

String kindOf(ExprNode node) => switch (node) {
      LitNode _ => 'Lit',
      FuncNode _ => 'Func',
      FracNode _ => 'Frac',
      PowNode _ => 'Pow',
      GroupNode _ => 'Group',
      BraceNode _ => 'Brace',
      BigOpNode _ => 'BigOp',
      PostfixNode _ => 'Postfix',
    };

List<SeqNode> slotsOf(ExprNode node) => switch (node) {
      FuncNode f => f.args,
      FracNode f => [f.num, f.den],
      PowNode p => [p.base, p.exp],
      GroupNode g => [g.inner],
      BraceNode b => [b.inner],
      BigOpNode b => [b.body, b.variable, b.lower, b.upper],
      PostfixNode p => [p.operand],
      LitNode _ => const <SeqNode>[],
    };

void walk(SeqNode seq, List<String> out) {
  out.add('Seq');
  for (final node in seq.children) {
    out.add(kindOf(node));
    for (final slot in slotsOf(node)) {
      walk(slot, out);
    }
  }
}

Map<String, Object?> parseCase(String input) {
  try {
    final tree = parseSymjaExpr(input);
    final kinds = <String>[];
    walk(tree, kinds);
    return <String, Object?>{
      'input': input,
      'ok': true,
      'symja': symjaOf(tree),
      'kinds': kinds,
    };
  } on ExprParseException catch (e) {
    return <String, Object?>{
      'input': input,
      'ok': false,
      'position': e.position,
      'message': e.message,
    };
  }
}

Map<String, Object?> solutionCase(String input) {
  final groups = parseSolutionRules(input);
  if (groups == null) {
    return <String, Object?>{'input': input, 'parsed': null};
  }
  return <String, Object?>{
    'input': input,
    'parsed': [
      for (final g in groups)
        <String, Object?>{
          'index': g.index,
          'assigns': [
            for (final a in g.assigns) [a.$1, a.$2],
          ],
        },
    ],
    'plain': [
      for (var i = 0; i < groups.length; i++) solutionPlainLine(groups, i),
    ],
    'tex': [
      for (var i = 0; i < groups.length; i++) solutionLineTex(groups, i),
    ],
  };
}

// ---------------------------------------------------------------------------
// ExprDoc（结构化编辑器）用例：把 test/expr_node_test.dart 的场景搬成
// 「操作脚本 + 每一步快照」。Kotlin 侧重放同一份脚本，逐步比对 symja / 光标 /
// 选区 / 上下限错误，所以期望值只在这里由 Dart 实现现场算出来。
// ---------------------------------------------------------------------------

Map<String, Object?> _ch(String c) => <String, Object?>{'op': 'insertChar', 'arg': c};
Map<String, Object?> _lit(String t) => <String, Object?>{'op': 'insertLit', 'text': t};
Map<String, Object?> _setCursor(List<List<int>> steps, int offset) =>
    <String, Object?>{'op': 'setCursor', 'steps': steps, 'offset': offset};
Map<String, Object?> _makeFunction(String name, [List<String> prefill = const []]) =>
    <String, Object?>{'op': 'makeFunction', 'name': name, 'prefill': prefill};
Map<String, Object?> _bigOp(String kind,
        {String variable = 'x', String lower = '', String upper = ''}) =>
    <String, Object?>{
      'op': 'makeBigOp',
      'kind': kind,
      'variable': variable,
      'lower': lower,
      'upper': upper,
    };

const _makePower = <String, Object?>{'op': 'makePower'};
const _makeFraction = <String, Object?>{'op': 'makeFraction'};
const _makeGroup = <String, Object?>{'op': 'makeGroup'};
const _makeBrace = <String, Object?>{'op': 'makeBrace'};
const _backspace = <String, Object?>{'op': 'backspace'};
const _nextArgument = <String, Object?>{'op': 'nextArgument'};
const _deleteSelection = <String, Object?>{'op': 'deleteSelection'};
const _clear = <String, Object?>{'op': 'clear'};

Map<String, Object?> _move(int dir) => <String, Object?>{'op': 'moveCursor', 'dir': dir};

Map<String, Object?> _insertPow(List<String> base, List<String> exp) =>
    <String, Object?>{'op': 'insertPow', 'base': base, 'exp': exp};

Map<String, Object?> _paste(List<String> texts) =>
    <String, Object?>{'op': 'insertNodesAtCursor', 'texts': texts};

Map<String, Object?> _selectNode(int index) =>
    <String, Object?>{'op': 'selectNodeAt', 'steps': const <List<int>>[], 'index': index};

Map<String, Object?> _selectNodeIn(List<List<int>> steps, int index) =>
    <String, Object?>{'op': 'selectNodeAt', 'steps': steps, 'index': index};

Map<String, Object?> _extendSelection(int index) => <String, Object?>{
      'op': 'extendSelectionTo',
      'steps': const <List<int>>[],
      'index': index,
    };

Map<String, Object?> _extendSelectionIn(List<List<int>> steps, int index) =>
    <String, Object?>{'op': 'extendSelectionTo', 'steps': steps, 'index': index};

Map<String, Object?> _pathJson(SlotPath p) => <String, Object?>{
      'steps': [
        for (final s in p.steps) [s.child, s.slot],
      ],
      'offset': p.offset,
    };

SlotPath _pathOf(Map<String, Object?> j) => SlotPath(
      [
        for (final raw in (j['steps'] as List))
          SlotStep((raw as List)[0] as int, raw[1] as int),
      ],
      // 选区操作的路径只关心槽本身，取不到 offset 时按 0 处理。
      (j['offset'] as int?) ?? 0,
    );

Map<String, Object?> _snapshot(ExprDoc d) {
  final s = d.selection;
  return <String, Object?>{
    'symja': d.toSymja(),
    'bounds': d.incompleteBoundsError,
    'cursor': _pathJson(d.cursor),
    'rootFocused': d.cursor.sameSlotAs(SlotPath.root),
    'selection': s == null
        ? null
        : <String, Object?>{
            'start': s.start,
            'end': s.end,
            'steps': [
              for (final step in s.path.steps) [step.child, step.slot],
            ],
          },
    'selectionText': d.selectionText,
  };
}

void _apply(ExprDoc d, Map<String, Object?> op) {
  final kind = op['op'] as String;
  if (kind == 'insertChar') {
    d.insertChar(op['arg'] as String);
  } else if (kind == 'insertLit') {
    d.insert(LitNode(op['text'] as String));
  } else if (kind == 'insertPow') {
    d.insert(PowNode(
      base: SeqNode([for (final t in (op['base'] as List)) LitNode(t as String)]),
      exp: SeqNode([for (final t in (op['exp'] as List)) LitNode(t as String)]),
    ));
  } else if (kind == 'makePower') {
    d.makePower();
  } else if (kind == 'makeFraction') {
    d.makeFraction();
  } else if (kind == 'makeGroup') {
    d.makeGroup();
  } else if (kind == 'makeBrace') {
    d.makeBrace();
  } else if (kind == 'makeFunction') {
    d.makeFunction(
      op['name'] as String,
      prefill: [for (final p in (op['prefill'] as List)) p as String],
    );
  } else if (kind == 'makeBigOp') {
    d.makeBigOp(
      op['kind'] as String,
      variable: op['variable'] as String,
      lower: op['lower'] as String,
      upper: op['upper'] as String,
    );
  } else if (kind == 'moveCursor') {
    d.moveCursor(op['dir'] as int);
  } else if (kind == 'backspace') {
    d.backspace();
  } else if (kind == 'nextArgument') {
    d.nextArgument();
  } else if (kind == 'setCursor') {
    d.cursor = _pathOf(op);
  } else if (kind == 'selectNodeAt') {
    d.selectNodeAt(_pathOf(op), op['index'] as int);
  } else if (kind == 'extendSelectionTo') {
    d.extendSelectionTo(_pathOf(op), op['index'] as int);
  } else if (kind == 'deleteSelection') {
    d.deleteSelection();
  } else if (kind == 'insertNodesAtCursor') {
    d.insertNodesAtCursor([
      for (final t in (op['texts'] as List)) LitNode(t as String),
    ]);
  } else if (kind == 'clear') {
    d.clear();
  } else {
    throw StateError('未知 op：$kind');
  }
}

Map<String, Object?> _docCase(String name, List<Map<String, Object?>> ops) {
  final d = ExprDoc();
  final snaps = <Map<String, Object?>>[];
  for (final op in ops) {
    _apply(d, op);
    snaps.add(_snapshot(d));
  }
  return <String, Object?>{'name': name, 'ops': ops, 'snapshots': snaps};
}

List<Map<String, Object?>> _exprDocCases() {
  final xPlusOne = [_ch('x'), _lit('+'), _ch('1')];
  return [
    // ------------------------------------------------------------ 插入与序列化
    _docCase('相邻节点直接拼接', [_lit('x'), _lit('+'), _ch('1')]),
    _docCase('数字键并入左边数字', [_ch('4'), _ch('2')]),
    _docCase('小数点也并入', [_ch('3'), _ch('.'), _ch('1'), _ch('4')]),
    _docCase('相邻字面量补乘号 xn', [_lit('x'), _lit('n')]),
    _docCase('相邻字面量补乘号 PiE', [_lit('Pi'), _lit('E')]),
    _docCase('字母后接数字补乘号', [_lit('x'), _ch('2')]),
    _docCase('数字后接字母保留 2x', [_ch('2'), _lit('x')]),
    _docCase('运算符两侧不补乘号', xPlusOne),
    _docCase('函数后接字母不补', [
      _makeFunction('Sin'),
      _ch('x'),
      _setCursor(const [], 1),
      _lit('y'),
    ]),
    _docCase('数字后字母不并入', [_ch('2'), _ch('x')]),
    _docCase('空槽序列化成 Null', [_clear]),
    // ------------------------------------------------------------ 大运算符上下限
    _docCase('不定积分不算没填完', [_bigOp('Integrate')]),
    _docCase('上下限都填', [_bigOp('Sum', variable: 'n', lower: '1', upper: '10')]),
    _docCase('只填下限', [_bigOp('Sum', variable: 'n', lower: '1')]),
    _docCase('只填上限', [_bigOp('Product', variable: 'k', upper: '5')]),
    _docCase('Limit 只要趋近值', [_bigOp('Limit', variable: 'x', lower: '0')]),
    _docCase('函数参数里的半成品', [
      _makeFunction('Sin'),
      _bigOp('Sum', variable: 'n', lower: '1'),
    ]),
    // ------------------------------------------------------------------ 幂
    _docCase('x 再按 ^', [_lit('x'), _makePower, _ch('2')]),
    _docCase('无底幂', [_makePower, _ch('2')]),
    _docCase('复合底加括号', [_insertPow(['x', '+', '1'], ['2'])]),
    _docCase('单字面量底不加括号', [_insertPow(['x'], ['2'])]),
    _docCase('括号内末尾按 ^', [
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _makePower,
      _ch('2'),
    ]),
    _docCase('括号内非末尾按 ^', [
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _setCursor(const [
        [0, 0]
      ], 1),
      _makePower,
      _ch('2'),
    ]),
    _docCase('空括号组不抬升', [_makeGroup, _makePower, _ch('2')]),
    _docCase('括号外按 ^', [_ch('x'), _lit('+'), _ch('1'), _makePower, _ch('2')]),
    _docCase('走出括号再按 ^', [
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _move(1),
      _makePower,
      _ch('2'),
    ]),
    // ---------------------------------------------------------------- 分式与括号
    _docCase('1 / 3', [_ch('1'), _makeFraction, _ch('3')]),
    _docCase('分母 x+1 加括号', [_ch('1'), _makeFraction, _ch('x'), _ch('+'), _ch('1')]),
    _docCase('括号分组', [_ch('2'), _ch('*'), _makeGroup, _ch('x'), _ch('+'), _ch('1')]),
    _docCase('括号内末尾按 /', [
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _makeFraction,
      _ch('2'),
    ]),
    _docCase('括号内先打 1 再按 /', [_makeGroup, _ch('1'), _makeFraction, _ch('2')]),
    _docCase('空括号里按 /', [_makeGroup, _makeFraction]),
    _docCase('括号外按 /', [_ch('x'), _lit('+'), _ch('1'), _makeFraction, _ch('2')]),
    _docCase('括号外整组当分子', [
      _ch('2'),
      _lit('*'),
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _move(1),
      _makeFraction,
      _ch('2'),
    ]),
    // ------------------------------------------------------------------ 函数模板
    _docCase('prefill 空槽，光标在第一个槽', [
      _makeFunction('Integrate', ['', 'x']),
      _ch('x'),
    ]),
    _docCase('填出 Integrate[x^2, x]', [
      _makeFunction('Integrate', ['', 'x']),
      _ch('x'),
      _makePower,
      _ch('2'),
    ]),
    _docCase('无参模板 Sin', [_makeFunction('Sin'), _ch('x')]),
    _docCase('逗号切下一个参数', [_makeFunction('f'), _ch('1'), _nextArgument, _ch('2')]),
    _docCase('根号空模板', [_makeFunction('Sqrt'), _ch('2')]),
    // -------------------------------------------------------------------- 退格
    _docCase('删掉左边字面量', [_lit('1'), _lit('2'), _backspace]),
    _docCase('最左边退格无效', [_lit('1'), _setCursor(const [], 0), _backspace]),
    _docCase('数字逐位删', [_ch('1'), _ch('2'), _ch('3'), _backspace, _backspace]),
    _docCase('空槽里退格回父槽并删模板', [
      _makeFunction('Integrate', ['', 'x']),
      _backspace,
    ]),
    _docCase('左边未填完模板先进去', [
      _makeFunction('Integrate', ['', 'x']),
      _setCursor(const [], 1),
      _backspace,
      _backspace,
    ]),
    _docCase('参数填完时不误删模板', [
      _makeFunction('Sin'),
      _ch('x'),
      _setCursor(const [
        [0, 0]
      ], 1),
      _backspace,
    ]),
    _docCase('左边填完的模板整个删', [
      _makeFunction('Integrate', ['', 'x']),
      _ch('x'),
      _setCursor(const [], 1),
      _backspace,
    ]),
    _docCase('括号内幂退格删幂留括号', [
      _makeGroup,
      _ch('x'),
      _lit('+'),
      _ch('1'),
      _makePower,
      _backspace,
    ]),
    _docCase('指数没填幂整个删', [_makeGroup, _ch('x'), _makePower, _backspace]),
    // ---------------------------------------------------------------- 光标路径
    _docCase('分式插入后光标在分母槽', [_makeFraction]),
    _docCase('函数插入后光标在参数槽', [_makeFunction('Sin'), _ch('x')]),
    _docCase('打一个字后仍在根槽', [_ch('x')]),
    // -------------------------------------------------------------- 选区与剪切
    _docCase('选中一个节点', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _selectNode(0),
    ]),
    _docCase('扩展选区向右', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _selectNode(1),
      _extendSelection(3),
    ]),
    _docCase('扩展选区向左', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _selectNode(3),
      _extendSelection(0),
    ]),
    _docCase('剪切整段', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _selectNode(0),
      _extendSelection(3),
      _deleteSelection,
    ]),
    _docCase('只删中间一段', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _setCursor(const [], 0),
      _selectNode(1),
      _extendSelection(2),
      _deleteSelection,
    ]),
    _docCase('有选区时退格等于剪切', [
      _ch('2'),
      _lit('x'),
      _lit('+'),
      _ch('1'),
      _selectNode(1),
      _extendSelection(2),
      _backspace,
    ]),
    _docCase('无选区退格老行为', [_ch('2'), _lit('x'), _lit('+'), _ch('1'), _backspace]),
    _docCase('粘贴进函数参数', [
      _makeFunction('Log'),
      _paste(['2', 'x', '+', '1']),
    ]),
    _docCase('跨槽扩展被忽略', [
      _makeFunction('Log'),
      _selectNode(0),
      _extendSelectionIn(const [
        [0, 0]
      ], 0),
    ]),
    // -------------------------------------------------------------------- 矩阵
    _docCase('花括号键造括号', [_makeBrace, _ch('1')]),
    _docCase('花括号里打逗号', [_makeBrace, _ch('1'), _lit(','), _ch('2')]),
    // -------------------------------------------------------------------- clear
    _docCase('清空回根槽', [_makeFunction('Integrate', ['', 'x']), _clear]),
  ];
}

// ---------------------------------------------------------------------------
// 工具纯计算用例：输入 → 输出结构 / 数值。
//
// 每个工具至少三组：正常值、边界（0 / 空 / 单点）、非法输入。非法用例把
// Dart 侧的中文错误原文写进 golden，Kotlin 断言同一句话 —— 校验文案也是契约。
// ---------------------------------------------------------------------------

Map<String, Object?> _toolCase(
  String name,
  Map<String, Object?> input,
  Map<String, Object?> Function() run,
) {
  try {
    return <String, Object?>{
      'name': name,
      'input': input,
      'ok': true,
      'result': run(),
    };
  } on ToolInputException catch (e) {
    return <String, Object?>{
      'name': name,
      'input': input,
      'ok': false,
      'error': e.message,
    };
  }
}

Map<String, Object?> _toolCases() => <String, Object?>{
      'histogram': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'a': 0.0,
            'd': 1.0,
            'frequencies': <double>[0.2, 0.5, 0.3],
            'percentile': 0.75,
          },
          () => computeHistogram(
            a: 0,
            d: 1,
            frequencies: const <double>[0.2, 0.5, 0.3],
            percentile: 0.75,
          ).toJson(),
        ),
        _toolCase(
          'single-bin',
          <String, Object?>{
            'a': -1.0,
            'd': 0.5,
            'frequencies': <double>[1.0],
          },
          () => computeHistogram(
            a: -1,
            d: 0.5,
            frequencies: const <double>[1],
          ).toJson(),
        ),
        _toolCase(
          'bad-sum',
          <String, Object?>{
            'a': 0.0,
            'd': 1.0,
            'frequencies': <double>[0.5, 0.4],
          },
          () => computeHistogram(
            a: 0,
            d: 1,
            frequencies: const <double>[0.5, 0.4],
          ).toJson(),
        ),
        _toolCase(
          'zero-width',
          <String, Object?>{
            'a': 0.0,
            'd': 0.0,
            'frequencies': <double>[1.0],
          },
          () => computeHistogram(
            a: 0,
            d: 0,
            frequencies: const <double>[1],
          ).toJson(),
        ),
      ],
      'regression': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'x': <double>[1, 2, 3, 4],
            'y': <double>[2, 4, 5, 8],
          },
          () => computeRegression(
            x: const <double>[1, 2, 3, 4],
            y: const <double>[2, 4, 5, 8],
          ).toJson(),
        ),
        _toolCase(
          'two-points',
          <String, Object?>{
            'x': <double>[0, 2],
            'y': <double>[1, 3],
          },
          () => computeRegression(
            x: const <double>[0, 2],
            y: const <double>[1, 3],
          ).toJson(),
        ),
        _toolCase(
          'x-all-same',
          <String, Object?>{
            'x': <double>[1, 1, 1],
            'y': <double>[1, 2, 3],
          },
          () => computeRegression(
            x: const <double>[1, 1, 1],
            y: const <double>[1, 2, 3],
          ).toJson(),
        ),
        _toolCase(
          'length-mismatch',
          <String, Object?>{
            'x': <double>[1, 2],
            'y': <double>[1],
          },
          () => computeRegression(
            x: const <double>[1, 2],
            y: const <double>[1],
          ).toJson(),
        ),
        _toolCase(
          'all-equal-float',
          <String, Object?>{
            'x': <double>[0.1, 0.1, 0.1],
            'y': <double>[1, 2, 3],
          },
          () => computeRegression(
            x: const <double>[0.1, 0.1, 0.1],
            y: const <double>[1, 2, 3],
          ).toJson(),
        ),
        _toolCase(
          'large-scale-overflow-guard',
          <String, Object?>{
            'x': <double>[1e150, 2e150, 3e150],
            'y': <double>[1e150, 2e150, 3.1e150],
          },
          () => computeRegression(
            x: const <double>[1e150, 2e150, 3e150],
            y: const <double>[1e150, 2e150, 3.1e150],
          ).toJson(),
        ),
      ],
      'chiSquare': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'a': 10.0, 'b': 20.0, 'c': 30.0, 'd': 40.0},
          () => computeChiSquare(a: 10, b: 20, c: 30, d: 40).toJson(),
        ),
        _toolCase(
          'zero-cells',
          <String, Object?>{'a': 0.0, 'b': 5.0, 'c': 5.0, 'd': 0.0},
          () => computeChiSquare(a: 0, b: 5, c: 5, d: 0).toJson(),
        ),
        _toolCase(
          'empty-row',
          <String, Object?>{'a': 0.0, 'b': 0.0, 'c': 5.0, 'd': 5.0},
          () => computeChiSquare(a: 0, b: 0, c: 5, d: 5).toJson(),
        ),
      ],
      'mixedVariance': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'sizes': <double>[10, 20],
            'means': <double>[2, 4],
            'variances': <double>[1, 4],
          },
          () => computeMixedVariance(
            sizes: const <double>[10, 20],
            means: const <double>[2, 4],
            variances: const <double>[1, 4],
          ).toJson(),
        ),
        _toolCase(
          'single-group',
          <String, Object?>{
            'sizes': <double>[5],
            'means': <double>[3],
            'variances': <double>[2],
          },
          () => computeMixedVariance(
            sizes: const <double>[5],
            means: const <double>[3],
            variances: const <double>[2],
          ).toJson(),
        ),
        _toolCase(
          'empty',
          <String, Object?>{
            'sizes': <double>[],
            'means': <double>[],
            'variances': <double>[],
          },
          () => computeMixedVariance(
            sizes: const <double>[],
            means: const <double>[],
            variances: const <double>[],
          ).toJson(),
        ),
        _toolCase(
          'length-mismatch',
          <String, Object?>{
            'sizes': <double>[1, 2],
            'means': <double>[3],
            'variances': <double>[4, 5],
          },
          () => computeMixedVariance(
            sizes: const <double>[1, 2],
            means: const <double>[3],
            variances: const <double>[4, 5],
          ).toJson(),
        ),
      ],
      'statisticalCharts': <Map<String, Object?>>[
        _toolCase(
          'bar',
          <String, Object?>{
            'type': 'bar',
            'rows': <List<String>>[
              <String>['A', '10'],
              <String>['B', '20'],
              <String>['C', '30'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'bar',
            rows: const <List<String>>[
              <String>['A', '10'],
              <String>['B', '20'],
              <String>['C', '30'],
            ],
          ).toJson(),
        ),
        _toolCase(
          'pie-zero-total',
          <String, Object?>{
            'type': 'pie',
            'rows': <List<String>>[
              <String>['A', '0'],
              <String>['B', '0'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'pie',
            rows: const <List<String>>[
              <String>['A', '0'],
              <String>['B', '0'],
            ],
          ).toJson(),
        ),
        _toolCase(
          'pie-normal',
          <String, Object?>{
            'type': 'pie',
            'rows': <List<String>>[
              <String>['A', '10'],
              <String>['B', '20'],
              <String>['C', '30'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'pie',
            rows: const <List<String>>[
              <String>['A', '10'],
              <String>['B', '20'],
              <String>['C', '30'],
            ],
          ).toJson(),
        ),
        _toolCase(
          'pie-negative',
          <String, Object?>{
            'type': 'pie',
            'rows': <List<String>>[
              <String>['A', '-1'],
              <String>['B', '2'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'pie',
            rows: const <List<String>>[
              <String>['A', '-1'],
              <String>['B', '2'],
            ],
          ).toJson(),
        ),
        _toolCase(
          'radar-two-points',
          <String, Object?>{
            'type': 'radar',
            'rows': <List<String>>[
              <String>['A', '1'],
              <String>['B', '2'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'radar',
            rows: const <List<String>>[
              <String>['A', '1'],
              <String>['B', '2'],
            ],
          ).toJson(),
        ),
        _toolCase(
          'non-numeric',
          <String, Object?>{
            'type': 'bar',
            'rows': <List<String>>[
              <String>['A', 'x'],
            ],
          },
          () => computeStatisticalCharts(
            type: 'bar',
            rows: const <List<String>>[
              <String>['A', 'x'],
            ],
          ).toJson(),
        ),
      ],
      'binomial': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'n': 4, 'p': 1 / 3},
          () => computeBinomial(n: 4, p: 1 / 3).toJson(),
        ),
        _toolCase(
          'n-zero',
          <String, Object?>{'n': 0, 'p': 0.5},
          () => computeBinomial(n: 0, p: 0.5).toJson(),
        ),
        _toolCase(
          'p-zero',
          <String, Object?>{'n': 5, 'p': 0.0},
          () => computeBinomial(n: 5, p: 0).toJson(),
        ),
        _toolCase(
          'p-out-of-range',
          <String, Object?>{'n': 4, 'p': 1.5},
          () => computeBinomial(n: 4, p: 1.5).toJson(),
        ),
        _toolCase(
          'negative-n',
          <String, Object?>{'n': -1, 'p': 0.5},
          () => computeBinomial(n: -1, p: 0.5).toJson(),
        ),
        _toolCase(
          'n-too-large',
          <String, Object?>{'n': 100001, 'p': 0.5},
          () => computeBinomial(n: 100001, p: 0.5).toJson(),
        ),
      ],
      'hypergeometric': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'total': 10, 'good': 4, 'draw': 3},
          () => computeHypergeometric(total: 10, good: 4, draw: 3).toJson(),
        ),
        _toolCase(
          'draw-zero',
          <String, Object?>{'total': 10, 'good': 4, 'draw': 0},
          () => computeHypergeometric(total: 10, good: 4, draw: 0).toJson(),
        ),
        _toolCase(
          'no-good-items',
          <String, Object?>{'total': 10, 'good': 0, 'draw': 3},
          () => computeHypergeometric(total: 10, good: 0, draw: 3).toJson(),
        ),
        _toolCase(
          'bad-total',
          <String, Object?>{'total': 1, 'good': 0, 'draw': 0},
          () => computeHypergeometric(total: 1, good: 0, draw: 0).toJson(),
        ),
        _toolCase(
          'good-over-total',
          <String, Object?>{'total': 10, 'good': 11, 'draw': 3},
          () => computeHypergeometric(total: 10, good: 11, draw: 3).toJson(),
        ),
        _toolCase(
          'total-too-large',
          <String, Object?>{'total': 100001, 'good': 0, 'draw': 0},
          () => computeHypergeometric(total: 100001, good: 0, draw: 0).toJson(),
        ),
        _toolCase(
          'max-total',
          <String, Object?>{'total': 100000, 'good': 50000, 'draw': 1},
          () => computeHypergeometric(total: 100000, good: 50000, draw: 1).toJson(),
        ),
      ],
      'bisection': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 0.0001,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 1,
            b: 2,
            tolerance: 0.0001,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'endpoint-root',
          <String, Object?>{
            'coefficients': <double>[-1, 1],
            'a': 1.0,
            'b': 3.0,
            'tolerance': 1e-6,
            'maxIterations': 50,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-1, 1], x),
            a: 1,
            b: 3,
            tolerance: 1e-6,
            maxIterations: 50,
          ).toJson(),
        ),
        _toolCase(
          'wide-tolerance',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 10.0,
            'maxIterations': 5,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 1,
            b: 2,
            tolerance: 10,
            maxIterations: 5,
          ).toJson(),
        ),
        _toolCase(
          'same-sign',
          <String, Object?>{
            'coefficients': <double>[1, 0, 1],
            'a': -1.0,
            'b': 1.0,
            'tolerance': 1e-4,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[1, 0, 1], x),
            a: -1,
            b: 1,
            tolerance: 1e-4,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'bad-interval',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 2.0,
            'b': 1.0,
            'tolerance': 1e-4,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 2,
            b: 1,
            tolerance: 1e-4,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'zero-tolerance',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 0.0,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 1,
            b: 2,
            tolerance: 0,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'small-scale-coefficients',
          <String, Object?>{
            'coefficients': <double>[-2e-6, 0.0, 1e-6],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 0.0001,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2e-6, 0, 1e-6], x),
            a: 1,
            b: 2,
            tolerance: 0.0001,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'tiny-opposite-sign',
          <String, Object?>{
            'coefficients': <double>[-0.3e-200, 1e-200],
            'a': 0.0,
            'b': 1.0,
            'tolerance': 1e-12,
            'maxIterations': 100,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-0.3e-200, 1e-200], x),
            a: 0,
            b: 1,
            tolerance: 1e-12,
            maxIterations: 100,
          ).toJson(),
        ),
        _toolCase(
          'max-iterations-too-large',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 0.0001,
            'maxIterations': 100001,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 1,
            b: 2,
            tolerance: 0.0001,
            maxIterations: 100001,
          ).toJson(),
        ),
        _toolCase(
          'max-iterations-upper-bound',
          <String, Object?>{
            'coefficients': <double>[-2, -1, 0, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 0.0001,
            'maxIterations': 100000,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-2, -1, 0, 1], x),
            a: 1,
            b: 2,
            tolerance: 0.0001,
            maxIterations: 100000,
          ).toJson(),
        ),
        _toolCase(
          'interior-exact-root',
          <String, Object?>{
            'coefficients': <double>[-1.5, 1],
            'a': 1.0,
            'b': 2.0,
            'tolerance': 1e-6,
            'maxIterations': 50,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-1.5, 1], x),
            a: 1,
            b: 2,
            tolerance: 1e-6,
            maxIterations: 50,
          ).toJson(),
        ),
        _toolCase(
          'large-same-sign-endpoints',
          <String, Object?>{
            'coefficients': <double>[-1.5e308, 1],
            'a': 1e308,
            'b': 1.7e308,
            'tolerance': 1e-6,
            'maxIterations': 1000,
          },
          () => computeBisection(
            f: (x) => evalPolynomial(const <double>[-1.5e308, 1], x),
            a: 1e308,
            b: 1.7e308,
            tolerance: 1e-6,
            maxIterations: 1000,
          ).toJson(),
        ),
      ],
      'vectorNormal': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'ax': 1.0, 'ay': 0.0, 'az': 0.0,
            'bx': 0.0, 'by': 1.0, 'bz': 0.0,
            'cx': 0.0, 'cy': 0.0, 'cz': 1.0,
          },
          () => computeVectorNormal(
            const VectorPoint3(1, 0, 0),
            const VectorPoint3(0, 1, 0),
            const VectorPoint3(0, 0, 1),
          ).toJson(),
        ),
        _toolCase(
          'fractional',
          <String, Object?>{
            'ax': 0.0, 'ay': 0.0, 'az': 0.0,
            'bx': 0.5, 'by': 0.0, 'bz': 0.0,
            'cx': 0.0, 'cy': 0.25, 'cz': 0.0,
          },
          () => computeVectorNormal(
            const VectorPoint3(0, 0, 0),
            const VectorPoint3(0.5, 0, 0),
            const VectorPoint3(0, 0.25, 0),
          ).toJson(),
        ),
        _toolCase(
          'collinear',
          <String, Object?>{
            'ax': 0.0, 'ay': 0.0, 'az': 0.0,
            'bx': 1.0, 'by': 1.0, 'bz': 0.0,
            'cx': 2.0, 'cy': 2.0, 'cz': 0.0,
          },
          () => computeVectorNormal(
            const VectorPoint3(0, 0, 0),
            const VectorPoint3(1, 1, 0),
            const VectorPoint3(2, 2, 0),
          ).toJson(),
        ),
        _toolCase(
          'duplicate-point',
          <String, Object?>{
            'ax': 1.0, 'ay': 2.0, 'az': 3.0,
            'bx': 1.0, 'by': 2.0, 'bz': 3.0,
            'cx': 4.0, 'cy': 5.0, 'cz': 6.0,
          },
          () => computeVectorNormal(
            const VectorPoint3(1, 2, 3),
            const VectorPoint3(1, 2, 3),
            const VectorPoint3(4, 5, 6),
          ).toJson(),
        ),
        _toolCase(
          'duplicate-bc',
          <String, Object?>{
            'ax': 1.0, 'ay': 2.0, 'az': 3.0,
            'bx': 4.0, 'by': 5.0, 'bz': 6.0,
            'cx': 4.0, 'cy': 5.0, 'cz': 6.0,
          },
          () => computeVectorNormal(
            const VectorPoint3(1, 2, 3),
            const VectorPoint3(4, 5, 6),
            const VectorPoint3(4, 5, 6),
          ).toJson(),
        ),
      ],
      'convolution': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{
            'xValues': <double>[0, 1],
            'xProbabilities': <double>[0.5, 0.5],
            'yValues': <double>[0, 1, 2],
            'yProbabilities': <double>[1 / 3, 1 / 3, 1 / 3],
            // 页面层（Symja 精确分数）逐行输入的原始文本；批次 9e 的
            // ToolParityBatch9eTest 用它们重放卷积输出行并逐项与 result 对齐。
            'xValuesRaw': <String>['0', '1'],
            'xProbabilitiesRaw': <String>['1/2', '1/2'],
            'yValuesRaw': <String>['0', '1', '2'],
            'yProbabilitiesRaw': <String>['1/3', '1/3', '1/3'],
          },
          () => computeConvolution(
            xValues: const <double>[0, 1],
            xProbabilities: const <double>[0.5, 0.5],
            yValues: const <double>[0, 1, 2],
            yProbabilities: const <double>[1 / 3, 1 / 3, 1 / 3],
          ).toJson(),
        ),
        _toolCase(
          'single-point',
          <String, Object?>{
            'xValues': <double>[2],
            'xProbabilities': <double>[1],
            'yValues': <double>[3],
            'yProbabilities': <double>[1],
            'xValuesRaw': <String>['2'],
            'xProbabilitiesRaw': <String>['1'],
            'yValuesRaw': <String>['3'],
            'yProbabilitiesRaw': <String>['1'],
          },
          () => computeConvolution(
            xValues: const <double>[2],
            xProbabilities: const <double>[1],
            yValues: const <double>[3],
            yProbabilities: const <double>[1],
          ).toJson(),
        ),
        _toolCase(
          'bad-sum',
          <String, Object?>{
            'xValues': <double>[0, 1],
            'xProbabilities': <double>[0.5, 0.4],
            'yValues': <double>[0, 1],
            'yProbabilities': <double>[0.5, 0.5],
            'xValuesRaw': <String>['0', '1'],
            'xProbabilitiesRaw': <String>['1/2', '2/5'],
            'yValuesRaw': <String>['0', '1'],
            'yProbabilitiesRaw': <String>['1/2', '1/2'],
          },
          () => computeConvolution(
            xValues: const <double>[0, 1],
            xProbabilities: const <double>[0.5, 0.4],
            yValues: const <double>[0, 1],
            yProbabilities: const <double>[0.5, 0.5],
          ).toJson(),
        ),
        _toolCase(
          'large-values-distinct',
          <String, Object?>{
            'xValues': <double>[1e12, 1e12 + 1],
            'xProbabilities': <double>[0.5, 0.5],
            'yValues': <double>[0],
            'yProbabilities': <double>[1],
            'xValuesRaw': <String>['1000000000000', '1000000000001'],
            'xProbabilitiesRaw': <String>['1/2', '1/2'],
            'yValuesRaw': <String>['0'],
            'yProbabilitiesRaw': <String>['1'],
          },
          () => computeConvolution(
            xValues: const <double>[1e12, 1e12 + 1],
            xProbabilities: const <double>[0.5, 0.5],
            yValues: const <double>[0],
            yProbabilities: const <double>[1],
          ).toJson(),
        ),
        _toolCase(
          'negative-probability',
          <String, Object?>{
            'xValues': <double>[0, 1],
            'xProbabilities': <double>[-0.5, 1.5],
            'yValues': <double>[0, 1],
            'yProbabilities': <double>[0.5, 0.5],
            'xValuesRaw': <String>['0', '1'],
            'xProbabilitiesRaw': <String>['-1/2', '3/2'],
            'yValuesRaw': <String>['0', '1'],
            'yProbabilitiesRaw': <String>['1/2', '1/2'],
          },
          () => computeConvolution(
            xValues: const <double>[0, 1],
            xProbabilities: const <double>[-0.5, 1.5],
            yValues: const <double>[0, 1],
            yProbabilities: const <double>[0.5, 0.5],
          ).toJson(),
        ),
      ],
      'circleEquation': <Map<String, Object?>>[
        _toolCase(
          'unit-circle',
          <String, Object?>{
            'x1': 1.0, 'y1': 0.0,
            'x2': 0.0, 'y2': 1.0,
            'x3': -1.0, 'y3': 0.0,
          },
          () => computeCircleEquation(
            x1: 1, y1: 0, x2: 0, y2: 1, x3: -1, y3: 0,
          ).toJson(),
        ),
        _toolCase(
          'right-triangle',
          <String, Object?>{
            'x1': 0.0, 'y1': 0.0,
            'x2': 2.0, 'y2': 0.0,
            'x3': 0.0, 'y3': 2.0,
          },
          () => computeCircleEquation(
            x1: 0, y1: 0, x2: 2, y2: 0, x3: 0, y3: 2,
          ).toJson(),
        ),
        _toolCase(
          'fractional',
          <String, Object?>{
            'x1': 0.5, 'y1': 0.0,
            'x2': 0.0, 'y2': 0.5,
            'x3': -0.5, 'y3': 0.0,
          },
          () => computeCircleEquation(
            x1: 0.5, y1: 0, x2: 0, y2: 0.5, x3: -0.5, y3: 0,
          ).toJson(),
        ),
        _toolCase(
          'collinear',
          <String, Object?>{
            'x1': 0.0, 'y1': 0.0,
            'x2': 1.0, 'y2': 1.0,
            'x3': 2.0, 'y3': 2.0,
          },
          () => computeCircleEquation(
            x1: 0, y1: 0, x2: 1, y2: 1, x3: 2, y3: 2,
          ).toJson(),
        ),
        _toolCase(
          'far-from-origin',
          <String, Object?>{
            'x1': 1e6, 'y1': 0.0,
            'x2': 1e6, 'y2': 1.0,
            'x3': 1e6 - 1, 'y3': 0.0,
          },
          () => computeCircleEquation(
            x1: 1e6, y1: 0, x2: 1e6, y2: 1, x3: 1e6 - 1, y3: 0,
          ).toJson(),
        ),
      ],
      'symmetry': <Map<String, Object?>>[
        _toolCase(
          'point-about-line',
          <String, Object?>{
            'mode': 0,
            'x': 1.0, 'y': 0.0,
            'lineA': 1.0, 'lineB': 0.0, 'lineC': 0.0,
          },
          () => computePointAboutLine(
            x: 1, y: 0, lineA: 1, lineB: 0, lineC: 0,
          ).toJson(),
        ),
        _toolCase(
          'line-about-point',
          <String, Object?>{
            'mode': 1,
            'x': 2.0, 'y': 3.0,
            'lineA': 1.0, 'lineB': 0.0, 'lineC': 0.0,
          },
          () => computeLineAboutPoint(
            lineA: 1, lineB: 0, lineC: 0, x: 2, y: 3,
          ).toJson(),
        ),
        _toolCase(
          'line-about-line',
          <String, Object?>{
            'mode': 2,
            'p': 1.0, 'q': -1.0, 'r': 0.0,
            'axisA': 0.0, 'axisB': 1.0, 'axisC': 0.0,
          },
          () => computeLineAboutLine(
            p: 1, q: -1, r: 0, axisA: 0, axisB: 1, axisC: 0,
          ).toJson(),
        ),
        _toolCase(
          'degenerate-axis',
          <String, Object?>{
            'mode': 0,
            'x': 1.0, 'y': 2.0,
            'lineA': 0.0, 'lineB': 0.0, 'lineC': 1.0,
          },
          () => computePointAboutLine(
            x: 1, y: 2, lineA: 0, lineB: 0, lineC: 1,
          ).toJson(),
        ),
        _toolCase(
          'tiny-line-coefficients',
          <String, Object?>{
            'mode': 0,
            'x': 1.0, 'y': 2.0,
            'lineA': 1e-13, 'lineB': 0.0, 'lineC': 0.0,
          },
          () => computePointAboutLine(
            x: 1, y: 2, lineA: 1e-13, lineB: 0, lineC: 0,
          ).toJson(),
        ),
      ],
      'cycleColoring': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'n': 5, 'k': 3},
          () => computeCycleColoring(n: 5, k: 3).toJson(),
        ),
        _toolCase(
          'one-color',
          <String, Object?>{'n': 3, 'k': 1},
          () => computeCycleColoring(n: 3, k: 1).toJson(),
        ),
        _toolCase(
          'two-color-even',
          <String, Object?>{'n': 4, 'k': 2},
          () => computeCycleColoring(n: 4, k: 2).toJson(),
        ),
        _toolCase(
          'invalid-n',
          <String, Object?>{'n': 2, 'k': 3},
          () => computeCycleColoring(n: 2, k: 3).toJson(),
        ),
        _toolCase(
          'invalid-k',
          <String, Object?>{'n': 5, 'k': 0},
          () => computeCycleColoring(n: 5, k: 0).toJson(),
        ),
        _toolCase(
          'overflow-k',
          <String, Object?>{'n': 40, 'k': 4},
          () => computeCycleColoring(n: 40, k: 4).toJson(),
        ),
        _toolCase(
          'two-colors-large-n',
          <String, Object?>{'n': 63, 'k': 2},
          () => computeCycleColoring(n: 63, k: 2).toJson(),
        ),
      ],
      'groupAllocation': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'n': 5, 'k': 3},
          () => computeGroupAllocation(n: 5, k: 3).toJson(),
        ),
        _toolCase(
          'all-singleton',
          <String, Object?>{'n': 4, 'k': 4},
          () => computeGroupAllocation(n: 4, k: 4).toJson(),
        ),
        _toolCase(
          'k-greater-than-n',
          <String, Object?>{'n': 3, 'k': 5},
          () => computeGroupAllocation(n: 3, k: 5).toJson(),
        ),
        _toolCase(
          'invalid-n',
          <String, Object?>{'n': 0, 'k': 2},
          () => computeGroupAllocation(n: 0, k: 2).toJson(),
        ),
        _toolCase(
          'invalid-k',
          <String, Object?>{'n': 3, 'k': 0},
          () => computeGroupAllocation(n: 3, k: 0).toJson(),
        ),
        _toolCase(
          'ways-overflow',
          <String, Object?>{'n': 20, 'k': 10},
          () => computeGroupAllocation(n: 20, k: 10).toJson(),
        ),
      ],
      'cuoWeiXiangJian': <Map<String, Object?>>[
        _toolCase(
          'normal',
          <String, Object?>{'a': 1.0, 'b': 0.0, 'q': 2.0, 'm': 0},
          () => computeCuoWeiXiangJian(
            a: 1, b: 0, q: 2, m: 0,
          ).toJson(),
        ),
        _toolCase(
          'zero-sequence',
          <String, Object?>{'a': 0.0, 'b': 0.0, 'q': 2.0, 'm': 0},
          () => computeCuoWeiXiangJian(
            a: 0, b: 0, q: 2, m: 0,
          ).toJson(),
        ),
        _toolCase(
          'fraction-q',
          <String, Object?>{'a': 1.0, 'b': 1.0, 'q': 0.5, 'm': 1},
          () => computeCuoWeiXiangJian(
            a: 1, b: 1, q: 0.5, m: 1,
          ).toJson(),
        ),
        _toolCase(
          'invalid-q-one',
          <String, Object?>{'a': 1.0, 'b': 1.0, 'q': 1.0, 'm': 0},
          () => computeCuoWeiXiangJian(
            a: 1, b: 1, q: 1, m: 0,
          ).toJson(),
        ),
        _toolCase(
          'exponent-too-large',
          <String, Object?>{'a': 1.0, 'b': 0.0, 'q': 2.0, 'm': 1024},
          () => computeCuoWeiXiangJian(
            a: 1, b: 0, q: 2, m: 1024,
          ).toJson(),
        ),
        _toolCase(
          'zero-sequence-large-exponent',
          <String, Object?>{'a': 0.0, 'b': 0.0, 'q': 2.0, 'm': 1024},
          () => computeCuoWeiXiangJian(
            a: 0, b: 0, q: 2, m: 1024,
          ).toJson(),
        ),
      ],
    };

// ---------------------------------------------------------------------------
// 批次 4：绘图采样（显函数 / 参数方程 / 断点抬笔 / 裁剪 / 闭合）
// ---------------------------------------------------------------------------

Map<String, Object?> _plotCase(
  String name,
  Map<String, Object?> input,
  Map<String, Object?> Function() run,
) {
  try {
    return <String, Object?>{
      'name': name,
      'input': input,
      'ok': true,
      'result': run(),
    };
  } on ToolInputException catch (e) {
    return <String, Object?>{
      'name': name,
      'input': input,
      'ok': false,
      'error': e.message,
    };
  }
}

List<Object?> _encNums(List<double> xs) =>
    <Object?>[for (final v in xs) plotNumber(v)];

Map<String, Object?> _plotCases() => <String, Object?>{
      'planExplicit': <Map<String, Object?>>[
        _plotCase(
          'normal',
          <String, Object?>{
            'expr': 'x^2', 'from': -10.0, 'to': 10.0, 'perUnit': 60.0,
          },
          () => planExplicitRequest(
            expr: 'x^2', from: -10, to: 10, perUnit: 60,
          ),
        ),
        _plotCase(
          'narrow-clamped-min',
          <String, Object?>{
            'expr': 'Sin[x]', 'from': 0.0, 'to': 0.001, 'perUnit': 60.0,
          },
          () => planExplicitRequest(
            expr: 'Sin[x]', from: 0, to: 0.001, perUnit: 60,
          ),
        ),
        _plotCase(
          'wide-clamped-max',
          <String, Object?>{
            'expr': 'x', 'from': -50.0, 'to': 50.0, 'perUnit': 60.0,
          },
          () => planExplicitRequest(
            expr: 'x', from: -50, to: 50, perUnit: 60,
          ),
        ),
        _plotCase(
          'invalid-expr',
          <String, Object?>{
            'expr': '   ', 'from': 0.0, 'to': 1.0, 'perUnit': 60.0,
          },
          () => planExplicitRequest(
            expr: '   ', from: 0, to: 1, perUnit: 60,
          ),
        ),
        _plotCase(
          'invalid-range',
          <String, Object?>{
            'expr': 'x', 'from': 1.0, 'to': 1.0, 'perUnit': 60.0,
          },
          () => planExplicitRequest(
            expr: 'x', from: 1, to: 1, perUnit: 60,
          ),
        ),
        _plotCase(
          'invalid-per-unit',
          <String, Object?>{
            'expr': 'x', 'from': 0.0, 'to': 1.0, 'perUnit': 0.0,
          },
          () => planExplicitRequest(
            expr: 'x', from: 0, to: 1, perUnit: 0,
          ),
        ),
      ],
      'explicit': <Map<String, Object?>>[
        _plotCase(
          'normal',
          <String, Object?>{
            'ys': _encNums(<double>[0.0, 1.0, 4.0, 9.0]),
            'from': 0.0,
            'to': 3.0,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: const <double>[0, 1, 4, 9], from: 0, to: 3,
          )),
        ),
        _plotCase(
          'nan-break',
          <String, Object?>{
            'ys': _encNums(<double>[1.0, 2.0, double.nan, 4.0, 5.0]),
            'from': 0.0,
            'to': 4.0,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: <double>[1, 2, double.nan, 4, 5], from: 0, to: 4,
          )),
        ),
        _plotCase(
          'infinity-break',
          <String, Object?>{
            'ys': _encNums(<double>[
              1.0, double.infinity, double.negativeInfinity, 2.0,
            ]),
            'from': 0.0,
            'to': 3.0,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: <double>[1, double.infinity, double.negativeInfinity, 2],
            from: 0,
            to: 3,
          )),
        ),
        _plotCase(
          'narrow',
          <String, Object?>{
            'ys': _encNums(<double>[0.0, 1.0, 4.0]),
            'from': 1.0,
            'to': 1.0001,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: const <double>[0, 1, 4], from: 1, to: 1.0001,
          )),
        ),
        _plotCase(
          'clipped-y',
          <String, Object?>{
            'ys': _encNums(<double>[-4.0, -1.0, 1.0, 4.0]),
            'from': 0.0,
            'to': 3.0,
            'yMin': -2.0,
            'yMax': 2.0,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: const <double>[-4, -1, 1, 4],
            from: 0,
            to: 3,
            yMin: -2,
            yMax: 2,
          )),
        ),
        _plotCase(
          'invalid-too-few',
          <String, Object?>{
            'ys': _encNums(<double>[1.0]),
            'from': 0.0,
            'to': 1.0,
          },
          () => plotSeriesJson(buildExplicitSeries(
            ys: const <double>[1], from: 0, to: 1,
          )),
        ),
      ],
      'planParametric': <Map<String, Object?>>[
        _plotCase(
          'normal',
          <String, Object?>{
            'xExpr': 'Cos[t]',
            'yExpr': 'Sin[t]',
            'tMinRaw': '0',
            'tMaxRaw': '6.3',
            'stepRaw': '0.1',
          },
          () => planParametricRequest(
            xExpr: 'Cos[t]',
            yExpr: 'Sin[t]',
            tMinRaw: '0',
            tMaxRaw: '6.3',
            stepRaw: '0.1',
          ).toJson(),
        ),
        _plotCase(
          'narrow-step-clamped-min',
          <String, Object?>{
            'xExpr': 't',
            'yExpr': 't',
            'tMinRaw': '0',
            'tMaxRaw': '0.0001',
            'stepRaw': '0.0001',
          },
          () => planParametricRequest(
            xExpr: 't',
            yExpr: 't',
            tMinRaw: '0',
            tMaxRaw: '0.0001',
            stepRaw: '0.0001',
          ).toJson(),
        ),
        _plotCase(
          'invalid-empty-expr',
          <String, Object?>{
            'xExpr': '',
            'yExpr': 'Sin[t]',
            'tMinRaw': '0',
            'tMaxRaw': '1',
            'stepRaw': '0.1',
          },
          () => planParametricRequest(
            xExpr: '',
            yExpr: 'Sin[t]',
            tMinRaw: '0',
            tMaxRaw: '1',
            stepRaw: '0.1',
          ).toJson(),
        ),
        _plotCase(
          'invalid-parse',
          <String, Object?>{
            'xExpr': 'Cos[t]',
            'yExpr': 'Sin[t]',
            'tMinRaw': 'abc',
            'tMaxRaw': '1',
            'stepRaw': '0.1',
          },
          () => planParametricRequest(
            xExpr: 'Cos[t]',
            yExpr: 'Sin[t]',
            tMinRaw: 'abc',
            tMaxRaw: '1',
            stepRaw: '0.1',
          ).toJson(),
        ),
        _plotCase(
          'invalid-range',
          <String, Object?>{
            'xExpr': 'Cos[t]',
            'yExpr': 'Sin[t]',
            'tMinRaw': '2',
            'tMaxRaw': '1',
            'stepRaw': '0.1',
          },
          () => planParametricRequest(
            xExpr: 'Cos[t]',
            yExpr: 'Sin[t]',
            tMinRaw: '2',
            tMaxRaw: '1',
            stepRaw: '0.1',
          ).toJson(),
        ),
        _plotCase(
          'invalid-step',
          <String, Object?>{
            'xExpr': 'Cos[t]',
            'yExpr': 'Sin[t]',
            'tMinRaw': '0',
            'tMaxRaw': '1',
            'stepRaw': '0',
          },
          () => planParametricRequest(
            xExpr: 'Cos[t]',
            yExpr: 'Sin[t]',
            tMinRaw: '0',
            tMaxRaw: '1',
            stepRaw: '0',
          ).toJson(),
        ),
        _plotCase(
          'invalid-nonfinite',
          <String, Object?>{
            'xExpr': 'Cos[t]',
            'yExpr': 'Sin[t]',
            'tMinRaw': '0',
            'tMaxRaw': 'Infinity',
            'stepRaw': '0.1',
          },
          () => planParametricRequest(
            xExpr: 'Cos[t]',
            yExpr: 'Sin[t]',
            tMinRaw: '0',
            tMaxRaw: 'Infinity',
            stepRaw: '0.1',
          ).toJson(),
        ),
      ],
      'parametric': <Map<String, Object?>>[
        _plotCase(
          'circle-closed',
          <String, Object?>{
            'xs': _encNums(<double>[2.0, 0.0, -2.0, 0.0, 2.0]),
            'ys': _encNums(<double>[0.0, 1.0, 0.0, -1.0, 0.0]),
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: const <double>[2, 0, -2, 0, 2],
            ys: const <double>[0, 1, 0, -1, 0],
          )),
        ),
        _plotCase(
          'nan-break',
          <String, Object?>{
            'xs': _encNums(<double>[1.0, 0.5, double.nan, -0.5, -1.0]),
            'ys': _encNums(<double>[0.0, 0.5, 0.0, -0.5, 0.0]),
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: <double>[1, 0.5, double.nan, -0.5, -1],
            ys: const <double>[0, 0.5, 0, -0.5, 0],
          )),
        ),
        _plotCase(
          'infinity-break',
          <String, Object?>{
            'xs': _encNums(<double>[0.0, 1.0, double.infinity, 0.0]),
            'ys': _encNums(<double>[0.0, 1.0, 2.0, double.negativeInfinity]),
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: <double>[0, 1, double.infinity, 0],
            ys: <double>[0, 1, 2, double.negativeInfinity],
          )),
        ),
        _plotCase(
          'narrow-open',
          <String, Object?>{
            'xs': _encNums(<double>[0.0, 1e-12, 3e-12]),
            'ys': _encNums(<double>[0.0, 1e-12, 0.0]),
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: const <double>[0, 1e-12, 3e-12],
            ys: const <double>[0, 1e-12, 0],
          )),
        ),
        _plotCase(
          'clipped-rect',
          <String, Object?>{
            'xs': _encNums(<double>[1.0, 0.0, -1.0, 0.0, 1.0]),
            'ys': _encNums(<double>[0.0, 1.0, 0.0, -1.0, 0.0]),
            'xMin': -0.5,
            'xMax': 0.5,
            'yMin': -0.5,
            'yMax': 0.5,
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: const <double>[1, 0, -1, 0, 1],
            ys: const <double>[0, 1, 0, -1, 0],
            xMin: -0.5,
            xMax: 0.5,
            yMin: -0.5,
            yMax: 0.5,
          )),
        ),
        _plotCase(
          'invalid-empty',
          <String, Object?>{
            'xs': <Object?>[],
            'ys': <Object?>[],
          },
          () => plotSeriesJson(buildParametricSeries(
            xs: const <double>[], ys: const <double>[],
          )),
        ),
      ],
    };

// ------------------------------------------------------------------ 批次 5：控制台

Map<String, Object?> _suggestionJson(ConsoleSuggestion s) =>
    <String, Object?>{
      'name': s.name,
      'desc': s.desc,
      'template': s.template,
      'cursorOffset': s.cursorOffset,
      'aliases': s.aliases,
      'ignoreCase': s.ignoreCase,
    };

Map<String, Object?>? _planJson(ConsoleCommandPlan? p) {
  if (p == null) return null;
  return <String, Object?>{
    'commandName': p.command.name,
    'op': p.op.name,
    'input': p.input,
    'token': p.token,
    'args': p.args,
    'varName': p.varName,
    'expr': p.expr,
    'digits': p.digits,
    'evalExpr': p.evalExpr,
    'text': p.text,
    'error': p.error,
  };
}

Map<String, Object?> _consoleCases() {
  const suggestionInputs = <({String text, int cursor})>[
    (text: 'pl', cursor: 2),
    (text: 'Expa', cursor: 4),
    (text: 'zzz', cursor: 3),
    (text: '', cursor: 0),
    (text: '   ', cursor: 3),
    (text: 'vars', cursor: 4),
    (text: 'plot si', cursor: 7),
    (text: 'cl', cursor: 2),
    (text: 'clear', cursor: 5),
    (text: 'S', cursor: 1),
    (text: 'sin', cursor: 3),
    (text: '绝对值', cursor: 3),
  ];

  final suggestions = <Map<String, Object?>>[];
  for (final c in suggestionInputs) {
    final items = consoleSuggestionsFor(c.text, c.cursor);
    suggestions.add(<String, Object?>{
      'text': c.text,
      'cursor': c.cursor,
      'query': consoleQueryToken(c.text, c.cursor),
      'suggestions': items.map(_suggestionJson).toList(),
    });
  }

  ConsoleSuggestion findSuggestion(String text, int cursor, String name) =>
      consoleSuggestionsFor(
        text,
        cursor,
      ).firstWhere((s) => s.name == name);

  final pickSpecs = <({String text, int cursor, String name})>[
    (text: 'pl', cursor: 2, name: 'plot'),
    (text: 'pl x', cursor: 2, name: 'plot'),
    (text: 'Expa', cursor: 4, name: 'Expand'),
    (text: 'sin', cursor: 3, name: 'Sin'),
  ];
  final picks = <Map<String, Object?>>[];
  for (final p in pickSpecs) {
    final s = findSuggestion(p.text, p.cursor, p.name);
    final r = applyConsoleSuggestion(p.text, p.cursor, s);
    picks.add(<String, Object?>{
      'text': p.text,
      'cursor': p.cursor,
      'suggestion': _suggestionJson(s),
      'resultText': r.text,
      'resultCursor': r.cursor,
    });
  }

  // 逐条搬自 test/console_n_args_test.dart。
  const nArgCases = <List<String>>[
    ['1/3', '15'],
    ['Sin[1]', '+', 'Cos[1]', '8'],
    ['{1,', '2,', '3}', '10'],
    ['Sin[1]', '+', '2'],
    ['1', '+', '2'],
    ['5'],
    ['2', '*', 'Pi'],
    ['1/3', '1.5'],
    ['x', '-5'],
    ['{1,', '2', '3'],
    ['Sin[1,', '2'],
    <String>[],
  ];
  final nArgs = <Map<String, Object?>>[];
  for (final args in nArgCases) {
    final r = parseNArgs(args);
    nArgs.add(<String, Object?>{
      'args': args,
      'expr': r.expr,
      'digits': r.digits,
    });
  }

  final commandSpecs = <({
    String input,
    List<String> typed,
    List<({String name, String value})> vars,
  })>[
    (input: 'help', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: '?', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'cls', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'cls foo', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'clear', typed: const <String>[], vars: const <({String name, String value})>[]),
    (
      input: 'clear a',
      typed: const <String>[],
      vars: const <({String name, String value})>[],
    ),
    (input: 'reset', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'history', typed: const ['1+1', 'help'], vars: const <({String name, String value})>[]),
    (input: 'history', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'vars', typed: const <String>[], vars: const <({String name, String value})>[]),
    (
      input: 'vars',
      typed: const <String>[],
      vars: const <({String name, String value})>[
        (name: 'a', value: '42'),
        (name: 'b', value: 'x^2'),
      ],
    ),
    (input: 'plot x^2', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'plot', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'N 1/3 15', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'N Sin[1] + 2', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'N', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'mcp', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'settings', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'x+1', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'Help', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: 'plotx', typed: const <String>[], vars: const <({String name, String value})>[]),
    (input: '  help  ', typed: const <String>[], vars: const <({String name, String value})>[]),
  ];
  final commandPlans = <Map<String, Object?>>[
    for (final c in commandSpecs)
      <String, Object?>{
        'input': c.input,
        'typed': c.typed,
        'vars': [
          for (final v in c.vars) <String, Object?>{'name': v.name, 'value': v.value},
        ],
        'plan': _planJson(
          planConsoleCommand(c.input, typed: c.typed, vars: c.vars),
        ),
      },
  ];

  final helpSections = <Map<String, Object?>>[
    for (final section in kConsoleHelpSections)
      <String, Object?>{
        'title': section.title,
        'items': [
          for (final item in section.items)
            if (item is ConsoleHelpCommand)
              <String, Object?>{
                'kind': 'command',
                'syntax': item.syntax,
                'desc': item.desc,
                'hint': item.hint,
                'template': consoleHelpTemplate(item.syntax),
              }
            else
              <String, Object?>{
                'kind': 'note',
                'text': (item as ConsoleHelpNote).text,
              },
        ],
      },
  ];

  const normalizeInputs = <String>[
    'expand[x]',
    'Expand[x]',
    '2expand[x]',
    'f[x_] := expand[x]',
    'expand[x] = 1',
    'n[1]',
    'Sin[expand[x]]',
    'plot expand[x]',
  ];
  final normalize = <Map<String, Object?>>[];
  for (final input in normalizeInputs) {
    final (expr, note) = normalizeFunctionCase(input);
    normalize.add(<String, Object?>{
      'input': input,
      'expr': expr,
      'note': note,
    });
  }

  return <String, Object?>{
    'maxSuggestions': kConsoleMaxSuggestions,
    'defaultNDigits': kDefaultNDigits,
    'commands': [
      for (final c in kConsoleCommands)
        <String, Object?>{
          'name': c.name,
          'usage': c.usage,
          'desc': c.desc,
          'template': c.template,
          'aliases': c.aliases,
        },
    ],
    'suggestions': suggestions,
    'picks': picks,
    'nArgs': nArgs,
    'commandPlans': commandPlans,
    'helpSections': helpSections,
    'normalize': normalize,
  };
}

/// 批次 6：更新检查的语义版本比较。
///
/// 用例逐条搬自 `test/update_check_test.dart` 的「版本号比较」分组，
/// 并补上预发布数字段的多位数/前导零/多段与大小写前缀边界；期望值由 Dart
/// 的唯一实现 `lib/update_check_core.dart` 现场算出，Kotlin 侧逐条重放。
Map<String, Object?> _updateCases() {
  const pairs = <List<String>>[
    // 原测试：v 前缀、空白、构建号忽略
    ['v1.2.3', '1.2.3'],
    ['  V1.2.3  ', '1.2.3'],
    ['1.0.0+5', '1.0.0'],
    ['v1.2.0+13', '1.2.0+12'],
    // 原测试：主次修订按数字比较，缺失段按 0
    ['1.10.0', '1.9.9'],
    ['1.0', '1.0.1'],
    ['1.0', '1.0.0'],
    // 原测试：同一 base 的 prerelease 按段号递增
    ['1.2.0-beta.4', '1.2.0-beta.5'],
    ['1.2.0-beta.5', '1.2.0-beta.4'],
    // 原测试：正式版大于同 base 的 prerelease
    ['1.2.0-beta.5', '1.2.0'],
    ['1.2.0', '1.2.0-beta.5'],
    // 原测试：prerelease 前缀相同则段数少的更小
    ['1.2.0-beta.4', '1.2.0-beta.4.1'],
    ['1.2.0-beta.4.1', '1.2.0-beta.4'],
    // 原测试：数字段 < 非数字段，非数字段按 ASCII
    ['1.0.0-1', '1.0.0-alpha'],
    ['1.0.0-alpha', '1.0.0-beta'],
    ['1.0.0-beta', '1.0.0-rc.1'],
    // 原测试：无法解析的段按 0，不抛异常
    ['', '0.0.0'],
    ['x.y.z', '0.0.0'],
    ['1.2.0-', '1.2.0'],
    // 补充边界：数字段按数值（10 > 5）、前导零、数字 < 非数字反向、标识含 '-'
    ['1.2.0-beta.10', '1.2.0-beta.5'],
    ['1.2.0-beta.05', '1.2.0-beta.5'],
    ['1.0.0-1', '1.0.0-2'],
    ['1.0.0-2', '1.0.0-alpha'],
    ['1.0.0-x-y', '1.0.0-x-z'],
    ['1.2.0-alpha', '1.2.0-alpha.1'],
    ['1.2.0-alpha.1', '1.2.0-alpha'],
  ];
  return <String, Object?>{
    'releasesUri':
        'https://api.github.com/repos/nonvioce/Someone-s-calculator/releases',
    'releasesPage':
        'https://github.com/nonvioce/Someone-s-calculator/releases',
    'compareVersions': [
      for (final pair in pairs)
        <String, Object?>{
          'a': pair[0],
          'b': pair[1],
          'result': compareVersions(pair[0], pair[1]),
        },
    ],
  };
}

/// MCP 工具契约（批次 7）。
///
/// Flutter 侧没有独立的 Dart 工具表：唯一权威定义在
/// `android/app/src/main/java/com/nonvioce/cal/McpServer.java` 的
/// `tools.put(tool("...", ...))`，`MainActivity.kt` 的 `MCP_TOOLS` 是它的镜像。
/// 这里用 Dart 脚本直接解析这两份 Flutter 源码生成 JSON（不手抄名称），
/// 并交叉校验两份清单顺序/内容一致；原生 Kotlin 侧断言 tools/list 与之一致。
Map<String, Object?> _mcpCases() {
  final serverFile = File(
    '../android/app/src/main/java/com/nonvioce/cal/McpServer.java',
  );
  final mainFile = File(
    '../android/app/src/main/kotlin/com/nonvioce/cal/MainActivity.kt',
  );
  if (!serverFile.existsSync() || !mainFile.existsSync()) {
    throw StateError(
      '找不到 Flutter 侧 MCP 定义（需在 parity/ 目录下执行）：'
      '${serverFile.path} / ${mainFile.path}',
    );
  }
  final serverSrc = serverFile.readAsStringSync();
  final toolMatches = RegExp(
    r'tools\.put\(tool\("([^"]+)"',
  ).allMatches(serverSrc).map((m) => m.group(1)!).toList();
  if (toolMatches.isEmpty) {
    throw StateError('未从 McpServer.java 解析到工具定义');
  }

  final mainSrc = mainFile.readAsStringSync();
  final blockMatch = RegExp(
    r'MCP_TOOLS\s*=\s*listOf\(([\s\S]*?)\)',
  ).firstMatch(mainSrc);
  if (blockMatch == null) {
    throw StateError('未从 MainActivity.kt 解析到 MCP_TOOLS');
  }
  final mirror = RegExp(
    r'"([^"]+)"',
  ).allMatches(blockMatch.group(1)!).map((m) => m.group(1)!).toList();
  if (toolMatches.join(',') != mirror.join(',')) {
    throw StateError(
      'McpServer.java 与 MainActivity.kt 的工具清单不一致：'
      '$toolMatches vs $mirror',
    );
  }

  String constOf(String name) {
    final m = RegExp('$name\\s*=\\s*"([^"]+)"').firstMatch(serverSrc);
    if (m == null) throw StateError('McpServer.java 缺少常量 $name');
    return m.group(1)!;
  }

  return <String, Object?>{
    'source':
        'android/app/src/main/java/com/nonvioce/cal/McpServer.java'
        ' + MainActivity.kt',
    'protocolVersion': constOf('PROTOCOL_VERSION'),
    'serverName': constOf('SERVER_NAME'),
    'serverVersion': constOf('SERVER_VERSION'),
    'tools': toolMatches,
  };
}

void main() {
  final exprDoc = _exprDocCases();
  final golden = <String, Object?>{
    'version': 2,
    'generatedBy': 'dart run bin/generate_golden.dart',
    'source': 'lib/expr_node.dart + lib/expr_parse.dart + lib/solution_rules.dart',
    'parse': parseCases.map(parseCase).toList(),
    'solutions': solutionCases.map(solutionCase).toList(),
    'valueTex': [
      for (final v in valueTexCases)
        <String, Object?>{'input': v, 'tex': symjaValueToTex(v)},
    ],
    'exprDoc': exprDoc,
    'tools': _toolCases(),
    'plot': _plotCases(),
    'console': _consoleCases(),
    'update': _updateCases(),
    'mcp': _mcpCases(),
    'functions': buildFunctionCatalog(),
    // 光标「槽身份」语义：== 比完整位置，sameSlotAs 只比槽。
    'slotPath': <Map<String, Object?>>[
      <String, Object?>{
        'a': <String, Object?>{'steps': const <List<int>>[], 'offset': 0},
        'b': <String, Object?>{'steps': const <List<int>>[], 'offset': 3},
        'sameSlot': true,
        'equal': false,
      },
      <String, Object?>{
        'a': <String, Object?>{'steps': const [
          [0, 0]
        ], 'offset': 1},
        'b': <String, Object?>{'steps': const [
          [0, 1]
        ], 'offset': 1},
        'sameSlot': false,
        'equal': false,
      },
    ],
  };

  Directory('build').createSync(recursive: true);
  File('build/golden.json')
      .writeAsStringSync(const JsonEncoder.withIndent('  ').convert(golden));
  stdout.writeln('wrote build/golden.json');
}
