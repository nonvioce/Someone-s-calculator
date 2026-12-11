import 'package:flutter/material.dart';

import 'theme/md3_tokens.dart';

/// 顶栏里的一排图标：收起时只有一个菜单按钮，展开时向右长出一排图标。
///
/// 为什么改成图标条而不是抽屉：抽屉要从左侧滑出整屏，会把计算器键盘整个
/// 遮住；图标条只占顶栏那一条（高度跟顶栏一致），展开时计算器照常能用。
/// 又只要图标不要汉字 —— 顶栏空间紧张，文字会把右侧的「精确/近似」和
/// 「函数面板」挤出屏幕。
class NavRailItem {
  const NavRailItem({
    required this.icon,
    required this.tooltip,
    required this.onTap,
  });

  final IconData icon;

  /// 仅用于无障碍与测试定位，界面上不显示文字。
  final String tooltip;

  final VoidCallback onTap;
}

/// 只占顶栏一条的图标条。配色由调用方传入的 [eInk] 决定，不自己读 Provider，
/// 测试可以只 pump 这一个 widget，不必启动整个 App。
class NavRail extends StatelessWidget {
  const NavRail({
    super.key,
    required this.items,
    required this.expanded,
    required this.onToggle,
    this.eInk = false,
  });

  final List<NavRailItem> items;
  final bool expanded;
  final VoidCallback onToggle;
  final bool eInk;

  @override
  Widget build(BuildContext context) {
    // 墨水屏上只有纯黑纯白最稳：图标若跟着 M3 默认的灰走，经过灰阶滤镜
    // 会糊成一片浅灰，看着像没画出来。普通模式用语义色，不写死色值。
    final scheme = Theme.of(context).colorScheme;
    final Color iconColor = eInk ? Colors.black : scheme.onSurfaceVariant;
    final Color selectedIconColor = eInk ? Colors.black : scheme.onSecondaryContainer;
    // 展开态是唯一的"选中"语义：给它 M3 指示器色 + full 圆角。
    // E-Ink 下指示器仍是白底黑图标，不引入灰色。
    final Color selectedBackground = eInk ? Colors.white : scheme.secondaryContainer;
    final fullShape = Md3ShapeTokens.resolve(Md3ComponentShapes.iconButton);

    // `IconButton.styleFrom` 没有 `selectedBackgroundColor`；选中态背景只能用
    // `ButtonStyle` + `WidgetStateProperty` 表达。未选中时透明，选中时是
    // M3 指示器色（E-Ink 下固定纯白，不落到灰色 secondaryContainer）。
    final menu = IconButton(
      isSelected: expanded,
      style: ButtonStyle(
        shape: WidgetStatePropertyAll<OutlinedBorder>(fullShape),
        backgroundColor: WidgetStateProperty.resolveWith<Color?>(
          (states) => states.contains(WidgetState.selected)
              ? selectedBackground
              : Colors.transparent,
        ),
      ),
      icon: Icon(
        expanded ? Icons.close : Icons.menu,
        color: expanded ? selectedIconColor : iconColor,
      ),
      tooltip: expanded ? '收起菜单' : '菜单',
      onPressed: onToggle,
    );

    if (!expanded) return menu;

    // 窄屏时用横向滚动兜底：图标条不能把右侧的「精确/近似」「函数面板」
    // 挤出屏幕，也不允许溢出报错。整条高度不变，键盘照常可用。
    final icons = Flexible(
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (var i = 0; i < items.length; i++) ...[
              if (i > 0) const SizedBox(width: Md3Space.space50),
              Tooltip(
                message: items[i].tooltip,
                child: IconButton(
                  style: IconButton.styleFrom(shape: fullShape),
                  icon: Icon(items[i].icon, color: iconColor),
                  onPressed: items[i].onTap,
                ),
              ),
            ],
          ],
        ),
      ),
    );

    return Container(
      key: const ValueKey('nav-rail-bar'),
      decoration: eInk
          ? const BoxDecoration(
              color: Colors.white,
              border: Border(
                bottom: BorderSide(color: Colors.black, width: 1),
              ),
            )
          : null,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [menu, icons],
      ),
    );
  }
}
