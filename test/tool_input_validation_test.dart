// 工具页的输入校验：ocr 查出的那批「静默算错」。
//
// 回归点：这些输入原来都能一路算到底，界面上给的是负概率、ComplexInfinity、
// 0/0 之类的垃圾结果，用户看不出是输入不合法。这里只钉「该报错就报错」，
// 真正的算式仍然全部交给 Symja —— 通道被 mock 掉，断言看的是校验有没有拦住。
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/symja.dart';
import 'package:cal/tools/binomial_distribution.dart';
import 'package:cal/tools/bisection_method.dart';
import 'package:cal/tools/hypergeometric_distribution.dart';
import 'package:cal/tools/cuo_wei_xiang_jian.dart';
import 'package:cal/tools/histogram.dart';
import 'package:cal/tools/mixed_variance.dart';
import 'package:cal/tools/symmetry.dart';

void main() {
  const symja = MethodChannel('com.nonvioce.cal/symja');

  /// 每条用例自己决定「这条表达式该回什么」。
  late String Function(String expr) reply;

  setUp(() {
    reply = (_) => 'True';
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, (call) async {
      final expr = '${call.arguments['expr']}';
      return <String, dynamic>{
        'ok': true,
        'text': reply(expr),
        'tex': null,
        'ms': 1,
      };
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, null);
  });

  Future<void> pump(WidgetTester tester, Widget page) async {
    await tester.pumpWidget(
      ChangeNotifierProvider<SymjaSession>(
        create: (_) => SymjaSession(),
        child: MaterialApp(home: page),
      ),
    );
    await tester.pumpAndSettle();
  }

  /// 按界面顺序给输入框填值。
  Future<void> fill(WidgetTester tester, List<String> values) async {
    final fields = find.byType(TextField);
    for (var i = 0; i < values.length; i++) {
      await tester.enterText(fields.at(i), values[i]);
    }
    await tester.pumpAndSettle();
  }

  Future<void> run(WidgetTester tester) async {
    await tester.tap(find.widgetWithText(FilledButton, '计算'));
    await tester.pumpAndSettle();
  }

  testWidgets('二项分布：p = 2 被拦下（否则会算出负概率）', (tester) async {
    reply = (_) => 'False';
    await pump(tester, const BinomialDistributionPage());
    await fill(tester, ['4', '2']);
    await run(tester);

    expect(find.textContaining('成功概率 p 必须在 0 到 1 之间'), findsOneWidget);
  });

  testWidgets('二项分布：p = 1/3 放行', (tester) async {
    reply = (_) => 'True';
    await pump(tester, const BinomialDistributionPage());
    await fill(tester, ['4', '1/3']);
    await run(tester);

    expect(find.textContaining('成功概率 p 必须在'), findsNothing);
  });

  testWidgets('二项分布：n > 100000 被拦下（与 core 上限对齐）', (tester) async {
    final exprs = <String>[];
    reply = (expr) {
      exprs.add(expr);
      return 'True';
    };
    await pump(tester, const BinomialDistributionPage());
    await fill(tester, ['100001', '1/3']);
    await run(tester);

    expect(find.textContaining('试验次数 n 过大（上限 100000）'), findsOneWidget);
    // 必须在校验阶段就返回，不能先下发大 Table 再报错。
    expect(exprs.where((e) => e.contains('Table[')), isEmpty);
  });

  testWidgets('二项分布：n > 2000 跳过精确分数列，只算数值表', (tester) async {
    final exprs = <String>[];
    final list200 = '{${List.filled(200, '0').join(',')}}';
    reply = (expr) {
      exprs.add(expr);
      if (expr.contains('N[Table[')) return list200;
      if (expr.contains('Table[')) return list200;
      return 'True';
    };
    await pump(tester, const BinomialDistributionPage());
    await fill(tester, ['2001', '1/3']);
    await run(tester);

    // 精确分数列被跳过（否则 3^2001 分母会产出数 MB 文本）。
    expect(
      exprs.where((e) =>
          e.startsWith('Rationalize[') && e.contains('Table[')),
      isEmpty,
    );
    // 数值列仍然计算前 200 项。
    expect(
      exprs.any((e) => e.contains('N[Table[Binomial[n,i]') &&
          e.contains('{i,0,199}')),
      isTrue,
    );
  });

  testWidgets('二项分布：n = 300 时 Table 只算前 200 项', (tester) async {
    final exprs = <String>[];
    final list200 = '{${List.filled(200, '1/2').join(',')}}';
    reply = (expr) {
      exprs.add(expr);
      if (expr.startsWith('Rationalize[With')) return list200;
      if (expr.contains('N[Table[')) return list200;
      return 'True';
    };
    await pump(tester, const BinomialDistributionPage());
    await fill(tester, ['300', '1/3']);
    await run(tester);

    final tables = exprs.where((e) => e.contains('Table[')).toList();
    expect(tables, isNotEmpty);
    expect(tables.every((e) => e.contains('{i,0,199}')), isTrue);
    expect(exprs.any((e) => e.contains('{i,0,300}')), isFalse);
    // 截断提示卡必须出现，且截断后不渲染「概率分布」图表。
    await tester.scrollUntilVisible(
      find.textContaining('仅显示前 200 项'),
      1000,
      scrollable: find.byType(Scrollable).first,
      maxScrolls: 200,
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('仅显示前 200 项'), findsOneWidget);
    // 再往下拖一段，若截断后误挂图表此时会被懒构建出来。
    await tester.drag(find.byType(Scrollable).first, const Offset(0, -800));
    await tester.pumpAndSettle();
    expect(find.text('概率分布'), findsNothing);
  });

  testWidgets('超几何分布：N > 100000 被拦下（与 core 上限对齐）', (tester) async {
    final exprs = <String>[];
    reply = (expr) {
      exprs.add(expr);
      return 'True';
    };
    await pump(tester, const HypergeometricDistributionPage());
    await fill(tester, ['100001', '0', '0']);
    await run(tester);

    expect(find.textContaining('总数 N 过大（上限 100000）'), findsOneWidget);
    expect(exprs.where((e) => e.contains('Table[')), isEmpty);
  });

  testWidgets('超几何分布：支撑区间 251 项时 Table 只算前 200 项', (tester) async {
    final exprs = <String>[];
    final list200 = '{${List.filled(200, '1/2').join(',')}}';
    reply = (expr) {
      exprs.add(expr);
      if (expr.contains('Max[0,kk-(nn-mm)]]')) return '0';
      if (expr.contains('Table[')) return list200;
      return 'True';
    };
    await pump(tester, const HypergeometricDistributionPage());
    await fill(tester, ['500', '250', '250']);
    await run(tester);

    final tables = exprs.where((e) => e.contains('Table[')).toList();
    expect(tables, isNotEmpty);
    expect(tables.every((e) => e.contains('{j, 0, 199}')), isTrue);
    expect(exprs.any((e) => e.contains('{j, 0, 250}')), isFalse);
    await tester.scrollUntilVisible(
      find.textContaining('仅显示前 200 项'),
      1000,
      scrollable: find.byType(Scrollable).first,
      maxScrolls: 200,
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('仅显示前 200 项'), findsOneWidget);
    await tester.drag(find.byType(Scrollable).first, const Offset(0, -800));
    await tester.pumpAndSettle();
    expect(find.text('概率分布'), findsNothing);
  });

  testWidgets('错位相减：公比 q = 1 被拦下（公式要除以 q−1）', (tester) async {
    reply = (_) => 'True'; // Equal[vq,1] 判成 True
    await pump(tester, const CuoWeiXiangJianPage());
    await fill(tester, ['2', '1', '1', '1']);
    await run(tester);

    expect(find.textContaining('公比 q 不能等于 1'), findsOneWidget);
  });

  testWidgets('对称变换：A = B = 0 被拦下（那不是一条直线）', (tester) async {
    reply = (_) => 'True'; // And[Equal[A,0], Equal[B,0]] 判成 True
    await pump(tester, const SymmetryPage());
    // 模式 0 的输入顺序：点 x、点 y、直线 A、直线 B、直线 C
    await fill(tester, ['1', '2', '0', '0', '1']);
    await run(tester);

    expect(find.textContaining('A 和 B 不能同时为 0'), findsOneWidget);
  });

  testWidgets('直方图：百分位数填 2 被拦下（单位是比例，不是百分数）',
      (tester) async {
    reply = (_) => 'False';
    await pump(tester, const HistogramPage());
    await fill(tester, ['0', '1', '0.5 0.5', '2']);
    await run(tester);

    expect(find.textContaining('百分位数要填 0 到 1 之间的比例'), findsOneWidget);
  });

  testWidgets('混合方差：三个输入全空要报错（否则是 0/0）', (tester) async {
    await pump(tester, const MixedVariancePage());
    await run(tester);

    expect(find.textContaining('请至少填写一组数据'), findsOneWidget);
  });

  testWidgets('二分法：左端点本身就是根时直接返回它，不进循环', (tester) async {
    // 守卫那条表达式回 {f(a), f(b), a, b}；f(a) = 0 正是「端点即根」。
    reply = (expr) => expr.startsWith('N[{') ? '{0.0, 1.0, 0.0, 1.0}' : '{}';
    await pump(tester, const BisectionMethodPage());
    await fill(tester, ['x', '0', '1', '0.0001', '100']);
    await run(tester);

    // 「迭代过程」是第 4 张输出卡：5 个输入框 + 按钮已经占满 600 高的测试视口，
    // 它落在首屏之外。输出区是懒构建的 ListView（tool_kit.dart），没滚到就不会
    // build —— 不先滚进可视区，find.textContaining 只能找到 0 个。
    await tester.scrollUntilVisible(
      find.textContaining('端点 a 本身正好是根'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('端点 a 本身正好是根'), findsOneWidget);
  });
}
