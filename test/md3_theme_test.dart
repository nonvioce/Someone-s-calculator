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

  BorderRadius radiusOf(ShapeBorder? shape) =>
      (shape! as RoundedRectangleBorder).borderRadius as BorderRadius;

  /// `ButtonStyle.shape` 是 WidgetStateProperty；取默认态（无状态）的形状。
  OutlinedBorder? buttonShape(ButtonStyle? style) =>
      style?.shape?.resolve(<WidgetState>{});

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

    test('形状档位映射覆盖 shapes.json 十档', () {
      const expected = <Md3ShapeTier, OutlinedBorder>{
        Md3ShapeTier.none: Md3ShapeTokens.noneShape,
        Md3ShapeTier.extraSmall: Md3ShapeTokens.extraSmallShape,
        Md3ShapeTier.small: Md3ShapeTokens.smallShape,
        Md3ShapeTier.medium: Md3ShapeTokens.mediumShape,
        Md3ShapeTier.large: Md3ShapeTokens.largeShape,
        Md3ShapeTier.largeIncreased: Md3ShapeTokens.largeIncreasedShape,
        Md3ShapeTier.extraLarge: Md3ShapeTokens.extraLargeShape,
        Md3ShapeTier.extraLargeIncreased:
            Md3ShapeTokens.extraLargeIncreasedShape,
        Md3ShapeTier.extraExtraLarge: Md3ShapeTokens.extraExtraLargeShape,
        Md3ShapeTier.full: Md3ShapeTokens.fullShape,
      };

      expected.forEach((tier, shape) {
        expect(Md3ShapeTokens.resolve(tier), shape, reason: '$tier');
      });
      expect(Md3ShapeTokens.resolve(Md3ShapeTier.full), isA<StadiumBorder>());

      // 十档的 dp 值逐项钉死，防止 token 被误改。
      expect(Md3ShapeTokens.none, 0);
      expect(Md3ShapeTokens.extraSmall, 4);
      expect(Md3ShapeTokens.small, 8);
      expect(Md3ShapeTokens.medium, 12);
      expect(Md3ShapeTokens.large, 16);
      expect(Md3ShapeTokens.largeIncreased, 20);
      expect(Md3ShapeTokens.extraLarge, 28);
      expect(Md3ShapeTokens.extraLargeIncreased, 32);
      expect(Md3ShapeTokens.extraExtraLarge, 48);
    });

    test('组件主题 shape 取自 token 映射', () {
      final theme = buildCalTheme(eInk: false);

      // none：app bar / list tile / snackbar（官方未给圆角）。
      expect(theme.appBarTheme.shape, Md3ShapeTokens.noneShape);
      expect(theme.listTileTheme.shape, Md3ShapeTokens.noneShape);
      expect(theme.snackBarTheme.shape, Md3ShapeTokens.noneShape);

      // medium(12)：card。
      expect(theme.cardTheme.shape, Md3ShapeTokens.mediumShape);
      expect(radiusOf(theme.cardTheme.shape), Md3ShapeTokens.mediumRadius);

      // extraLarge(28)：dialog；bottom sheet 只圆顶部两角。
      expect(theme.dialogTheme.shape, Md3ShapeTokens.extraLargeShape);
      expect(radiusOf(theme.dialogTheme.shape), Md3ShapeTokens.extraLargeRadius);
      expect(theme.bottomSheetTheme.shape, Md3ShapeTokens.extraLargeTopShape);
      expect(
        radiusOf(theme.bottomSheetTheme.shape),
        Md3ShapeTokens.extraLargeTopRadius,
      );

      // full：按钮类与 nav rail 指示器。
      expect(
          buttonShape(theme.filledButtonTheme.style), Md3ShapeTokens.fullShape);
      expect(
          buttonShape(theme.textButtonTheme.style), Md3ShapeTokens.fullShape);
      expect(buttonShape(theme.outlinedButtonTheme.style),
          Md3ShapeTokens.fullShape);
      expect(
          buttonShape(theme.iconButtonTheme.style), Md3ShapeTokens.fullShape);
      expect(theme.navigationRailTheme.indicatorShape,
          Md3ShapeTokens.fullShape);

      // small(8)：chip。
      expect(theme.chipTheme.shape, Md3ShapeTokens.smallShape);
      expect(radiusOf(theme.chipTheme.shape), Md3ShapeTokens.smallRadius);

      // extraSmall(4)：输入框的描边圆角。
      final inputBorder =
          theme.inputDecorationTheme.border! as OutlineInputBorder;
      expect(inputBorder.borderRadius, Md3ComponentShapes.inputFieldRadius);
      expect(inputBorder.borderRadius, Md3ShapeTokens.extraSmallRadius);
    });

    test('普通图表调色板：只用强调三组配对，不把 error 红当数据序列', () {
      final scheme = buildCalTheme(eInk: false).colorScheme;
      final palette = Md3ChartPalette.fromScheme(scheme);

      expect(palette.length, 6, reason: '3 个实色 + 3 个 container');
      final colors = [for (final s in palette.series) s.$1];
      expect(colors.toSet().length, colors.length, reason: '序列色不能重复');
      expect(colors, isNot(contains(scheme.error)),
          reason: 'error 是静态语义色，只留给错误态');
      expect(colors, contains(scheme.primary));
      expect(colors, contains(scheme.primaryContainer));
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

    test('图表调色板：E-Ink 是五档可区分灰阶 + 1px 黑描边', () {
      final palette = buildCalTheme(eInk: true).extension<Md3ChartPalette>();
      expect(palette, isNotNull, reason: 'E-Ink 主题没有登记图表调色板');

      final colors = [for (final s in palette!.series) s.$1];
      expect(colors.toSet().length, colors.length, reason: '灰阶不能重复');
      expect(colors.length, greaterThanOrEqualTo(5));
      // 白底上最深的一档必须是黑，最浅一档也不能是纯白（否则等于没画）。
      expect(colors.first, Colors.black);
      expect(colors, isNot(contains(Colors.white)));

      // 柱 / 饼扇区 / 堆叠段的描边：1px 黑，保证浅灰也在白底上有边界。
      expect(palette.border.color, Colors.black);
      expect(palette.border.width, 1);
      expect(palette.border.style, BorderStyle.solid);
    });

    test('E-Ink 组件的形状仍来自 token，不因覆盖丢失', () {
      final theme = buildCalTheme(eInk: true);

      expect(theme.listTileTheme.shape, Md3ShapeTokens.noneShape);
      expect(theme.snackBarTheme.shape, Md3ShapeTokens.noneShape);
      expect(theme.chipTheme.shape, Md3ShapeTokens.smallShape);
      expect(theme.navigationRailTheme.indicatorShape,
          Md3ShapeTokens.fullShape);
    });
  });
}
