// 参数方程绘图的默认值 / 预设必须是 Symja 认的写法。
//
// 回归点：默认值和预设原本全是 `cos(t)` / `sin(t)` —— Symja 大小写敏感、
// 参数用方括号，小写的 `cos` 是未知符号，采样全 NaN，图永远是
// 「没有可绘制的有限点」。这里把通道 mock 掉，只看真正送进内核的表达式。
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/symja.dart';
import 'package:cal/tools/parametric_plotter.dart';

void main() {
  const symja = MethodChannel('com.nonvioce.cal/symja');
  final samples = <String>[];

  setUp(() {
    samples.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, (call) async {
      if (call.method == 'sample') {
        samples.add('${call.arguments['expr']}');
        return <String, dynamic>{
          'ok': true,
          'ys': <double>[0.0, 1.0, 0.0],
          'ms': 1,
        };
      }
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, null);
  });

  Future<void> pumpPage(WidgetTester tester) async {
    await tester.pumpWidget(
      ChangeNotifierProvider<SymjaSession>(
        create: (_) => SymjaSession(),
        child: const MaterialApp(home: ParametricPlotterPage()),
      ),
    );
    await tester.pumpAndSettle();
  }

  /// 小写函数名 + 圆括号在 Symja 里是「未知符号」，采样必然全 NaN。
  void expectNoLowercaseTrig(Iterable<String> exprs) {
    for (final e in exprs) {
      expect(
        RegExp(r'\b(sin|cos|tan)\s*\(').hasMatch(e),
        isFalse,
        reason: '表达式 $e 用了 Symja 不认的小写写法',
      );
    }
  }

  testWidgets('默认值是 Cos[t] / Sin[t]，不是 cos(t) / sin(t)', (tester) async {
    await pumpPage(tester);

    expect(samples, containsAll(<String>['Cos[t]', 'Sin[t]']));
    expectNoLowercaseTrig(samples);
  });

  testWidgets('四个预设送进内核的都是大写方括号写法', (tester) async {
    await pumpPage(tester);

    for (final (label, x, y) in <(String, String, String)>[
      ('椭圆', '2*Cos[t]', 'Sin[t]'),
      ('螺旋线', 't*Cos[t]', 't*Sin[t]'),
      ('抛物线', 't', 't^2'),
      ('心形线', '2*Cos[t]-Cos[2*t]', '2*Sin[t]-Sin[2*t]'),
    ]) {
      samples.clear();
      await tester.tap(find.widgetWithText(ActionChip, label));
      await tester.pumpAndSettle();

      expect(samples, containsAll(<String>[x, y]), reason: '预设「$label」不对');
      expectNoLowercaseTrig(samples);
    }
  });

  testWidgets('提示文案也用 Symja 写法', (tester) async {
    // 先把默认值清掉，hintText 才会在树里渲染成 Text。
    await pumpPage(tester);
    for (final f in find.byType(TextField).evaluate()) {
      final w = f.widget as TextField;
      w.controller!.clear();
    }
    await tester.pump();

    expect(find.text('例如 Cos[t]、t^2'), findsOneWidget);
    expect(find.text('例如 Sin[t]、t^3'), findsOneWidget);
  });
}
