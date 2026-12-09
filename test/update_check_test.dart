// 更新检查的纯逻辑测试：网络层注入假的，不真的联网。
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/update_check.dart';

void main() {
  UpdateChecker make(
    String body, {
    int status = 200,
    String version = '1.0.0',
    Object? error,
    List<String> opened = const [],
  }) =>
      UpdateChecker(
        fetch: (_) async {
          if (error != null) throw error;
          return HttpReply(status, body);
        },
        appVersion: () async => version,
        openUrl: (url) async {
          opened.add(url);
          return true;
        },
      );

  group('发布状态', () {
    test('空列表 → 还没有发布任何版本', () async {
      final r = await make('[]').check();
      expect(r.status, UpdateStatus.noRelease);
      expect(r.message, contains('还没有发布'));
      expect(r.hasDownload, isFalse);
      expect(r.currentVersion, '1.0.0');
    });

    test('404 → 还没有发布任何版本', () async {
      final r = await make('{"message":"Not Found"}', status: 404).check();
      expect(r.status, UpdateStatus.noRelease);
    });

    test('有新版本且带 APK 资源 → 给出 APK 直链', () async {
      const body = '''
[{"tag_name":"v1.2.0","html_url":"https://github.com/nonvioce/Someone-s-calculator/releases/tag/v1.2.0",
  "body":"修复了指数间距","assets":[
    {"name":"app-arm64-v8a-release.apk","browser_download_url":"https://example.com/app.apk"}
  ]}]''';
      final r = await make(body).check();
      expect(r.status, UpdateStatus.available);
      expect(r.latestVersion, 'v1.2.0');
      expect(r.downloadUrl, 'https://example.com/app.apk');
      expect(r.notes, '修复了指数间距');
      expect(r.hasDownload, isTrue);
    });

    test('没有 APK 资源 → 退化成 release 页面', () async {
      const body = '''
[{"tag_name":"2.0.0","html_url":"https://github.com/nonvioce/Someone-s-calculator/releases/tag/2.0.0","assets":[]}]''';
      final r = await make(body).check();
      expect(r.status, UpdateStatus.available);
      expect(r.downloadUrl, contains('/releases/tag/2.0.0'));
    });

    test('版本不比当前新 → 已是最新版本', () async {
      final r = await make('[{"tag_name":"v1.0.0","assets":[]}]').check();
      expect(r.status, UpdateStatus.upToDate);
      expect(r.hasDownload, isFalse);
    });
  });

  group('异常', () {
    test('网络异常 → failed，不抛到界面上', () async {
      final r = await make('', error: 'SocketException: 无网络').check();
      expect(r.status, UpdateStatus.failed);
      expect(r.message, contains('检查失败'));
    });

    test('读版本号失败 → failed，不抛到界面上', () async {
      // 回归：`_appVersion()` 原来在 try 之外，它抛了异常会直接冒到调用方，
      // 设置面板上「正在连接 GitHub…」就永远转下去。
      final checker = UpdateChecker(
        fetch: (_) async => const HttpReply(200, '[]'),
        appVersion: () async => throw StateError('通道没注册'),
        openUrl: (_) async => true,
      );

      final r = await checker.check();

      expect(r.status, UpdateStatus.failed);
      expect(r.message, contains('读取当前版本失败'));
      expect(r.currentVersion, fallbackAppVersion);
    });

    test('读版本号失败时不会去联网', () async {
      var fetched = false;
      final checker = UpdateChecker(
        fetch: (_) async {
          fetched = true;
          return const HttpReply(200, '[]');
        },
        appVersion: () async => throw StateError('通道没注册'),
        openUrl: (_) async => true,
      );

      await checker.check();
      expect(fetched, isFalse);
    });

    test('HTTP 500 → failed', () async {
      final r = await make('oops', status: 500).check();
      expect(r.status, UpdateStatus.failed);
      expect(r.message, contains('500'));
    });

    test('不是 JSON → failed', () async {
      final r = await make('<html>').check();
      expect(r.status, UpdateStatus.failed);
      expect(r.message, contains('解析失败'));
    });
  });

  group('版本号比较', () {
    test('v 前缀、构建号、预发布后缀都忽略', () {
      expect(UpdateChecker.compareVersions('v1.2.3', '1.2.3'), 0);
      expect(UpdateChecker.compareVersions('1.0.0+5', '1.0.0'), 0);
      expect(UpdateChecker.compareVersions('2.0.0-beta', '2.0.0'), 0);
      expect(UpdateChecker.compareVersions('1.10.0', '1.9.9'), 1);
      expect(UpdateChecker.compareVersions('1.0', '1.0.1'), -1);
    });
  });

  test('下载链接交给注入的 opener', () async {
    final opened = <String>[];
    final checker = UpdateChecker(
      fetch: (_) async => const HttpReply(200, '[]'),
      appVersion: () async => '1.0.0',
      openUrl: (url) async {
        opened.add(url);
        return true;
      },
    );
    expect(await checker.openDownload('https://example.com/app.apk'), isTrue);
    expect(opened, ['https://example.com/app.apk']);
  });

  test('检查地址指向指定仓库', () {
    expect(UpdateChecker.releasesUri.path,
        '/repos/nonvioce/Someone-s-calculator/releases');
  });
}
