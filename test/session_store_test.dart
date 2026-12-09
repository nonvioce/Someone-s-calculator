// 存档并发保存：临时文件名唯一 + 同一实例上串行化。
//
// 回归点：固定 `.tmp` 名 + 多次并发 `save()` → 两个写入互相覆盖同一个临时文件，
// 改名那一步还可能因为文件已被别人改走而失败，存档就悄悄丢了最后一次的内容。
//
// path_provider 的通道在这里 mock 成一个临时目录，所以不需要真机。
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/session_store.dart';
import 'package:cal/settings.dart';

void main() {
  // 不是 testWidgets，但要 mock path_provider 的通道 —— 得先把测试 binding 建起来，
  // 否则 TestDefaultBinaryMessengerBinding.instance 会直接抛「Binding has not yet
  // been initialized」。
  TestWidgetsFlutterBinding.ensureInitialized();

  const pathProvider = MethodChannel('plugins.flutter.io/path_provider');
  late Directory dir;

  setUp(() async {
    dir = await Directory.systemTemp.createTemp('cal-store-test');
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pathProvider, (call) async {
      if (call.method == 'getApplicationDocumentsDirectory') return dir.path;
      return null;
    });
  });

  tearDown(() async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pathProvider, null);
    if (dir.existsSync()) await dir.delete(recursive: true);
  });

  test('并发保存：最后落盘的是最后一次调用的内容', () async {
    final store = SessionStore(fileName: 'session.json');

    // 不 await：三个 save 一起在飞。
    await Future.wait(<Future<void>>[
      store.save(<String, dynamic>{'n': 1}),
      store.save(<String, dynamic>{'n': 2}),
      store.save(<String, dynamic>{'n': 3}),
    ]);

    final data = await store.load();
    expect(data, isNotNull, reason: '存档不该因为并发而写坏');
    expect(data!['n'], 3, reason: '后一次保存必须赢');
  });

  test('并发保存：不留临时文件', () async {
    final store = SessionStore(fileName: 'session.json');
    await Future.wait(<Future<void>>[
      for (var i = 0; i < 5; i++) store.save(<String, dynamic>{'n': i}),
    ]);

    final names = dir.listSync().map((e) => e.path.split('/').last).toList();
    expect(names.where((n) => n.endsWith('.tmp')), isEmpty);
    expect(names, contains('session.json'));
  });

  test('串行化：后一次保存等前一次真正写完', () async {
    final store = SessionStore(fileName: 'session.json');
    final order = <int>[];

    await Future.wait(<Future<void>>[
      store.save(<String, dynamic>{'n': 1}).then((_) => order.add(1)),
      store.save(<String, dynamic>{'n': 2}).then((_) => order.add(2)),
      store.save(<String, dynamic>{'n': 3}).then((_) => order.add(3)),
    ]);

    expect(order, <int>[1, 2, 3], reason: '保存必须按调用顺序完成');
  });

  test('单次保存照常可读', () async {
    final store = SessionStore(fileName: 'session.json');
    await store.save(<String, dynamic>{'hello': 'world'});
    final data = await store.load();
    expect(data!['hello'], 'world');
    expect(data['version'], 1);
  });

  test('设置连改三项（会并发 _save）后存档是完整的最新值', () async {
    final settings = AppSettings(
      store: SessionStore(fileName: 'settings.json'),
    );
    await settings.load();

    await Future.wait(<Future<void>>[
      settings.setMcpPort(9100),
      settings.setApproxDigits(5),
      settings.setEInk(true),
    ]);

    final data = await SessionStore(fileName: 'settings.json').load();
    expect(data, isNotNull);
    expect(data!['mcpPort'], 9100);
    expect(data['approxDigits'], 5);
    expect(data['eInk'], true);
  });
}
