// 非 E-Ink 键盘的层级回归：以前深浅由散落的 tint 布尔决定，同一排里会出现
// surfaceContainerLow / surfaceContainerHighest 随机混搭，看着像「有的深有的浅」。
// 现在按键按语义层级（数字 / 运算符 / 功能 / 强调）取角色，同一层必须同色。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/calculator_page.dart';
import 'package:cal/main.dart';
import 'package:cal/settings.dart';
import 'package:cal/symja.dart';

void main() {
  testWidgets('非 E-Ink：按键按语义层级取角色，同一层颜色一致', (tester) async {
    final theme = buildCalTheme(eInk: false);
    final scheme = theme.colorScheme;

    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<SymjaSession>.value(value: SymjaSession()),
          // 不调用 load()：测试不碰文件系统；eInk 默认 false。
          ChangeNotifierProvider<AppSettings>.value(value: AppSettings()),
        ],
        child: MaterialApp(theme: theme, home: const CalculatorPage()),
      ),
    );
    await tester.pumpAndSettle();

    Color bg(String label) =>
        tester.widget<Material>(find.byKey(ValueKey('key-$label'))).color!;
    Color fg(String label) => tester
        .widget<Text>(find.descendant(
          of: find.byKey(ValueKey('key-$label')),
          matching: find.byType(Text),
        ))
        .style!
        .color!;

    // 数字 / 变量 / 括号 / 常量：最安静的一层。
    for (final label in ['1', '2', '3', '0', '.', 'x', '(', 'e']) {
      expect(bg(label), scheme.surfaceContainerLow, reason: '数字层：$label');
      expect(fg(label), scheme.onSurface, reason: '数字层前景：$label');
    }

    // 运算符：用 secondaryContainer + onSecondaryContainer 成对出现。
    for (final label in ['×', '+', '−', '^', '/']) {
      expect(bg(label), scheme.secondaryContainer, reason: '运算符层：$label');
      expect(fg(label), scheme.onSecondaryContainer,
          reason: '运算符层前景：$label');
    }

    // 函数与编辑控制键。
    for (final label in ['sin', 'cos', '←', '⌫', 'CLR', 'ANS']) {
      expect(bg(label), scheme.surfaceContainerHigh, reason: '功能层：$label');
      expect(fg(label), scheme.onSurface, reason: '功能层前景：$label');
    }

    // 主操作：primary + onPrimary。
    expect(bg('✓'), scheme.primary);
    expect(fg('✓'), scheme.onPrimary);

    // 三层词干必须互相可区分，否则「层次」只是说法。
    expect(
      {
        scheme.surfaceContainerLow,
        scheme.secondaryContainer,
        scheme.surfaceContainerHigh,
      }.length,
      3,
      reason: '数字 / 运算符 / 功能三层必须是三个不同角色值',
    );
  });
}
