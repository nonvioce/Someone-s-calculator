// E-Ink 键盘描边的回归：真机上曾出现"一排键有的边框深、有的浅"。
// 这里只检查 widget 树，不需要真机，也不需要 Symja 内核（不触发求值）。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/calculator_page.dart';
import 'package:cal/settings.dart';
import 'package:cal/symja.dart';

/// 只改 E-Ink 开关的测试替身：避免 `setEInk` 去碰 path_provider/文件系统。
class _EInkSettings extends AppSettings {
  _EInkSettings(this.value);

  final bool value;

  @override
  bool get eInk => value;
}

void main() {
  /// 键盘上所有按键都带 `ValueKey('key-...')`，用它把 Material 精确捞出来，
  /// 避免把顶栏、结果区等其它 Material 算进去。
  final keyMaterial = find.byWidgetPredicate((w) {
    if (w is! Material) return false;
    final key = w.key;
    return key is ValueKey<String> && key.value.startsWith('key-');
  });

  Future<void> pumpCalculator(WidgetTester tester, {required bool eInk}) async {
    final settings = _EInkSettings(eInk);
    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<SymjaSession>.value(value: SymjaSession()),
          ChangeNotifierProvider<AppSettings>.value(value: settings),
        ],
        child: const MaterialApp(home: CalculatorPage()),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('E-Ink：所有按键同一种描边（黑、1px），且描边圆角与水波纹圆角一致',
      (tester) async {
    await pumpCalculator(tester, eInk: true);

    final materials = tester.widgetList<Material>(keyMaterial).toList();
    expect(materials, isNotEmpty, reason: '一个键盘按键都没找到，选择器失效了');

    final colors = <Color>{};
    final widths = <double>{};
    for (final m in materials) {
      final shape = m.shape;
      expect(shape, isA<RoundedRectangleBorder>(),
          reason: '${m.key} 在 E-Ink 下没有描边');

      final border = shape as RoundedRectangleBorder;
      colors.add(border.side.color);
      widths.add(border.side.width);

      // 描边圆角和 InkWell 水波纹圆角必须一致，否则点下去水波纹会从描边里溢出来。
      final ink = tester.widget<InkWell>(find.descendant(
        of: find.byKey(m.key!),
        matching: find.byType(InkWell),
      ));
      expect(ink.borderRadius, border.borderRadius,
          reason: '${m.key} 的描边圆角和水波纹圆角不一致');
    }

    // 深浅不一的根因：以前功能键用黑边、数字键用浅灰边。现在只允许一种。
    expect(colors, {Colors.black});
    expect(widths, {1.0});
  });

  testWidgets('E-Ink：只有提交键（primary）是黑底白字，其余键一律白底黑字',
      (tester) async {
    await pumpCalculator(tester, eInk: true);

    final materials = tester.widgetList<Material>(keyMaterial).toList();
    expect(materials, isNotEmpty);

    // 黑底键只允许有提交键一个。tint 功能键（CLR/⌫/方向键…）不能整片涂黑，
    // 否则墨水屏上就是一片黑块，残影更明显。
    final blackKeys = <String>{
      for (final m in materials)
        if (m.color == Colors.black) (m.key as ValueKey<String>).value,
    };
    expect(blackKeys, {'key-✓'}, reason: 'E-Ink 下只有提交键该是黑底');

    // 提交键配白字。
    const submitKey = ValueKey('key-✓');
    final submitText = tester.widget<Text>(find.descendant(
      of: find.byKey(submitKey),
      matching: find.byType(Text),
    ));
    expect(submitText.style?.color, Colors.white, reason: '提交键应该是白字');

    // 功能键和数字键都保持白底黑字 —— 描边一致就够了，不再靠填充区分。
    for (final label in ['CLR', '⌫', '⇧', '1']) {
      final m = tester.widget<Material>(find.byKey(ValueKey('key-$label')));
      expect(m.color, Colors.white, reason: '$label 不该是黑底');
    }
  });

  testWidgets('E-Ink：按 ⇧ 后该键变黑底白字（shift 层唯一的状态反馈）',
      (tester) async {
    await pumpCalculator(tester, eInk: true);

    // 初始是白底黑字 —— 上面那条测试已经钉住；这里验证按下后的状态。
    const shiftKey = ValueKey('key-⇧');
    expect(tester.widget<Material>(find.byKey(shiftKey)).color, Colors.white);

    await tester.tap(find.byKey(shiftKey));
    await tester.pumpAndSettle();

    final shift = tester.widget<Material>(find.byKey(shiftKey));
    expect(shift.color, Colors.black, reason: '⇧ 按下后应变成黑底');
    final label = tester.widget<Text>(find.descendant(
      of: find.byKey(shiftKey),
      matching: find.byType(Text),
    ));
    expect(label.style?.color, Colors.white, reason: '⇧ 按下后应是白字');
  });

  testWidgets('非 E-Ink：按键没有边框（保持现状，别被 E-Ink 的改动带出来）',
      (tester) async {
    await pumpCalculator(tester, eInk: false);

    final materials = tester.widgetList<Material>(keyMaterial).toList();
    expect(materials, isNotEmpty);

    for (final m in materials) {
      expect(m.shape, isNull, reason: '${m.key} 在非 E-Ink 下不该有描边');
    }
  });
}
