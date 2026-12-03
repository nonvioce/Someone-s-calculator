import 'package:flutter/material.dart';

import 'about_page.dart';

/// 左上角菜单拉出的抽屉。三页共用，当前页那一条高亮。
/// MCP / 设置 / 关于也放这里：控制台顶栏和设置面板里的入口都撤了。
///
/// 不自己读 Provider：E-Ink 由调用方传进来，测试可以只 pump 这一个 widget，
/// 不必启动整个 App（也就绕开了设置读盘那条异步路径）。
class AppDrawer extends StatelessWidget {
  const AppDrawer({
    super.key,
    required this.index,
    required this.eInk,
    required this.onSelect,
    required this.onMcp,
    required this.onSettings,
    required this.onAbout,
  });

  final int index;
  final bool eInk;
  final ValueChanged<int> onSelect;
  final VoidCallback onMcp;
  final VoidCallback onSettings;
  final VoidCallback onAbout;

  static const _pages = <({IconData icon, String label})>[
    (icon: Icons.calculate_outlined, label: '计算器'),
    (icon: Icons.widgets_outlined, label: '工具'),
    (icon: Icons.terminal_outlined, label: '控制台'),
  ];

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;

    // 墨水屏上只有纯黑纯白最稳：M3 的默认 surface/选中色经过灰阶滤镜
    // 会糊成一片浅灰，默认色一旦跟着变白就成了白底白字。E-Ink 下每个
    // ListTile 显式给色；普通模式传 null，继续走原来的 M3 默认观感。
    final Color? tileColor = eInk ? Colors.white : null;
    final Color? textColor = eInk ? Colors.black : null;
    final Color? iconColor = eInk ? Colors.black : null;
    final Color? selectedColor = eInk ? Colors.white : null;
    final Color? selectedTileColor = eInk ? Colors.black : null;
    // 选中项是黑底，前后各隔一条黑线，免得黑底贴着白底糊在一起。
    const Divider eInkDivider = Divider(
      color: Colors.black,
      height: 1,
      thickness: 1,
    );
    const Divider eInkHeaderDivider = Divider(
      color: Colors.black,
      height: 1.5,
      thickness: 1.5,
    );

    return SafeArea(
      child: ListView(
        padding: EdgeInsets.zero,
        children: [
          SizedBox(
            height: 96,
            child: Padding(
              padding: const EdgeInsets.fromLTRB(16, 28, 16, 12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    '某人的计算器 2',
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: eInk ? Colors.black : null,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '版本 $kAppVersion',
                    style: TextStyle(
                      fontSize: 12,
                      color: eInk ? Colors.black : scheme.onSurfaceVariant,
                    ),
                  ),
                ],
              ),
            ),
          ),
          if (eInk) eInkHeaderDivider,
          for (var i = 0; i < _pages.length; i++) ...[
            if (eInk && i > 0) eInkDivider,
            ListTile(
              leading: Icon(_pages[i].icon, color: iconColor),
              title: Text(_pages[i].label),
              selected: i == index,
              tileColor: tileColor,
              textColor: textColor,
              iconColor: iconColor,
              selectedColor: selectedColor,
              selectedTileColor: selectedTileColor,
              onTap: () => onSelect(i),
            ),
          ],
          if (eInk) eInkDivider else const Divider(),
          ListTile(
            leading: Icon(Icons.cloud_outlined, color: iconColor),
            title: const Text('MCP 服务器'),
            tileColor: tileColor,
            textColor: textColor,
            iconColor: iconColor,
            selectedColor: selectedColor,
            selectedTileColor: selectedTileColor,
            onTap: onMcp,
          ),
          if (eInk) eInkDivider,
          ListTile(
            leading: Icon(Icons.settings_outlined, color: iconColor),
            title: const Text('设置'),
            tileColor: tileColor,
            textColor: textColor,
            iconColor: iconColor,
            selectedColor: selectedColor,
            selectedTileColor: selectedTileColor,
            onTap: onSettings,
          ),
          if (eInk) eInkDivider,
          ListTile(
            leading: Icon(Icons.info_outline, color: iconColor),
            title: const Text('关于'),
            tileColor: tileColor,
            textColor: textColor,
            iconColor: iconColor,
            selectedColor: selectedColor,
            selectedTileColor: selectedTileColor,
            onTap: onAbout,
          ),
        ],
      ),
    );
  }
}
