// 排版核心（lib/math_layout.dart）的测试。
//
// 这层管"量"和"摆"：每个结构先算出 width/ascent/descent，再按基线对齐摆开。
// 布局错了在界面上往往只是"看着怪"，不会报错 —— 所以把不变量钉在这里：
// 度量自洽（内容尺寸 == 声明的度量）、间距表算对、光标不吃空隙。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/math_layout.dart';

/// 把盒子的实际渲染尺寸量出来，和它声明的度量比。
///
/// 这条是整个排版模型的地基：父级只按 [MathBox.metrics] 摆放，一旦声明和实际
/// 不一致，上层所有位置都会歪（差多差少看不出来，但上下标会错半格）。
Future<Size> renderedSize(WidgetTester tester, MathBox box) async {
  final key = GlobalKey();
  await tester.pumpWidget(
    MaterialApp(
      home: Center(
        child: UnconstrainedBox(
          child: KeyedSubtree(key: key, child: box.child),
        ),
      ),
    ),
  );
  await tester.pump();
  return tester.getSize(find.byKey(key));
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  group('度量', () {
    test('高度是上下两段之和', () {
      const m = MathMetrics(width: 10, ascent: 6, descent: 4);
      expect(m.height, 10);
    });
  });

  group('原子间距表', () {
    test('二元运算符两侧留中等空隙，关系符留粗空隙', () {
      expect(spaceBetween(MathAtom.ord, MathAtom.bin), MathSpace.medium);
      expect(spaceBetween(MathAtom.bin, MathAtom.ord), MathSpace.medium);
      expect(spaceBetween(MathAtom.ord, MathAtom.rel), MathSpace.thick);
      expect(spaceBetween(MathAtom.rel, MathAtom.ord), MathSpace.thick);
    });

    test('括号内侧、标点左边不留空', () {
      expect(spaceBetween(MathAtom.open, MathAtom.ord), 0);
      expect(spaceBetween(MathAtom.ord, MathAtom.close), 0);
      expect(spaceBetween(MathAtom.ord, MathAtom.punct), 0);
    });

    test('逗号后面留细空隙', () {
      expect(spaceBetween(MathAtom.ord, MathAtom.punct), 0);
      expect(spaceBetween(MathAtom.punct, MathAtom.ord), MathSpace.thin);
    });

    test('普通项挨着普通项不留空（x 和 y 不能撑开）', () {
      expect(spaceBetween(MathAtom.ord, MathAtom.ord), 0);
    });

    test('关系符后面紧跟另一个关系符不留空（== 是两半）', () {
      expect(spaceBetween(MathAtom.rel, MathAtom.rel), 0);
    });
  });

  group('二元运算符什么时候退化成正负号', () {
    test('开头是正负号', () {
      expect(effectiveAtom(MathAtom.bin, null), MathAtom.ord);
    });

    test('跟在运算符/关系符/左括号/逗号后面也是正负号', () {
      for (final prev in [
        MathAtom.bin,
        MathAtom.rel,
        MathAtom.open,
        MathAtom.punct,
      ]) {
        expect(effectiveAtom(MathAtom.bin, prev), MathAtom.ord,
            reason: '前一个是 $prev');
      }
    });

    test('跟在普通项后面才是真的减号', () {
      expect(effectiveAtom(MathAtom.bin, MathAtom.ord), MathAtom.bin);
      expect(effectiveAtom(MathAtom.bin, MathAtom.close), MathAtom.bin);
    });

    test('其他类别不受影响', () {
      expect(effectiveAtom(MathAtom.rel, null), MathAtom.rel);
      expect(effectiveAtom(MathAtom.ord, MathAtom.bin), MathAtom.ord);
    });
  });

  group('水平流', () {
    testWidgets('宽度是各段之和，基线托得住最高的那个', (tester) async {
      final a = MathBox(
        measureGlyph('x', const TextStyle(fontSize: 20), TextScaler.noScaling),
        const Text('x', style: TextStyle(fontSize: 20)),
      );
      final b = MathBox(
        measureGlyph('X', const TextStyle(fontSize: 40), TextScaler.noScaling),
        const Text('X', style: TextStyle(fontSize: 40)),
      );
      final flow = flowOf([FlowItem(a), FlowItem(b)], 20);

      // 度量：宽是两段之和（都是 ord，之间不留空）
      expect(flow.metrics.width, closeTo(a.metrics.width + b.metrics.width, 0.5));
      expect(flow.metrics.ascent, greaterThanOrEqualTo(b.metrics.ascent));
      expect(flow.metrics.descent, greaterThanOrEqualTo(b.metrics.descent));
    });

    testWidgets('声明的度量 == 真正渲染出来的尺寸', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      final x = MathBox(
        measureGlyph('x', style, TextScaler.noScaling),
        const Text('x', style: style),
      );
      final plus = MathBox(
        measureGlyph('+', style, TextScaler.noScaling),
        const Text('+', style: style),
      );

      final flow = flowOf([
        FlowItem(x),
        FlowItem(plus, atom: MathAtom.bin),
        FlowItem(x),
      ], 20);

      final size = await renderedSize(tester, flow);
      expect(size.width, closeTo(flow.metrics.width, 0.5));
      expect(size.height, closeTo(flow.metrics.height, 0.5));
    });

    testWidgets('抬高（上标）把基线上方撑高，下降量只会收不会涨', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      final base = MathBox(
        measureGlyph('x', style, TextScaler.noScaling),
        const Text('x', style: style),
      );
      final exp = MathBox(
        measureGlyph('2', style, TextScaler.noScaling),
        const Text('2', style: style),
      );

      final plain = flowOf([FlowItem(base), FlowItem(exp)], 20);
      final raised = flowOf([FlowItem(base), FlowItem(exp, raise: 12)], 20);

      // 指数被抬到 12 以上，所以上方至少要到那儿
      expect(raised.metrics.ascent, closeTo(exp.metrics.ascent + 12, 0.5));
      expect(raised.metrics.ascent, greaterThanOrEqualTo(plain.metrics.ascent));
      // 下方是 max(各孩子的下降量)，抬高只会让它变小或不变
      expect(raised.metrics.descent, lessThanOrEqualTo(plain.metrics.descent));
      expect(raised.metrics.descent, greaterThanOrEqualTo(0));
    });

    testWidgets('光标（atom 为 null）自己占位，但不搅乱两侧的空隙', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );

      // "x+y"：加号两侧各一个中等空隙
      final withY = flowOf([
        FlowItem(glyph('x')),
        FlowItem(glyph('+'), atom: MathAtom.bin),
        FlowItem(glyph('y')),
      ], 20);

      // "x+<光标>y"：加号右边的那个空隙挪到光标左边，总宽只多出光标自己
      final caret = MathBox(
        const MathMetrics(width: 4, ascent: 14, descent: 4),
        const SizedBox(width: 4, height: 18),
      );
      final withCaret = flowOf([
        FlowItem(glyph('x')),
        FlowItem(glyph('+'), atom: MathAtom.bin),
        FlowItem(caret, atom: null),
        FlowItem(glyph('y')),
      ], 20);

      expect(
        withCaret.metrics.width - withY.metrics.width,
        closeTo(caret.metrics.width, 0.5),
      );
    });

    testWidgets('连续两个光标也不会把空隙算两遍', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );
      final caret = MathBox(
        const MathMetrics(width: 4, ascent: 14, descent: 4),
        const SizedBox(width: 4, height: 18),
      );

      final one = flowOf([
        FlowItem(glyph('x')),
        FlowItem(glyph('+'), atom: MathAtom.bin),
        FlowItem(caret, atom: null),
        FlowItem(glyph('y')),
      ], 20);
      final two = flowOf([
        FlowItem(glyph('x')),
        FlowItem(glyph('+'), atom: MathAtom.bin),
        FlowItem(caret, atom: null),
        FlowItem(caret, atom: null),
        FlowItem(glyph('y')),
      ], 20);

      expect(two.metrics.width - one.metrics.width, closeTo(4, 0.5));
    });

    testWidgets('空流是零尺寸', (tester) async {
      final flow = flowOf([], 20);
      expect(flow.metrics.width, 0);
      expect(flow.metrics.height, 0);
    });
  });

  group('上下堆叠', () {
    testWidgets('轴对齐：中间符号的中心落在数学轴上', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      final op = MathBox(
        measureGlyph('∑', style, TextScaler.noScaling),
        const Text('∑', style: style),
      );
      final stack = axisStackedOf(
        middle: op,
        upper: null,
        lower: null,
        em: 20,
      );

      // 基线上方 = 半高 + 轴高，下方 = 半高 - 轴高
      final half = op.metrics.height / 2;
      expect(stack.metrics.ascent, closeTo(half + 20 * MathSpace.axis, 0.5));
      expect(stack.metrics.descent, closeTo(half - 20 * MathSpace.axis, 0.5));
    });

    testWidgets('上下限各自撑开上/下方，并留出竖直空隙', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );

      final bare = axisStackedOf(middle: glyph('∑'), em: 20);
      final withLimits = axisStackedOf(
        middle: glyph('∑'),
        upper: glyph('n'),
        lower: glyph('1'),
        em: 20,
      );

      final gap = MathSpace.limitGap * 20;
      expect(
        withLimits.metrics.ascent,
        closeTo(bare.metrics.ascent + glyph('n').metrics.height + gap, 0.5),
      );
      expect(
        withLimits.metrics.descent,
        closeTo(bare.metrics.descent + glyph('1').metrics.height + gap, 0.5),
      );
    });

    testWidgets('基线堆叠：上方最后一块的基线就是这一段的基线', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );
      final lim = glyph('lim');
      final under = glyph('x→0');

      final stack = stackedOf(above: [lim], below: [under], em: 20, gap: 0.1);

      expect(stack.metrics.ascent, closeTo(lim.metrics.height, 0.5));
      expect(
        stack.metrics.descent,
        closeTo(under.metrics.height + 2, 0.5),
      );
    });

    testWidgets('声明的度量 == 真正渲染出来的尺寸', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );

      final stack = axisStackedOf(
        middle: glyph('∑'),
        upper: glyph('n'),
        lower: glyph('1'),
        em: 20,
      );
      final size = await renderedSize(tester, stack);
      expect(size.width, closeTo(stack.metrics.width, 0.5));
      expect(size.height, closeTo(stack.metrics.height, 0.5));
    });
  });

  group('分式', () {
    testWidgets('横线落在数学轴上，宽度取分子分母较宽的那个', (tester) async {
      const style = TextStyle(fontSize: 16, height: 1.0);
      MathBox glyph(String t) => MathBox(
            measureGlyph(t, style, TextScaler.noScaling),
            Text(t, style: style),
          );

      final wide = glyph('x+1');
      final narrow = glyph('2');
      final frac = fractionBox(
        numerator: wide,
        denominator: narrow,
        em: 20,
        color: const Color(0xFF000000),
      );

      // 横线比两侧各宽一点（0.1em 的余量）
      expect(
        frac.metrics.width,
        closeTo(wide.metrics.width + 0.1 * 20 * 2, 0.5),
      );
      // 度量自洽
      final size = await renderedSize(tester, frac);
      expect(size.width, closeTo(frac.metrics.width, 0.5));
      expect(size.height, closeTo(frac.metrics.height, 0.5));
    });
  });

  group('文字度量', () {
    testWidgets('同样的文字和样式量两次结果一致（走缓存也不影响结果）', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      final a = measureGlyph('x+1', style, TextScaler.noScaling);
      final b = measureGlyph('x+1', style, TextScaler.noScaling);
      expect(a, b);
      expect(a.width, greaterThan(0));
      expect(a.height, greaterThan(0));
    });

    testWidgets('字号压平（height: 1.0）时，上下两段之和正好是字号', (tester) async {
      const style = TextStyle(fontSize: 20, height: 1.0);
      final m = measureGlyph('x', style, TextScaler.noScaling);
      expect(m.height, closeTo(20, 0.5));
    });
  });
}
