import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';

import 'update_check_core.dart' as core;

/// GitHub Release 的**手动**检查。
///
/// 刻意不做启动检查、定时检查、后台检查 —— 只有用户在设置里点「检查更新」
/// 才会联网。查的是 releases 列表而不是 `/latest`：仓库目前一个 release 都没有，
/// `/latest` 返回 404，列表返回 `[]`，两者都能明确表达"暂无版本"。

/// 与原生侧约定好的通道：读当前版本号、用浏览器打开下载链接。
const MethodChannel updateChannel = MethodChannel('com.nonvioce.cal/update');

/// 兜底版本号。正常情况由原生侧返回真实 versionName；
/// 桌面/测试环境没有这个通道时才用它。**改版本时记得同步 pubspec.yaml**。
const String fallbackAppVersion = '1.0.0';

typedef HttpFetch = Future<HttpReply> Function(Uri uri);
typedef VersionReader = Future<String> Function();
typedef UrlOpener = Future<bool> Function(String url);

class HttpReply {
  final int status;
  final String body;
  const HttpReply(this.status, this.body);
}

enum UpdateStatus {
  /// 仓库还没有发布任何版本（404 或空列表）。
  noRelease,

  /// 有版本，但不比当前新。
  upToDate,

  /// 发现更新的版本。
  available,

  /// 网络/解析出错。
  failed,
}

class UpdateResult {
  final UpdateStatus status;
  final String message;
  final String currentVersion;
  final String? latestVersion;
  final String? notes;

  /// APK 直链；没有 APK 资源时退化成 release 页面。
  final String? downloadUrl;
  final String? pageUrl;

  const UpdateResult({
    required this.status,
    required this.message,
    required this.currentVersion,
    this.latestVersion,
    this.notes,
    this.downloadUrl,
    this.pageUrl,
  });

  bool get hasDownload => downloadUrl != null && downloadUrl!.isNotEmpty;
}

class UpdateChecker {
  UpdateChecker({HttpFetch? fetch, VersionReader? appVersion, UrlOpener? openUrl})
      : _fetch = fetch ?? _httpGet,
        _appVersion = appVersion ?? _nativeAppVersion,
        _openUrl = openUrl ?? _nativeOpenUrl;

  static const String repo = 'nonvioce/Someone-s-calculator';
  static final Uri releasesUri =
      Uri.https('api.github.com', '/repos/$repo/releases');
  static final Uri releasesPage =
      Uri.https('github.com', '/$repo/releases');

  final HttpFetch _fetch;
  final VersionReader _appVersion;
  final UrlOpener _openUrl;

  /// 点「检查更新」时调用。
  Future<UpdateResult> check() async {
    // 读版本号也放进 try：它走原生通道，注入的 reader 也可能抛。
    // 放在外面的话异常会直接冒到调用方，面板上「正在连接…」永远转下去。
    String current;
    try {
      current = await _appVersion();
    } catch (e) {
      return UpdateResult(
        status: UpdateStatus.failed,
        message: '读取当前版本失败：${_brief(e)}',
        currentVersion: fallbackAppVersion,
      );
    }

    late final HttpReply reply;
    try {
      reply = await _fetch(releasesUri);
    } catch (e) {
      return UpdateResult(
        status: UpdateStatus.failed,
        message: '检查失败：${_brief(e)}',
        currentVersion: current,
      );
    }

    if (reply.status == 404) {
      return UpdateResult(
        status: UpdateStatus.noRelease,
        message: '仓库还没有发布任何版本',
        currentVersion: current,
      );
    }
    if (reply.status != 200) {
      return UpdateResult(
        status: UpdateStatus.failed,
        message: 'GitHub 返回 HTTP ${reply.status}',
        currentVersion: current,
      );
    }

    try {
      final decoded = jsonDecode(reply.body);
      if (decoded is! List || decoded.isEmpty) {
        return UpdateResult(
          status: UpdateStatus.noRelease,
          message: '仓库还没有发布任何版本',
          currentVersion: current,
        );
      }

      final r = _latestRelease(decoded);
      if (r == null) {
        return UpdateResult(
          status: UpdateStatus.noRelease,
          message: '仓库还没有发布任何版本',
          currentVersion: current,
        );
      }
      final tag = '${r['tag_name'] ?? ''}';
      final page = '${r['html_url'] ?? ''}';
      final notes = (r['body'] as String?)?.trim();

      String? apk;
      for (final a in (r['assets'] as List?) ?? const []) {
        final asset = (a as Map).cast<String, dynamic>();
        final name = '${asset['name'] ?? ''}'.toLowerCase();
        if (name.endsWith('.apk')) {
          final url = '${asset['browser_download_url'] ?? ''}';
          if (url.isNotEmpty) apk = url;
          break;
        }
      }
      final download = apk ?? (page.isNotEmpty ? page : releasesPage.toString());

      final cmp = compareVersions(tag, current);
      if (cmp <= 0) {
        return UpdateResult(
          status: UpdateStatus.upToDate,
          message: '已是最新版本 $current',
          currentVersion: current,
          latestVersion: tag,
        );
      }
      return UpdateResult(
        status: UpdateStatus.available,
        message: '发现新版本 $tag（当前 $current）',
        currentVersion: current,
        latestVersion: tag,
        notes: (notes == null || notes.isEmpty) ? null : notes,
        downloadUrl: download,
        pageUrl: page.isNotEmpty ? page : releasesPage.toString(),
      );
    } catch (e) {
      return UpdateResult(
        status: UpdateStatus.failed,
        message: '版本信息解析失败：${_brief(e)}',
        currentVersion: current,
      );
    }
  }

