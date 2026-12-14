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

void main() {
  final golden = <String, Object?>{
    'version': 1,
    'generatedBy': 'dart run bin/generate_golden.dart',
    'source': 'lib/expr_node.dart + lib/expr_parse.dart + lib/solution_rules.dart',
    'parse': parseCases.map(parseCase).toList(),
    'solutions': solutionCases.map(solutionCase).toList(),
    'valueTex': [
      for (final v in valueTexCases)
        <String, Object?>{'input': v, 'tex': symjaValueToTex(v)},
    ],
  };

  Directory('build').createSync(recursive: true);
  File('build/golden.json')
      .writeAsStringSync(const JsonEncoder.withIndent('  ').convert(golden));
  stdout.writeln('wrote build/golden.json');
}
