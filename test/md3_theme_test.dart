// 主题 token 的回归：确认 ThemeData 真的用了知识库的数值，而不是又回到
// Flutter 默认值。只构造 ThemeData，不启动 App、不跑平台通道。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/main.dart';
import 'package:cal/theme/md3_tokens.dart';

void main() {
  /// 字阶逐项核对：字号 / 字重 / 字距，以及「行高 = height × fontSize」。
  void expectTypeStyle(TextStyle? actual, TextStyle expected, String name) {
    expect(actual, isNotNull, reason: '$name 不存在');
    expect(actual!.fontSize, expected.fontSize, reason: '$name fontSize');
    expect(actual.fontWeight, expected.fontWeight, reason: '$name fontWeight');
    expect(actual.letterSpacing, expected.letterSpacing,
        reason: '$name letterSpacing');
    expect(
      actual.height! * actual.fontSize!,
      closeTo(expected.height! * expected.fontSize!, 0.001),
      reason: '$name lineHeight',
    );
  }

  BorderRadius radiusOf(OutlinedBorder? shape) =>
      (shape! as RoundedRectangleBorder).borderRadius as BorderRadius;

  group('浅色主题', () {
    test('4 档代表字阶与 typography.json 一致', () {
      final text = buildCalTheme(eInk: false).textTheme;

      expectTypeStyle(
          text.displayLarge, Md3TypeScale.displayLarge, 'displayLarge');
      expectTypeStyle(text.titleMedium, Md3TypeScale.titleMedium, 'titleMedium');
      expectTypeStyle(text.bodyMedium, Md3TypeScale.bodyMedium, 'bodyMedium');
      expectTypeStyle(text.labelSmall, Md3TypeScale.labelSmall, 'labelSmall');

      // 再写死一份关键值，防止 token 自己写错时测试跟着一起错。
      expect(text.titleMedium!.fontSize, 16);
      expect(text.titleMedium!.fontWeight, FontWeight.w500);
      expect(text.titleMedium!.letterSpacing, 0.15);
      expect(text.titleMedium!.height! * 16, closeTo(24, 0.001));
    });

    test('Shapes 五档与 shapes.json 一致', () {
      final shapes = buildCalTheme(eInk: false).shapes;

      expect(radiusOf(shapes.extraSmall), Md3ShapeTokens.extraSmallRadius);
      expect(radiusOf(shapes.small), Md3ShapeTokens.smallRadius);
      expect(radiusOf(shapes.medium), Md3ShapeTokens.mediumRadius);
      expect(radiusOf(shapes.large), Md3ShapeTokens.largeRadius);
      expect(radiusOf(shapes.extraLarge), Md3ShapeTokens.extraLargeRadius);
    });
  });

  group('E-Ink 主题', () {
    test('白底黑字、outline 黑、卡片 0 阴影、1px 黑描边', () {
      final theme = buildCalTheme(eInk: true);

      expect(theme.colorScheme.surface, Colors.white);
      expect(theme.colorScheme.onSurface, Colors.black);
      expect(theme.colorScheme.outline, Colors.black);
      expect(theme.scaffoldBackgroundColor, Colors.white);
      expect(theme.textTheme.titleMedium!.color, Colors.black);

      expect(theme.cardTheme.elevation, 0);

      final cardShape = theme.cardTheme.shape! as RoundedRectangleBorder;
      expect(cardShape.side.color, Colors.black);
      expect(cardShape.side.width, 1);
      expect(cardShape.borderRadius, Md3ShapeTokens.mediumRadius);
    });

    test('E-Ink 覆盖不会把 token 字号一起改掉', () {
      final text = buildCalTheme(eInk: true).textTheme;
      expectTypeStyle(text.titleMedium, Md3TypeScale.titleMedium, 'titleMedium');
    });
  });
}
