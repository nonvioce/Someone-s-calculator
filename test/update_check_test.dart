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
    test('v 前缀、空白、构建号忽略', () {
      expect(UpdateChecker.compareVersions('v1.2.3', '1.2.3'), 0);
      expect(UpdateChecker.compareVersions('  V1.2.3  ', '1.2.3'), 0);
      expect(UpdateChecker.compareVersions('1.0.0+5', '1.0.0'), 0);
      expect(UpdateChecker.compareVersions('v1.2.0+13', '1.2.0+12'), 0);
    });

    test('主次修订号按数字比较，缺失段按 0', () {
      expect(UpdateChecker.compareVersions('1.10.0', '1.9.9'), 1);
      expect(UpdateChecker.compareVersions('1.0', '1.0.1'), -1);
      expect(UpdateChecker.compareVersions('1.0', '1.0.0'), 0);
    });

    test('同一 base 的 prerelease 按段号递增（老板的 beta.4 → beta.5）', () {
      expect(
        UpdateChecker.compareVersions('1.2.0-beta.4', '1.2.0-beta.5'),
        -1,
      );
      expect(
        UpdateChecker.compareVersions('1.2.0-beta.5', '1.2.0-beta.4'),
        1,
      );
    });

    test('正式版大于同 base 的 prerelease', () {
      expect(UpdateChecker.compareVersions('1.2.0-beta.5', '1.2.0'), -1);
      expect(UpdateChecker.compareVersions('1.2.0', '1.2.0-beta.5'), 1);
    });

    test('prerelease 前缀相同则段数少的更小', () {
      expect(
        UpdateChecker.compareVersions('1.2.0-beta.4', '1.2.0-beta.4.1'),
        -1,
      );
      expect(
        UpdateChecker.compareVersions('1.2.0-beta.4.1', '1.2.0-beta.4'),
        1,
      );
    });

    test('prerelease 数字段 < 非数字段，非数字段按 ASCII', () {
      expect(UpdateChecker.compareVersions('1.0.0-1', '1.0.0-alpha'), -1);
      expect(UpdateChecker.compareVersions('1.0.0-alpha', '1.0.0-beta'), -1);
      expect(UpdateChecker.compareVersions('1.0.0-beta', '1.0.0-rc.1'), -1);
    });

    test('无法解析的段按 0，不抛异常', () {
      expect(UpdateChecker.compareVersions('', '0.0.0'), 0);
      expect(UpdateChecker.compareVersions('x.y.z', '0.0.0'), 0);
      expect(UpdateChecker.compareVersions('1.2.0-', '1.2.0'), 0);
    });
  });

  group('候选版本选择', () {
    test('不取 decoded.first：重发旧版本排前面时仍选版本号最大的', () async {
      const body = '''
[{"tag_name":"v1.1.0","html_url":"https://example.com/old","assets":[]},
 {"tag_name":"v1.2.0-beta.5","html_url":"https://example.com/b5","assets":[]},
 {"tag_name":"v1.2.0-beta.4","html_url":"https://example.com/b4","assets":[]}]''';
      final r = await make(body, version: '1.2.0-beta.4').check();
      expect(r.status, UpdateStatus.available);
      expect(r.latestVersion, 'v1.2.0-beta.5');
      expect(r.downloadUrl, 'https://example.com/b5');
    });

    test('draft release 不参与选择', () async {
      const body = '''
[{"tag_name":"v2.0.0","draft":true,"assets":[]},
 {"tag_name":"v1.1.0","draft":false,"assets":[]}]''';
      final r = await make(body, version: '1.0.0').check();
      expect(r.status, UpdateStatus.available);
      expect(r.latestVersion, 'v1.1.0');
    });

    test('全是 draft → 还没有发布任何版本', () async {
      const body = '[{"tag_name":"v2.0.0","draft":true,"assets":[]}]';
      final r = await make(body).check();
      expect(r.status, UpdateStatus.noRelease);
    });

    test('最新候选不比当前新 → 已是最新（不提示升级到 beta）', () async {
      final r = await make(
        '[{"tag_name":"v1.2.0-beta.5","assets":[]}]',
        version: '1.2.0',
      ).check();
      expect(r.status, UpdateStatus.upToDate);
      expect(r.hasDownload, isFalse);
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
