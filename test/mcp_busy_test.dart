// MCP 控制器的 busy 复位。
//
// 回归点：`busy = false` 写在 catch 之后，MissingPluginException / TypeError
// 都不走那个 catch，busy 会永远卡在 true，面板上的启动/停止/刷新全废。
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/mcp.dart';

void main() {
  // 这些用例不是 testWidgets，但要用 TestDefaultBinaryMessengerBinding 换掉
  // 原生通道 —— 那个 binding 只有先初始化了才拿得到实例，所以第一行就得建好。
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('com.nonvioce.cal/mcp');

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('start 抛 MissingPluginException → busy 仍然复位', () async {
    // 通道没注册（桌面/测试环境）：抛 MissingPluginException，不是 PlatformException。
    final ctrl = McpController();

    await expectLater(
      ctrl.start(port: 8734),
      throwsA(isA<MissingPluginException>()),
    );

    expect(ctrl.busy, isFalse, reason: 'busy 卡住后面板按钮就全废了');
  });

  test('stop 抛 MissingPluginException → busy 仍然复位', () async {
    final ctrl = McpController();

    await expectLater(ctrl.stop(), throwsA(isA<MissingPluginException>()));

    expect(ctrl.busy, isFalse);
  });

  test('start 回的类型不对（TypeError）→ busy 仍然复位', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      // _parse 里 `m['tools'] as List?` / `m['port'] as num?` 会因类型不符抛。
      return <String, dynamic>{'running': true, 'port': 'not-a-number'};
    });
    final ctrl = McpController();

    await expectLater(ctrl.start(port: 8734), throwsA(anything));

    expect(ctrl.busy, isFalse);
  });

  test('start 正常 → busy 复位且状态更新', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      return <String, dynamic>{
        'running': true,
        'port': 8734,
        'tools': <String>['evaluate'],
      };
    });
    final ctrl = McpController();

    await ctrl.start(port: 8734);

    expect(ctrl.busy, isFalse);
    expect(ctrl.status.running, isTrue);
    expect(ctrl.status.port, 8734);
  });

  test('start 抛 PlatformException → busy 复位且状态带错误', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      throw PlatformException(code: 'denied', message: '端口被占用');
    });
    final ctrl = McpController();

    await ctrl.start(port: 8734);

    expect(ctrl.busy, isFalse);
    expect(ctrl.status.error, '端口被占用');
  });
}
