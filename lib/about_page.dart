import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

/// 与 pubspec.yaml 的 version 保持一致（去掉 +build 号），CI 会校验，改版本时两边一起改
const String kAppVersion = '1.2.0-beta.1';

const _repoUrl = 'https://github.com/nonvioce/Someone-s-calculator';

/// 名称、版本、协议、来源链接；展示文案照 NOTICE.md 原样写。
const _dependencies = <({
  String name,
  String version,
  String license,
  String url,
})>[
  (
    name: 'Flutter SDK',
    version: '—',
    license: 'BSD-3-Clause',
    url: 'https://flutter.dev',
  ),
  (
    name: 'flutter_math_fork',
    version: '0.7.4',
    license: 'Apache-2.0',
    url: 'https://pub.dev/packages/flutter_math_fork',
  ),
  (
    name: 'provider',
    version: '6.1.5+1',
    license: 'MIT',
    url: 'https://pub.dev/packages/provider',
  ),
  (
    name: 'path_provider',
    version: '2.1.6',
    license: 'BSD-3-Clause',
    url: 'https://pub.dev/packages/path_provider',
  ),
  (
    name: 'fl_chart',
    version: '1.2.0',
    license: 'MIT',
    url: 'https://pub.dev/packages/fl_chart',
  ),
  (
    name: 'cupertino_icons',
    version: '1.0.8',
    license: 'MIT',
    url: 'https://pub.dev/packages/cupertino_icons',
  ),
  (
    name: 'meta',
    version: '1.19.0',
    license: 'BSD-3-Clause',
    url: 'https://pub.dev/packages/meta',
  ),
  (
    name: 'Symja / matheclipse',
    version: '3.2.0',
    license: 'LGPL-3.0',
    url: 'https://github.com/axkr/symja_android_library',
  ),
  (
    name: 'flutter_lints（仅开发）',
    version: '6.0.0',
    license: 'BSD-3-Clause',
    url: 'https://pub.dev/packages/flutter_lints',
  ),
];

/// 没有 url_launcher：点链接复制完整地址，再提示一声。
///
/// 写剪贴板也可能失败（通道没注册、系统拒绝），失败时要有明确反馈 ——
/// 没复制成却提示「已复制」，用户会以为地址在剪贴板里。
Future<void> _copyLink(BuildContext context, String url) async {
  var ok = true;
  try {
    await Clipboard.setData(ClipboardData(text: url));
  } catch (_) {
    ok = false;
  }
  if (!context.mounted) return;
  ScaffoldMessenger.of(context).showSnackBar(
    SnackBar(content: Text(ok ? '链接已复制' : '复制失败，请手动输入：$url')),
  );
}

Widget _sectionTitle(BuildContext context, String title, {bool first = false}) {
  final primary = Theme.of(context).colorScheme.primary;
  return Padding(
    padding: EdgeInsets.only(top: first ? 0 : 18, bottom: 8),
    child: Text(
      title,
      style: Theme.of(context).textTheme.labelLarge?.copyWith(color: primary) ??
          TextStyle(color: primary),
    ),
  );
}

Widget _row({required Widget title, required Widget value}) {
  return Padding(
    padding: const EdgeInsets.symmetric(vertical: 6),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(child: title),
        const SizedBox(width: 8),
        Flexible(child: value),
      ],
    ),
  );
}

class AboutPage extends StatelessWidget {
  const AboutPage({super.key});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Scaffold(
      appBar: AppBar(title: const Text('关于')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
        children: [
          const Text(
            '某人的计算器 2',
            style: TextStyle(fontSize: 20, fontWeight: FontWeight.w600),
          ),
          const SizedBox(height: 4),
          Text(
            '版本 $kAppVersion',
            style: TextStyle(fontSize: 12, color: colors.onSurfaceVariant),
          ),
          const SizedBox(height: 8),
          const Text(
            '运行在 Android 上的符号计算器：Flutter 做界面，Symja 做符号运算。',
            style: TextStyle(fontSize: 13),
          ),
          _sectionTitle(context, '作者与许可', first: true),
          _row(title: const Text('作者'), value: const Text('nonvioce')),
          GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: () => _copyLink(context, _repoUrl),
            child: _row(
              title: const Text('开源仓库'),
              value: const Text(
                'github.com/nonvioce/Someone-s-calculator',
                style: TextStyle(decoration: TextDecoration.underline),
              ),
            ),
          ),
          _row(
            title: const Text('本软件协议'),
            value: Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                const Text('MIT'),
                Text(
                  'Copyright (c) 2026 nonvioce',
                  style: TextStyle(
                    fontSize: 12,
                    color: colors.onSurfaceVariant,
                  ),
                ),
              ],
            ),
          ),
          _sectionTitle(context, '第三方依赖'),
          for (final dep in _dependencies)
            _row(
              title: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    dep.name,
                    style: const TextStyle(
                      fontFamily: 'monospace',
                      fontSize: 13,
                    ),
                  ),
                  Text(
                    dep.version,
                    style: TextStyle(
                      fontSize: 12,
                      color: colors.onSurfaceVariant,
                    ),
                  ),
                  const SizedBox(height: 2),
                  GestureDetector(
                    onTap: () => _copyLink(context, dep.url),
                    child: Text(
                      dep.url,
                      style: TextStyle(
                        fontSize: 11,
                        color: colors.onSurfaceVariant,
                      ),
                    ),
                  ),
                ],
              ),
              value: Text(
                dep.license,
                style: TextStyle(fontSize: 12, color: colors.primary),
              ),
            ),
          _sectionTitle(context, 'LGPL 说明'),
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 6),
            child: Text(
              '本软件静态链接了 LGPL-3.0 的 Symja / matheclipse-core（含 '
              'matheclipse-parser、matheclipse-external）。这些库不受本软件 MIT '
              '协议约束；仓库提供完整源码与 Gradle 配置（'
              'android/app/build.gradle.kts 中的 '
              'implementation("org.matheclipse:matheclipse-core:3.2.0") '
              '即替换点），可自行修改并重新链接。完整第三方声明见仓库的 '
              'NOTICE.md，LGPL-3.0 与 GPL-3.0 全文见 LICENSES/ 目录。',
              style: TextStyle(fontSize: 12, height: 1.5),
            ),
          ),
          _sectionTitle(context, '致谢'),
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 6),
            child: Text(
              '界面排版参考 TeX 的基线模型；函数面板的说明文本来自 Symja 文档。',
              style: TextStyle(fontSize: 12),
            ),
          ),
        ],
      ),
    );
  }
}
