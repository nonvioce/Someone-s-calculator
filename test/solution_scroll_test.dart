// 解列表布局回归：行数多 / 行太长时结果区怎么排、怎么滚。
// 只验证 widget 树和滚动几何，不启动 Symja 内核（session 是测试替身）。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/calculator_page.dart';
import 'package:cal/settings.dart';
import 'package:cal/symja.dart';

/// 固定结果的会话替身：编辑器一改，预览就返回这段文本。
///
/// 布局测试只关心结果区，不需要真的走 MethodChannel 或内核。
class _StubSession extends SymjaSession {
  _StubSession(this.text);

  final String text;

  @override
  Future<SymjaResult?> preview(String expr) async =>
      SymjaResult(text: text, tex: null, elapsedMs: 1);

  @override
  Future<SymjaResult> evaluate(
    String expr, {
    Duration timeout = SymjaSession.defaultTimeout,
    bool wantTeX = true,
  }) async =>
      SymjaResult(text: text, tex: null, elapsedMs: 1);

  @override
  Future<void> refreshVariables() async {}
}

/// `{{x->1},{x->2},...}`，共 [count] 组解。
String _solutions(int count) =>
    '{${[for (var i = 1; i <= count; i++) '{x->$i}'].join(',')}}';

void main() {
  Future<void> pumpResult(WidgetTester tester, String result) async {
    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<SymjaSession>.value(
            value: _StubSession(result),
          ),
          // 不调用 load()：测试不碰文件系统；eInk 默认 false。
          ChangeNotifierProvider<AppSettings>.value(value: AppSettings()),
        ],
        child: const MaterialApp(home: CalculatorPage()),
      ),
    );
    await tester.pumpAndSettle();

    // 按一个键触发防抖预览，让结果区拿到上面的文本。
    await tester.tap(find.byKey(const ValueKey('key-1')));
    await tester.pump(const Duration(milliseconds: 600));
    await tester.pumpAndSettle();
  }

  testWidgets('六个解：六行都构建出来，结果框不再被 160 封顶', (tester) async {
    await pumpResult(tester, _solutions(6));

    for (var i = 0; i < 6; i++) {
      expect(
        find.byKey(ValueKey('solution-row-$i')),
        findsOneWidget,
        reason: '第 ${i + 1} 行没建出来',
      );
    }

    final size = tester.getSize(find.byKey(const ValueKey('calc-result')));
    expect(
      size.height,
      greaterThan(160),
      reason: '6 行约需 218 高；旧实现封顶 160 会把最后一行裁掉',
    );
  });

  testWidgets('解列表超过可用高度：竖向可滚，滚动条常显', (tester) async {
    // 不依赖视口：40 组解按 _solutionDesiredHeight 需要 34*40+14 = 1374 高，
    // 远超默认测试视口下结果框上限（可用高度的 45%）。上一轮把 physicalSize
    // 压到 400×500 后实测 maxScrollExtent 仍是 0，说明 availableHeight 的实际
    // 取值和「视口高 × 45%」的假设对不上；改用行数把 desired 拉到任何测试
    // 视口都必然溢出，才是确定性的构造。这里不再碰 physicalSize。
    await pumpResult(tester, _solutions(40));

    final scroll = find.byKey(const ValueKey('solution-list-scroll'));
    expect(scroll, findsOneWidget);
    final view = tester.widget<SingleChildScrollView>(scroll);
    expect(view.scrollDirection, Axis.vertical);

    // overflows 为 false 时 _solutionArea 直接返回 scroll，不套 Scrollbar；
    // 这个 key 出现本身就说明框高已被压到上限。
    final bar = tester.widget<Scrollbar>(
      find.byKey(const ValueKey('solution-list-scrollbar')),
    );
    expect(bar.thumbVisibility, isTrue);
    expect(bar.controller, isNotNull, reason: '常显滚动条必须绑 controller');

    // SingleChildScrollView 不是懒加载：视口外的行也应该已经在树里。
    expect(
      find.byKey(const ValueKey('solution-row-39')),
      findsOneWidget,
      reason: '第 40 行没建出来',
    );

    // 直接量滚动几何，而不是只靠拖动结果：没有溢出时拖完 offset 也是 0，
    // 分不清「没溢出」和「拖不动」。maxScrollExtent 必须真的 > 0。
    // 外层 Scrollable 是 SingleChildScrollView 的第一个 Scrollable 后代；
    // 每一行自己的横向 Scrollable 排在它之后。
    final listScrollable =
        find.descendant(of: scroll, matching: find.byType(Scrollable)).first;
    final position = tester.state<ScrollableState>(listScrollable).position;
    expect(
      position.maxScrollExtent,
      greaterThan(0),
      reason: '默认测试视口下 40 行解超出上限，应存在可滚区间',
    );

    expect(view.controller!.offset, 0);
    await tester.drag(scroll, const Offset(0, -120));
    await tester.pumpAndSettle();
    expect(
      view.controller!.offset,
      greaterThan(0),
      reason: '存在可滚区间时应能向下滚',
    );
  });

  testWidgets('超长行：该行独立横向滚动，初始偏移为 0（不是 reverse 的尾部）',
      (tester) async {
    final longDigits = '1' * 120;
    await pumpResult(tester, '{{x->$longDigits}}');

    final row = find.byKey(const ValueKey('solution-row-0'));
    expect(row, findsOneWidget);
    final view = tester.widget<SingleChildScrollView>(row);
    expect(view.scrollDirection, Axis.horizontal);
    expect(view.reverse, isFalse, reason: 'reverse 会把长行默认停在末尾');

    final scrollable = find.descendant(
      of: row,
      matching: find.byType(Scrollable),
    );
    expect(scrollable, findsOneWidget);
    final position = tester.state<ScrollableState>(scrollable).position;
    expect(position.pixels, 0, reason: '初始应从左边（开头）看起');
    expect(
      position.maxScrollExtent,
      greaterThan(0),
      reason: '120 位数字应真的超出可视宽度，否则测不到横向滚动',
    );
  });

  testWidgets('竖向列表里横向滑某一行：只动这一行，不滚整个列表', (tester) async {
    final longDigits = '1' * 120;
    // 10 组让列表竖向溢出，第 2 行超长让横向滚动同时存在。
    final groups = [
      for (var i = 1; i <= 10; i++)
        i == 2 ? '{x->$longDigits}' : '{x->$i}',
    ];
    await pumpResult(tester, '{${groups.join(',')}}');

    final row = find.byKey(const ValueKey('solution-row-1'));
    final rowScrollable = find.descendant(
      of: row,
      matching: find.byType(Scrollable),
    );
    final rowPosition = tester.state<ScrollableState>(rowScrollable).position;

    final list = find.byKey(const ValueKey('solution-list-scroll'));
    final listView = tester.widget<SingleChildScrollView>(list);
    final listOffsetBefore = listView.controller!.offset;

    await tester.drag(row, const Offset(-160, 0));
    await tester.pumpAndSettle();

    expect(rowPosition.pixels, greaterThan(0),
        reason: '横向拖拽应该滚动这一行');
    expect(listView.controller!.offset, listOffsetBefore,
        reason: '横向手势不该把整个列表带着竖向滚');
  });

  testWidgets('TeX 认不出的值退回纯文本：单行不折行，横向滚动兜底', (tester) async {
    // `x@111…` 是合法规则值，但 TeX 子集认不出 `@` → 走纯文本退路。
    final longValue = 'x@${'1' * 100}';
    await pumpResult(tester, '{{x->$longValue},{x->$longValue}}');

    final row = find.byKey(const ValueKey('solution-row-0'));
    expect(row, findsOneWidget);
    final text = tester.widget<Text>(
      find.descendant(of: row, matching: find.byType(Text)).first,
    );
    expect(text.softWrap, isFalse, reason: '软换行会把竖排解列表折乱');
    expect(text.maxLines, 1);
    expect(text.overflow, TextOverflow.visible);
  });

  testWidgets('普通结果与解列表共用滚动容器：不再用 FittedBox 缩字号', (tester) async {
    await pumpResult(tester, 'x^3/3');

    final box = find.byKey(const ValueKey('calc-result'));
    expect(
      find.descendant(of: box, matching: find.byType(FittedBox)),
      findsNothing,
      reason: '长结果只滚动，不再靠缩小字号硬塞进屏幕',
    );

    // 普通结果也进同一个横向滚动视口 + 外层竖向滚动容器。
    final plain = find.byKey(const ValueKey('plain-result-scroll'));
    expect(plain, findsOneWidget);
    expect(
      tester.widget<SingleChildScrollView>(plain).scrollDirection,
      Axis.horizontal,
    );

    final outer = find.byKey(const ValueKey('result-scroll'));
    expect(outer, findsOneWidget);
    expect(
      tester.widget<SingleChildScrollView>(outer).scrollDirection,
      Axis.vertical,
    );

    expect(find.byKey(const ValueKey('solution-row-0')), findsNothing);
  });

  testWidgets('普通超长结果：字号不缩，横向滚动能真的滚', (tester) async {
    final longText = '1' * 120;
    await pumpResult(tester, longText);

    final plain = find.byKey(const ValueKey('plain-result-scroll'));
    expect(plain, findsOneWidget);
    final view = tester.widget<SingleChildScrollView>(plain);
    expect(view.scrollDirection, Axis.horizontal);
    expect(view.reverse, isFalse, reason: '初始应从左边（开头）看起');

    final scrollable = find.descendant(
      of: plain,
      matching: find.byType(Scrollable),
    );
    expect(scrollable, findsOneWidget);
    final position = tester.state<ScrollableState>(scrollable).position;
    expect(position.pixels, 0);
    expect(
      position.maxScrollExtent,
      greaterThan(0),
      reason: '120 位数字应真的超出可视宽度，否则测不到横向滚动',
    );

    await tester.drag(plain, const Offset(-160, 0));
    await tester.pumpAndSettle();
    expect(position.pixels, greaterThan(0), reason: '长结果应能横向滑开');
  });
}