  /// 点「下载」时调用：交给系统浏览器／下载管理器。
  Future<bool> openDownload(String url) => _openUrl(url);

  /// 在未 draft 的 release 里取版本号最大的那个。
  ///
  /// 列表按创建时间倒序返回，重发一个旧版本时它会排在最前面；直接取
  /// `decoded.first` 会把旧版本当成最新。这里用 [compareVersions] 选最大。
  /// 没有可用的 release（空列表、全是 draft）时返回 null。
  static Map<String, dynamic>? _latestRelease(List<dynamic> releases) {
    Map<String, dynamic>? best;
    var bestTag = '';
    for (final item in releases) {
      if (item is! Map) continue;
      final release = item.cast<String, dynamic>();
      if (release['draft'] == true) continue;
      final tag = '${release['tag_name'] ?? ''}';
      if (best == null || compareVersions(tag, bestTag) > 0) {
        best = release;
        bestTag = tag;
      }
    }
    return best;
  }

  /// 语义版本比较（SemVer 2.0.0 优先级规则），返回 -1 / 0 / 1。
  ///
  /// 实现与完整规则说明在 `lib/update_check_core.dart`（无 Flutter 依赖，
  /// golden 生成器导入同一份实现）；这里只做静态委托，公开 API 与行为不变。
  static int compareVersions(String a, String b) => core.compareVersions(a, b);

  static String _brief(Object e) {
    final s = '$e'.replaceAll(RegExp(r'\s+'), ' ');
    return s.length > 72 ? '${s.substring(0, 72)}…' : s;
  }
}

/// 默认的 HTTP GET。GitHub API 要求 User-Agent；加超时，别把界面卡住。
Future<HttpReply> _httpGet(Uri uri) async {
  final client = HttpClient()..connectionTimeout = const Duration(seconds: 8);
  try {
    final request = await client.getUrl(uri);
    request.headers
      ..set(HttpHeaders.acceptHeader, 'application/vnd.github+json')
      ..set(HttpHeaders.userAgentHeader, 'Someone-s-calculator')
      ..set('X-GitHub-Api-Version', '2022-11-28');
    final response = await request.close().timeout(const Duration(seconds: 10));
    final body = await response
        .transform(utf8.decoder)
        .join()
        .timeout(const Duration(seconds: 10));
    return HttpReply(response.statusCode, body);
  } finally {
    client.close(force: true);
  }
}

Future<String> _nativeAppVersion() async {
  try {
    final v = await updateChannel.invokeMethod<String>('appVersion');
    if (v != null && v.isNotEmpty) return v;
  } on MissingPluginException {
    // 非 Android 平台或测试环境
  } on PlatformException {
    // 原生侧没注册该通道
  }
  return fallbackAppVersion;
}

Future<bool> _nativeOpenUrl(String url) async {
  try {
    return await updateChannel.invokeMethod<bool>('openUrl', {'url': url}) ??
        false;
  } on MissingPluginException {
    return false;
  } on PlatformException {
    return false;
  }
}
