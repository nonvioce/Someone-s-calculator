// 从 Dart 的**唯一实现源**生成 golden JSON。
//
// 运行：cd parity && dart run bin/generate_golden.dart
// 输出：parity/build/golden.json
//
// Kotlin 侧 app/src/test/.../ParityGoldenTest.kt 读同一份 JSON 逐条断言。
// 这里刻意用相对导入 `../../lib/*.dart`：仓库里只有一份实现，不复制、不改写。
import 'dart:convert';
import 'dart:io';

import '../../lib/expr_node.dart';
import '../../lib/expr_parse.dart';
import '../../lib/solution_rules.dart';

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
    _docCase('空槽序列化成 Null', const []),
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
