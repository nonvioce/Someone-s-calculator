import 'package:flutter/material.dart';

/// 结果行的横向滚动视口：内容超宽时滚动查看，**不缩小字号**。
///
/// 计算器主结果区与控制台结果共用这一份实现，避免两处各写一套
/// `FittedBox(scaleDown)`，又回到「长结果被压得很小」的老问题。
///
/// [alignment] 决定内容比视口窄时贴哪边：主计算器结果靠右（保持原来的观感），
/// 控制台按阅读顺序靠左。内容比视口宽时一律从开头看起，横向滑动看剩下的部分。
Widget scrollableResultLine({
  Key? key,
  required Widget child,
  Alignment alignment = Alignment.centerRight,
}) {
  return LayoutBuilder(
    builder: (context, constraints) {
      final minWidth =
          constraints.hasBoundedWidth ? constraints.maxWidth : 0.0;
      return SingleChildScrollView(
        key: key,
        scrollDirection: Axis.horizontal,
        child: ConstrainedBox(
          constraints: BoxConstraints(minWidth: minWidth),
          child: Align(
            alignment: alignment,
            // 行尾留 2px：长行滑到底时内容不贴着框边，也暗示"这边还有/到头了"。
            child: Padding(
              padding: const EdgeInsets.only(right: 2),
              child: child,
            ),
          ),
        ),
      );
    },
  );
}
