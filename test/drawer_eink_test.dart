// E-Ink 抽屉回归：白底白字在墨水屏上等于看不见，所以断言**实际颜色**。
// 只 pump AppDrawer 本身：不进 CalApp、不读 Provider、不碰 path_provider，
// 也就没有异步读盘那条永远不回来的 await。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/about_page.dart';
import 'package:cal/app_drawer.dart';

/// 抽屉独立挂载；外层 Material 只提供白底，真正要断言的是 AppDrawer 自己
/// 给 ListTile 和头块文字的颜色。
Widget harness({required bool eInk, int index = 0}) => MaterialApp(
      home: Scaffold(
        body: Material(
          color: Colors.white,
          child: AppDrawer(
            index: index,
            eInk: eInk,
            onSelect: (_) {},
            onMcp: () {},
            onSettings: () {},
            onAbout: () {},
          ),
        ),
      ),
    );

void main() {
  Finder drawerList() => find.ancestor(
        of: find.text('MCP 服务器'),
        matching: find.byType(ListView),
      );

  ListTile tileOf(WidgetTester tester, String label) => tester.widget<ListTile>(
        find.ancestor(
          of: find.descendant(of: drawerList(), matching: find.text(label)),
          matching: find.byType(ListTile),
        ),
      );

  Text textOf(WidgetTester tester, String label) => tester.widget<Text>(
        find.descendant(of: drawerList(), matching: find.text(label)),
      );

  testWidgets('E-Ink：白底黑字、选中黑底白字', (tester) async {
    await tester.pumpWidget(harness(eInk: true));
    await tester.pump();

    final drawerMaterial = tester.widget<Material>(
      find.ancestor(of: drawerList(), matching: find.byType(Material)).first,
    );
    expect(drawerMaterial.color, const Color(0xFFFFFFFF));

    final plain = tileOf(tester, '工具');
    expect(plain.tileColor, Colors.white);
    expect(plain.textColor, Colors.black);
    expect(plain.iconColor, Colors.black);

    final selected = tileOf(tester, '计算器');
    // 底色统一白，选中靠 selectedTileColor 盖成黑底。
    expect(selected.tileColor, Colors.white);
    expect(selected.selectedTileColor, Colors.black);
    expect(selected.selectedColor, Colors.white);

    // 头块也不能靠 onSurfaceVariant / onSurface 的默认值。
    expect(textOf(tester, '某人的计算器 2').style?.color, Colors.black);
    expect(textOf(tester, '版本 $kAppVersion').style?.color, Colors.black);
  }, timeout: const Timeout(Duration(seconds: 30)));

  testWidgets('非 E-Ink：覆盖色全为 null，不干预 M3 默认观感', (tester) async {
    await tester.pumpWidget(harness(eInk: false));
    await tester.pump();

    for (final label in <String>['计算器', '工具', 'MCP 服务器']) {
      final tile = tileOf(tester, label);
      expect(tile.tileColor, isNull, reason: '$label tileColor');
      expect(tile.textColor, isNull, reason: '$label textColor');
      expect(tile.iconColor, isNull, reason: '$label iconColor');
      expect(tile.selectedTileColor, isNull,
          reason: '$label selectedTileColor');
      expect(tile.selectedColor, isNull, reason: '$label selectedColor');
    }

    expect(textOf(tester, '某人的计算器 2').style?.color, isNull);
    // 版本文字平常本来就跟着主题走，不是写死的黑，这里仍锁住它不被刷黑。
    final scheme = Theme.of(tester.element(find.byType(AppDrawer))).colorScheme;
    expect(
      textOf(tester, '版本 $kAppVersion').style?.color,
      scheme.onSurfaceVariant,
    );
  }, timeout: const Timeout(Duration(seconds: 30)));
}
