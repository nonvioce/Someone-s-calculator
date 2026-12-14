import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import 'plugins.dart';
import 'settings.dart';
import 'theme/md3_tokens.dart';

/// 工具网格：可搜索的插件入口。
///
/// 工具页面的实现全部在 lib/tools/ 下（从 mathtool2 搬过来的那批）。
/// **计算一律交给 Symja**，走 lib/tools/tool_kit.dart 那套外壳；Dart 侧只有
/// 绘图采样和排版。原来那批纯 Dart 的算法（rational / math_expressions）
/// 已经全部撤掉 —— 同一个算式不该有 Dart 和 Symja 两份实现。
class ToolsPage extends StatefulWidget {
  const ToolsPage({super.key});

  @override
  State<ToolsPage> createState() => _ToolsPageState();
}

class _ToolsPageState extends State<ToolsPage> {
  final _search = TextEditingController();
  String _q = '';

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final items = kTools.where((t) => t.matches(_q)).toList();

    // 现在有 AppBar 了：状态栏由 Scaffold 的顶栏让开，不需要自己算。
    // 这页是推入的路由，左上角的返回箭头回计算器；没有底部栏要避让。
    return Scaffold(
      appBar: AppBar(
        toolbarHeight: 44,
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          tooltip: '返回计算器',
          onPressed: () => Navigator.maybePop(context),
        ),
      ),
      body: SafeArea(
        bottom: false,
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(
                Md3Space.space200,
                Md3Space.space150,
                Md3Space.space200,
                Md3Space.space100,
              ),
              child: TextField(
                controller: _search,
                decoration: InputDecoration(
                  isDense: true,
                  hintText: '搜索工具（支持拼音首字母）',
                  prefixIcon: const Icon(Icons.search),
                  suffixIcon: _q.isEmpty
                      ? null
                      : IconButton(
                          icon: const Icon(Icons.clear),
                          onPressed: () {
                            _search.clear();
                            setState(() => _q = '');
                          },
                        ),
                  // 不写 border：圆角/描边交给 inputDecorationTheme 的 token。
                ),
                onChanged: (v) => setState(() => _q = v),
              ),
            ),
            Expanded(
              child: items.isEmpty
                  ? const Center(child: Text('没有匹配的工具'))
                  : GridView.builder(
                      padding: const EdgeInsets.fromLTRB(
                        Md3Space.space200,
                        Md3Space.space100,
                        Md3Space.space200,
                        Md3Space.space200,
                      ),
                      gridDelegate:
                          const SliverGridDelegateWithFixedCrossAxisCount(
                        crossAxisCount: 2,
                        mainAxisSpacing: Md3Space.space150,
                        crossAxisSpacing: Md3Space.space150,
                        childAspectRatio: 1.5,
                      ),
                      itemCount: items.length,
                      itemBuilder: (_, i) {
                        final t = items[i];
                        return _ToolCard(
                          plugin: t,
                          onTap: () => Navigator.of(context).push(
                            MaterialPageRoute<void>(
                              builder: (_) => t.build(),
                              settings: RouteSettings(name: t.name),
                            ),
                          ),
                        );
                      },
                    ),
            ),
          ],
        ),
      ),
    );
  }
}

class _ToolCard extends StatelessWidget {
  const _ToolCard({
    required this.plugin,
    required this.onTap,
  });

  final ToolPlugin plugin;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    // E-Ink 下卡片一律白底黑字黑框 —— 容器色经过灰阶仍是深浅不一的灰块，
    // 墨水屏上不好看也不好认（1px 纯黑描边是 E-Ink 规则，不走 token 色）。
    final eInk = context.watch<AppSettings>().eInk;
    final scheme = Theme.of(context).colorScheme;

    // 卡片统一用主题 Card 的容器角色（M3 filled card 的 surfaceContainerHighest），
    // 不再按 index 发一套彩虹色：同一类工具入口用同一个角色，层级靠
    // container 色阶 + 图标表达，而不是随机色块。
    final cardColor = Theme.of(context).cardTheme.color ??
        scheme.surfaceContainerHighest;
    final fg = eInk ? Colors.black : scheme.onSurface;
    // 图标用 primary 做唯一的强调点（卡片里只有一个视觉最强点，A2）。
    final iconColor = eInk ? Colors.black : scheme.primary;

    // 圆角与主题 cardTheme 一致（medium 12）；E-Ink 主题也是同一档 + 描边。
    final cardShape = Theme.of(context).cardTheme.shape;
    final radius = cardShape is RoundedRectangleBorder &&
            cardShape.borderRadius is BorderRadius
        ? cardShape.borderRadius as BorderRadius
        : Md3ShapeTokens.mediumRadius;

    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        borderRadius: radius,
        child: Ink(
          decoration: BoxDecoration(
            borderRadius: radius,
            color: eInk ? Colors.white : cardColor,
            border: eInk ? Border.all(color: Colors.black) : null,
          ),
          padding: const EdgeInsets.all(Md3Space.space175),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              // 26 是图标的视觉尺寸，间距 token 没有对应档，保持原值。
              Icon(plugin.icon, color: iconColor, size: 26),
              Text(
                plugin.name,
                style: Md3TypeScale.titleMedium.copyWith(color: fg),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
