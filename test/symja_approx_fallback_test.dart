// 近似第二段失败时的兜底：精确结果不能丢。
//
// 回归点：`_evalWithMode` 的第二段（对已算出的数值取近似）只 catch 了
// SymjaException，PlatformException 会逃出去 —— 外层 evaluate 只能把整条当失败，
// 已经算对的精确结果白丢。
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/symja.dart';

void main() {
  // 不是 testWidgets，但要用 TestDefaultBinaryMessengerBinding 换掉 Symja 通道 ——
  // binding 必须先初始化，否则 instance getter 直接抛。
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('com.nonvioce.cal/symja');
  final exprs = <String>[];

  /// 第一段回纯数值（才会走第二段），第二段直接抛 PlatformException。
  void mockSecondStageFails() {
    exprs.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      final expr = '${call.arguments['expr']}';
      exprs.add(expr);
      if (expr.startsWith('N[Round[')) {
        throw PlatformException(code: 'boom', message: '第二段通道错误');
      }
      return <String, dynamic>{
        'ok': true,
        'text': '0.3333333333333333',
        'tex': null,
        'ms': 3,
      };
    });
  }

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('第二段抛 PlatformException → 仍然拿到第一段的精确结果', () async {
    mockSecondStageFails();
    final session = SymjaSession()..approximate = true;

    final r = await session.evaluate('1/3');

    expect(r.text, '0.3333333333333333');
    expect(exprs.length, 2, reason: '两段都该发起过');
  });

  test('第二段失败不会把这条记成错误历史', () async {
    mockSecondStageFails();
    final session = SymjaSession()..approximate = true;

    await session.evaluate('1/3');

    expect(session.history.last.ok, isTrue);
    expect(session.history.last.error, isNull);
  });

  test('第二段抛 PlatformException → 结束后 busy 复位', () async {
    mockSecondStageFails();
    final session = SymjaSession()..approximate = true;

    await session.evaluate('1/3');

    expect(session.busy, isFalse);
  });

  test('第一段就抛 PlatformException → 仍然算失败（不能吞掉真错误）', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      throw PlatformException(code: 'down', message: '通道不可用');
    });
    final session = SymjaSession()..approximate = true;

    await expectLater(
      session.evaluate('1/3'),
      throwsA(isA<SymjaException>()),
    );
  });

  test('第二段回 ok → 正常用近似值', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      final expr = '${call.arguments['expr']}';
      return <String, dynamic>{
        'ok': true,
        'text': expr.startsWith('N[Round[') ? '0.33' : '1/3',
        'tex': null,
        'ms': 1,
      };
    });
    final session = SymjaSession()..approximate = true;

    final r = await session.evaluate('1/3');
    expect(r.text, '0.33');
  });
}
