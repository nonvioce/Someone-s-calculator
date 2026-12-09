// 关于页的链接复制：失败也要有明确反馈。
//
// 回归点：`Clipboard.setData` 原来没有 try/catch，写剪贴板失败时异常直接冒出去；
// 即便不崩，用户点了也毫无反应（既没复制成、也没提示）。
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/about_page.dart';

void main() {
  /// 把系统通道里的剪贴板换掉。[fail] 为 true 时写入抛异常。
  void mockClipboard({required bool fail}) {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'Clipboard.setData' && fail) {
        throw PlatformException(code: 'denied', message: '剪贴板不可用');
      }
      return null;
    });
    addTearDown(() => TestDefaultBinaryMessengerBinding
        .instance.defaultBinaryMessenger
        .setMockMethodCallHandler(SystemChannels.platform, null));
  }

  testWidgets('复制成功 → 提示「链接已复制」', (tester) async {
    mockClipboard(fail: false);
    await tester.pumpWidget(const MaterialApp(home: AboutPage()));

    await tester.tap(find.text('开源仓库'));
    await tester.pumpAndSettle();

    expect(find.text('链接已复制'), findsOneWidget);
  });

  testWidgets('复制失败 → 明确提示失败并给出地址', (tester) async {
    mockClipboard(fail: true);
    await tester.pumpWidget(const MaterialApp(home: AboutPage()));

    await tester.tap(find.text('开源仓库'));
    await tester.pumpAndSettle();

    // 不能谎报成功
    expect(find.text('链接已复制'), findsNothing);
    expect(find.textContaining('复制失败'), findsOneWidget);
    expect(
      find.textContaining('https://github.com/nonvioce/Someone-s-calculator'),
      findsWidgets,
    );
  });
}
