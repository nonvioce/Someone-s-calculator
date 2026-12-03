// E-Ink 抽屉回归：白底白字在墨水屏上等于看不见，所以这里断言**实际颜色**，
// 不能只断言 widget 存在。金色图留给人工看像素（CI 会推到 golden 分支）。
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/main.dart';
import 'package:cal/settings.dart';

void main() {
  /// 设置存在平台文件里，测试里直接走 provider 打开，不碰磁盘。
  Future<void> pumpEInk(WidgetTester tester) async {
    await tester.pumpWidget(const CalApp());
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    await tester
        .element(find.byType(ShellPage))
        .read<AppSettings>()
        .setEInk(true);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
  }

  Future<void> openDrawer(WidgetTester tester) async {
    await tester.tap(find.byIcon(Icons.menu));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    // 抽屉有滑出动画，再推进两帧固定时长让抽屉完全就位。
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pump(const Duration(milliseconds: 400));
  }

  /// Scaffold.drawer 收到的不是 Drawer，而是 _AppDrawer 的 SafeArea/ListView；
  /// 从菜单文字反推列表，再反推画面板的那层 Material。
  Finder drawerList() => find.ancestor(
        of: find.text('MCP 服务器'),
        matching: find.byType(ListView),
      );

  /// ListTile 的文字颜色落在 DefaultTextStyle 上，不在 Text.style 上。
  Color textColorOf(WidgetTester tester, String label) => DefaultTextStyle.of(
        tester.element(
          find.descendant(of: drawerList(), matching: find.text(label)),
        ),
      ).style.color!;

  ListTile tileOf(WidgetTester tester, String label) => tester.widget<ListTile>(
        find.ancestor(
          of: find.descendant(of: drawerList(), matching: find.text(label)),
          matching: find.byType(ListTile),
        ),
      );

  testWidgets('E-Ink 抽屉：底色白、未选中字黑、选中黑底白字', (tester) async {
    await pumpEInk(tester);
    await openDrawer(tester);

    final drawerMaterial = find
        .ancestor(of: drawerList(), matching: find.byType(Material))
        .evaluate()
        .first
        .widget as Material;
    expect(drawerMaterial.color, const Color(0xFFFFFFFF));

    final plain = tileOf(tester, '工具');
    final selected = tileOf(tester, '计算器');
    expect(plain.tileColor, Colors.white);
    expect(plain.iconColor, Colors.black);
    expect(textColorOf(tester, '工具'), Colors.black);

    expect(selected.tileColor, Colors.black);
    expect(selected.selectedTileColor, Colors.black);
    expect(textColorOf(tester, '计算器'), Colors.white);

    // 头块也不能靠 onSurfaceVariant / onSurface 的默认值。
    final header = tester.widget<Text>(
      find.descendant(
        of: drawerList(),
        matching: find.text('某人的计算器 2'),
      ),
    );
    expect(header.style?.color, Colors.black);
  }, timeout: const Timeout(Duration(seconds: 60)));

  testWidgets('E-Ink 抽屉金色图（人工看像素）', (tester) async {
    // 仓库里还没有基线时普通 flutter test 跳过，免得首次跑就红；
    // CI 的 --update-goldens 步骤设 UPDATE_GOLDENS=1 强制生成 PNG。
    // 基线提交进仓库后，普通测试就会做真正的比对。
    final golden = File('test/goldens/drawer_eink.png');
    if (Platform.environment['UPDATE_GOLDENS'] != '1' &&
        !golden.existsSync()) {
      return;
    }

    await tester.binding.setSurfaceSize(const Size(360, 720));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    await pumpEInk(tester);
    await openDrawer(tester);

    await expectLater(
      find.byType(CalApp),
      matchesGoldenFile('goldens/drawer_eink.png'),
    );
  }, timeout: const Timeout(Duration(seconds: 60)));
}
