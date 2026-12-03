// 图标条回归：墨水屏上只有纯黑纯白最稳，白底白字在上面等于看不见。
// 只 pump NavRail 本身 —— 不进 CalApp、不读 Provider、不碰异步读盘，
// 也就没有那条永远不会回来的 await。只用有界 pump()，不用 pumpAndSettle。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/nav_rail.dart';

/// 五个假入口，只验证图标条的排布与配色，不关心点了以后做什么。
List<NavRailItem> _items() => [
      NavRailItem(
        icon: Icons.widgets_outlined,
        tooltip: '工具',
        onTap: _noop,
      ),
      NavRailItem(
        icon: Icons.terminal_outlined,
        tooltip: '控制台',
        onTap: _noop,
      ),
      NavRailItem(
        icon: Icons.cloud_outlined,
        tooltip: 'MCP 服务器',
        onTap: _noop,
      ),
      NavRailItem(
        icon: Icons.settings_outlined,
        tooltip: '设置',
        onTap: _noop,
      ),
      NavRailItem(
        icon: Icons.info_outline,
        tooltip: '关于',
        onTap: _noop,
      ),
    ];

void _noop() {}

const _tips = <String>['工具', '控制台', 'MCP 服务器', '设置', '关于'];

/// 挂在跟真机一样的 AppBar 顶栏里：44dp、titleSpacing 0。
Widget harness({required bool expanded, required bool eInk}) => MaterialApp(
      home: Scaffold(
        appBar: AppBar(
          toolbarHeight: 44,
          titleSpacing: 0,
          title: NavRail(
            items: _items(),
            expanded: expanded,
            onToggle: _noop,
            eInk: eInk,
          ),
        ),
        body: const SizedBox.shrink(),
      ),
    );

void main() {
  testWidgets('收起态：只有菜单按钮，没有 item 图标', (tester) async {
    await tester.pumpWidget(harness(expanded: false, eInk: false));
    await tester.pump();

    expect(find.byTooltip('菜单'), findsOneWidget);
    expect(find.byTooltip('收起菜单'), findsNothing);
    for (final tip in _tips) {
      expect(find.byTooltip(tip), findsNothing, reason: '收起时不该有 $tip');
    }
    expect(find.byKey(const ValueKey('nav-rail-bar')), findsNothing);
  }, timeout: const Timeout(Duration(seconds: 30)));

  testWidgets('展开态：五个 tooltip 都在，界面上没有文字', (tester) async {
    await tester.pumpWidget(harness(expanded: true, eInk: false));
    await tester.pump();

    expect(find.byTooltip('收起菜单'), findsOneWidget);
    expect(find.byTooltip('菜单'), findsNothing);
    for (final tip in _tips) {
      expect(find.byTooltip(tip), findsOneWidget, reason: '缺少 $tip');
      expect(
        find.descendant(of: find.byType(NavRail), matching: find.text(tip)),
        findsNothing,
        reason: '$tip 只该做 tooltip，不该画成文字',
      );
    }
  }, timeout: const Timeout(Duration(seconds: 30)));

  testWidgets('E-Ink 展开：纯白底、纯黑图标、1px 黑底边', (tester) async {
    await tester.pumpWidget(harness(expanded: true, eInk: true));
    await tester.pump();

    final bar = tester.widget<Container>(
      find.byKey(const ValueKey('nav-rail-bar')),
    );
    final box = bar.decoration! as BoxDecoration;
    expect(box.color, Colors.white);
    expect(box.border, isNotNull);
    expect(box.border!.bottom.color, Colors.black);
    expect(box.border!.bottom.width, 1);

    // 五个图标加上菜单按钮自己，全都必须显式写黑。
    final icons = find.descendant(
      of: find.byKey(const ValueKey('nav-rail-bar')),
      matching: find.byType(Icon),
    );
    expect(icons, findsNWidgets(6));
    for (final element in icons.evaluate()) {
      expect((element.widget as Icon).color, Colors.black);
    }
  }, timeout: const Timeout(Duration(seconds: 30)));

  testWidgets('非 E-Ink：不覆盖主题色，图标颜色交给默认', (tester) async {
    await tester.pumpWidget(harness(expanded: true, eInk: false));
    await tester.pump();

    final bar = tester.widget<Container>(
      find.byKey(const ValueKey('nav-rail-bar')),
    );
    expect(bar.decoration, isNull);

    final icons = find.descendant(
      of: find.byKey(const ValueKey('nav-rail-bar')),
      matching: find.byType(Icon),
    );
    expect(icons, findsNWidgets(6));
    for (final element in icons.evaluate()) {
      expect((element.widget as Icon).color, isNot(Colors.black));
    }
  }, timeout: const Timeout(Duration(seconds: 30)));
}
