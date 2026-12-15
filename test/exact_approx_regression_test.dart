// 批次 3 回归：精确值 + 近似值双输出不能被 core 的 double 化吃掉。
//
// 批次 2 把 7 个统计工具改成只显示 12 位小数的近似值，分数/根式的精确形式丢失。
// 这里直接钉住工具层共用的 exactAndApprox：对 1/3、sqrt(2)/2 这类输入，
// 必须同时产出「精确串」和「近似串」两条输出。
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/symja.dart';
import 'package:cal/tools/tool_kit.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const symja = MethodChannel('com.nonvioce.cal/symja');

  final replies = <String, String>{
    'Rationalize[1/3]': '1/3',
    'Rationalize[Sqrt[2]/2]': 'Sqrt[2]/2',
  };

  setUp(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, (call) async {
      final expr = '${call.arguments['expr']}';
      String text;
      if (replies.containsKey(expr)) {
        text = replies[expr]!;
      } else if (expr.startsWith('N[Round[Rationalize[1/3]')) {
        text = '0.333333333333333';
      } else if (expr.startsWith('N[Round[Rationalize[Sqrt[2]/2]')) {
        text = '0.707106781186548';
      } else {
        text = expr;
      }
      return <String, dynamic>{
        'ok': true,
        'text': text,
        'tex': null,
        'ms': 1,
      };
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, null);
  });

  Future<void> expectBoth(String input, String exact, String approx) async {
    final session = SymjaSession()..approximateDigits = 15;
    final outputs = await exactAndApprox(session, '值', input);
    final texts = outputs
        .whereType<ToolText>()
        .map((o) => '${o.label}|${o.text}')
        .toList();
    expect(
      outputs.length,
      2,
      reason: '$input 必须同时给精确与近似两条，实际：$texts',
    );
    expect(texts, contains('值|$exact'));
    expect(texts, contains('值（近似）|$approx'));
  }

  test('Dart：1/3 同时给出精确串与近似串', () async {
    await expectBoth('1/3', '1/3', '0.333333333333333');
  });

  test('Dart：sqrt(2)/2 同时给出精确串与近似串', () async {
    await expectBoth('Sqrt[2]/2', 'Sqrt[2]/2', '0.707106781186548');
  });
}
