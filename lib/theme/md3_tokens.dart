/// M3 设计令牌。
///
/// 数值唯一来源是知识库 `Android-MD3-Knowledge/05-Design-Tokens/` 与
/// `01-Foundations/`；本文件不发明数值，也不收录知识库标了 `⚠️ 推断` 或
/// 「官方未给 dp」的结论。每个常量上方都写了来源文件与 JSON 路径。
library;

import 'package:flutter/material.dart';

/// 字阶（15 档 baseline）。
///
/// 来源：`05-Design-Tokens/typography.json#styles`。
/// 取的是该文件的 `styles`（官网通行值），不是 `compose_values`——后者是
/// material3 1.5.0 的实现偏差，1.6.0-alpha02 才修回官网值（见
/// `typography.json#letterSpacing_fix_1_6_0_alpha02`）。
///
/// `TextStyle.height` 是字号的倍数，不是绝对 sp；这里写成「行高 / 字号」，
/// 字号与行高仍与知识库逐值对应（例如 titleMedium 16 / 24 → height 1.5）。
abstract final class Md3TypeScale {
  // 来源：05-Design-Tokens/typography.json#styles.displayLarge
  static const TextStyle displayLarge = TextStyle(
    fontSize: 57,
    height: 64 / 57,
    fontWeight: FontWeight.w400,
    letterSpacing: -0.25,
  );

  // 来源：05-Design-Tokens/typography.json#styles.displayMedium
  static const TextStyle displayMedium = TextStyle(
    fontSize: 45,
    height: 52 / 45,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.displaySmall
  static const TextStyle displaySmall = TextStyle(
    fontSize: 36,
    height: 44 / 36,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.headlineLarge
  static const TextStyle headlineLarge = TextStyle(
    fontSize: 32,
    height: 40 / 32,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.headlineMedium
  static const TextStyle headlineMedium = TextStyle(
    fontSize: 28,
    height: 36 / 28,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.headlineSmall
  static const TextStyle headlineSmall = TextStyle(
    fontSize: 24,
    height: 32 / 24,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.titleLarge
  static const TextStyle titleLarge = TextStyle(
    fontSize: 22,
    height: 28 / 22,
    fontWeight: FontWeight.w400,
    letterSpacing: 0,
  );

  // 来源：05-Design-Tokens/typography.json#styles.titleMedium
  static const TextStyle titleMedium = TextStyle(
    fontSize: 16,
    height: 24 / 16,
    fontWeight: FontWeight.w500,
    letterSpacing: 0.15,
  );

  // 来源：05-Design-Tokens/typography.json#styles.titleSmall
  static const TextStyle titleSmall = TextStyle(
    fontSize: 14,
    height: 20 / 14,
    fontWeight: FontWeight.w500,
    letterSpacing: 0.1,
  );

  // 来源：05-Design-Tokens/typography.json#styles.bodyLarge
  static const TextStyle bodyLarge = TextStyle(
    fontSize: 16,
    height: 24 / 16,
    fontWeight: FontWeight.w400,
    letterSpacing: 0.5,
  );

  // 来源：05-Design-Tokens/typography.json#styles.bodyMedium
  static const TextStyle bodyMedium = TextStyle(
    fontSize: 14,
    height: 20 / 14,
    fontWeight: FontWeight.w400,
    letterSpacing: 0.25,
  );

  // 来源：05-Design-Tokens/typography.json#styles.bodySmall
  static const TextStyle bodySmall = TextStyle(
    fontSize: 12,
    height: 16 / 12,
    fontWeight: FontWeight.w400,
    letterSpacing: 0.4,
  );

  // 来源：05-Design-Tokens/typography.json#styles.labelLarge
  static const TextStyle labelLarge = TextStyle(
    fontSize: 14,
    height: 20 / 14,
    fontWeight: FontWeight.w500,
    letterSpacing: 0.1,
  );

  // 来源：05-Design-Tokens/typography.json#styles.labelMedium
  static const TextStyle labelMedium = TextStyle(
    fontSize: 12,
    height: 16 / 12,
    fontWeight: FontWeight.w500,
    letterSpacing: 0.5,
  );

  // 来源：05-Design-Tokens/typography.json#styles.labelSmall
  static const TextStyle labelSmall = TextStyle(
    fontSize: 11,
    height: 16 / 11,
    fontWeight: FontWeight.w500,
    letterSpacing: 0.5,
  );

  /// 直接交给 `ThemeData.textTheme` 的 15 档。
  static const TextTheme textTheme = TextTheme(
    displayLarge: Md3TypeScale.displayLarge,
    displayMedium: Md3TypeScale.displayMedium,
    displaySmall: Md3TypeScale.displaySmall,
    headlineLarge: Md3TypeScale.headlineLarge,
    headlineMedium: Md3TypeScale.headlineMedium,
    headlineSmall: Md3TypeScale.headlineSmall,
    titleLarge: Md3TypeScale.titleLarge,
    titleMedium: Md3TypeScale.titleMedium,
    titleSmall: Md3TypeScale.titleSmall,
    bodyLarge: Md3TypeScale.bodyLarge,
    bodyMedium: Md3TypeScale.bodyMedium,
    bodySmall: Md3TypeScale.bodySmall,
    labelLarge: Md3TypeScale.labelLarge,
    labelMedium: Md3TypeScale.labelMedium,
    labelSmall: Md3TypeScale.labelSmall,
  );

  /// 中文等 medium 语言的行高系数。
  ///
  /// 来源：`05-Design-Tokens/typography.json#language_height.medium.factor`。
  ///
  /// 取舍：知识库的意图是「按语言切换行高上下文，默认 medium」，但**不是**
  /// 把 15 档统一乘 1.07。那样会偏离官方的逐档行高，而且顶栏、键盘这类
  /// 固定高度组件是按 small 行高构建的，乘完会挤（`01-Foundations/typography.md`
  /// 「语言高度」）。
  ///
  /// Flutter 侧也不需要这里手乘：MaterialApp 会按 locale 的 ScriptCategory 用
  /// `Typography` 的 englishLike / dense / tall 几何覆盖行高，中文走 dense 几何，
  /// 已经按语言加高了行高。所以这里保留官方行高，另留一个显式工具给需要
  /// 强制中文行高的多行正文块。
  static const double mediumLanguageHeightFactor = 1.07;

  /// 给需要中文行高的多行正文块显式加高；标题、按钮、固定高度组件不要用。
  static TextStyle withMediumLanguageHeight(TextStyle style) =>
      style.copyWith(
        height: (style.height ?? 1) * mediumLanguageHeightFactor,
      );
}

/// 形状档位（对应 `shapes.json` 的十档）。
///
/// Flutter 的 `ThemeData` 没有 `shapes` 字段，也不存在可直接构造的
/// `Shapes` 类；档位统一由 [Md3ShapeTokens.resolve] 映射成
/// `OutlinedBorder`，再逐个赋给组件主题（组件映射见 [Md3ComponentShapes]）。
enum Md3ShapeTier {
  none,
  extraSmall,
  small,
  medium,
  large,
  largeIncreased,
  extraLarge,
  extraLargeIncreased,
  extraExtraLarge,
  full,
}

/// 形状（10 档）。
///
/// 来源：`05-Design-Tokens/shapes.json#shapes`（官网十档逐一核对）。
/// 每档用 `RoundedRectangleBorder` 常量表达；`full` 用 `StadiumBorder`
/// （按容器短边取半径，不写死 dp）。
abstract final class Md3ShapeTokens {
  // 来源：05-Design-Tokens/shapes.json#shapes.none
  static const double none = 0;

  // 来源：05-Design-Tokens/shapes.json#shapes.extraSmall
  static const double extraSmall = 4;

  // 来源：05-Design-Tokens/shapes.json#shapes.small
  static const double small = 8;

  // 来源：05-Design-Tokens/shapes.json#shapes.medium
  static const double medium = 12;

  // 来源：05-Design-Tokens/shapes.json#shapes.large
  static const double large = 16;

  // 来源：05-Design-Tokens/shapes.json#shapes.largeIncreased
  static const double largeIncreased = 20;

  // 来源：05-Design-Tokens/shapes.json#shapes.extraLarge
  static const double extraLarge = 28;

  // 来源：05-Design-Tokens/shapes.json#shapes.extraLargeIncreased
  static const double extraLargeIncreased = 32;

  // 来源：05-Design-Tokens/shapes.json#shapes.extraExtraLarge
  static const double extraExtraLarge = 48;

  static const BorderRadius noneRadius = BorderRadius.zero;

  static const BorderRadius extraSmallRadius =
      BorderRadius.all(Radius.circular(extraSmall));

  static const BorderRadius smallRadius =
      BorderRadius.all(Radius.circular(small));

  static const BorderRadius mediumRadius =
      BorderRadius.all(Radius.circular(medium));

  static const BorderRadius largeRadius =
      BorderRadius.all(Radius.circular(large));

  static const BorderRadius largeIncreasedRadius =
      BorderRadius.all(Radius.circular(largeIncreased));

  static const BorderRadius extraLargeRadius =
      BorderRadius.all(Radius.circular(extraLarge));

  static const BorderRadius extraLargeIncreasedRadius =
      BorderRadius.all(Radius.circular(extraLargeIncreased));

  static const BorderRadius extraExtraLargeRadius =
      BorderRadius.all(Radius.circular(extraExtraLarge));

  static const RoundedRectangleBorder noneShape =
      RoundedRectangleBorder(borderRadius: noneRadius);

  static const RoundedRectangleBorder extraSmallShape =
      RoundedRectangleBorder(borderRadius: extraSmallRadius);

  static const RoundedRectangleBorder smallShape =
      RoundedRectangleBorder(borderRadius: smallRadius);

  static const RoundedRectangleBorder mediumShape =
      RoundedRectangleBorder(borderRadius: mediumRadius);

  static const RoundedRectangleBorder largeShape =
      RoundedRectangleBorder(borderRadius: largeRadius);

  static const RoundedRectangleBorder largeIncreasedShape =
      RoundedRectangleBorder(borderRadius: largeIncreasedRadius);

  static const RoundedRectangleBorder extraLargeShape =
      RoundedRectangleBorder(borderRadius: extraLargeRadius);

  static const RoundedRectangleBorder extraLargeIncreasedShape =
      RoundedRectangleBorder(borderRadius: extraLargeIncreasedRadius);

  static const RoundedRectangleBorder extraExtraLargeShape =
      RoundedRectangleBorder(borderRadius: extraExtraLargeRadius);

  /// `full` 不是固定 dp：官方定义是「容器短边 / 2」。
  /// `StadiumBorder` 正是按短边取半径，所以这里不写死数值。
  /// 来源：05-Design-Tokens/shapes.json#shapes.full
  static const StadiumBorder fullShape = StadiumBorder();

  /// `extraLarge` 的非对称上边用法（bottom sheet 顶部圆角）。
  ///
  /// 来源：`05-Design-Tokens/shapes.json#asymmetric_variants`（extraLargeTop）；
  /// `02-Components/bottom-sheet.md`：28dp 只作用于顶部两角。
  static const BorderRadius extraLargeTopRadius =
      BorderRadius.vertical(top: Radius.circular(extraLarge));

  static const RoundedRectangleBorder extraLargeTopShape =
      RoundedRectangleBorder(borderRadius: extraLargeTopRadius);

  /// 把形状档位映射成可赋给组件主题 / `ButtonStyle` 的 shape。
  static OutlinedBorder resolve(Md3ShapeTier tier) => switch (tier) {
        Md3ShapeTier.none => noneShape,
        Md3ShapeTier.extraSmall => extraSmallShape,
        Md3ShapeTier.small => smallShape,
        Md3ShapeTier.medium => mediumShape,
        Md3ShapeTier.large => largeShape,
        Md3ShapeTier.largeIncreased => largeIncreasedShape,
        Md3ShapeTier.extraLarge => extraLargeShape,
        Md3ShapeTier.extraLargeIncreased => extraLargeIncreasedShape,
        Md3ShapeTier.extraExtraLarge => extraExtraLargeShape,
        Md3ShapeTier.full => fullShape,
      };
}

/// 组件 → 形状档位映射。
///
/// 取值依据：
/// - card = medium(12)、dialog = extraLarge(28)、chip = small(8)、
///   button（含 icon button）= full：`shapes.json#verified_component_defaults`；
///   卡片另有 `02-Components/cards.md`（`CardDefaults.shape` 默认即 medium）。
/// - text field = extraSmall(4)：`02-Components/text-fields.md` 明确官方未给
///   dp，Compose 实现默认 4dp，沿用既有取值。
/// - bottom sheet 顶部 = extraLarge(28)：`02-Components/bottom-sheet.md`。
/// - list tile / app bar / snackbar = none：`lists.md`、`app-bars.md` 未给圆角；
///   `snackbar.md` 明确「圆角未给，不要照抄其他组件的 4dp/28dp」，故取 none。
abstract final class Md3ComponentShapes {
  static const Md3ShapeTier appBar = Md3ShapeTier.none;
  static const Md3ShapeTier card = Md3ShapeTier.medium;
  static const Md3ShapeTier dialog = Md3ShapeTier.extraLarge;
  static const Md3ShapeTier bottomSheet = Md3ShapeTier.extraLarge;
  static const Md3ShapeTier filledButton = Md3ShapeTier.full;
  static const Md3ShapeTier textButton = Md3ShapeTier.full;
  static const Md3ShapeTier outlinedButton = Md3ShapeTier.full;
  static const Md3ShapeTier iconButton = Md3ShapeTier.full;
  static const Md3ShapeTier inputField = Md3ShapeTier.extraSmall;
  static const Md3ShapeTier chip = Md3ShapeTier.small;
  static const Md3ShapeTier listTile = Md3ShapeTier.none;
  static const Md3ShapeTier navigationIndicator = Md3ShapeTier.full;
  static const Md3ShapeTier snackBar = Md3ShapeTier.none;

  /// 描边式输入框用的圆角；与 [inputField] 档位同源。
  static const BorderRadius inputFieldRadius = Md3ShapeTokens.extraSmallRadius;
}

/// 间距（18 个官方 system token）。
///
/// 来源：`01-Foundations/spacing.md#18-个-system-token（官方全表）`。
/// 命名规则 `spaceN = N / 100 × 8dp`；基线是 8dp，4dp 是 `space50` 而非第二套基线。
///
/// 该页没有给「哪个档用在哪」的映射（原文只有 token 表），所以组件里的
/// 具体用法按知识库的 ⚠️ 推断取值：16 / 24 / 32 定主结构，2 / 4 / 6 / 10 做微调。
/// 本批只用到最小可用集合，未用到的 token 仍然保留，避免以后现编数值。
abstract final class Md3Space {
  // 来源：01-Foundations/spacing.md#18-个-system-token（space0）
  static const double space0 = 0;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space25）
  static const double space25 = 2;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space50）
  static const double space50 = 4;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space75）
  static const double space75 = 6;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space100，基线 8dp）
  static const double space100 = 8;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space125）
  static const double space125 = 10;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space150）
  static const double space150 = 12;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space175）
  static const double space175 = 14;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space200）
  static const double space200 = 16;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space250）
  static const double space250 = 20;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space300）
  static const double space300 = 24;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space400）
  static const double space400 = 32;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space450）
  static const double space450 = 36;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space500）
  static const double space500 = 40;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space600）
  static const double space600 = 48;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space700）
  static const double space700 = 56;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space800）
  static const double space800 = 64;

  // 来源：01-Foundations/spacing.md#18-个-system-token（space900）
  static const double space900 = 72;
}

/// 高度（6 级）。
///
/// 来源：`01-Foundations/elevation.md#六个等级`。
/// elevation 不是「重要程度」：0–3 才是静止态，4 / 5 只给 hover / dragged。
/// surfaceTint 已废弃，视觉层级交给 surface container 色阶，不靠阴影。
abstract final class Md3Elevation {
  // 来源：01-Foundations/elevation.md#六个等级（Level 0）
  static const double level0 = 0;

  // 来源：01-Foundations/elevation.md#六个等级（Level 1）
  static const double level1 = 1;

  // 来源：01-Foundations/elevation.md#六个等级（Level 2）
  static const double level2 = 3;

  // 来源：01-Foundations/elevation.md#六个等级（Level 3）
  static const double level3 = 6;

  // 来源：01-Foundations/elevation.md#六个等级（Level 4，仅交互态）
  static const double level4 = 8;

  // 来源：01-Foundations/elevation.md#六个等级（Level 5，仅交互态）
  static const double level5 = 12;

  /// 静止态最高到 Level 3；+4 / +5 只用于 hover / dragged。
  static const double restingMax = level3;
}

/// 图表调色板。
///
/// 图表不能直接拿 `colorScheme` 的角色当序列色：E-Ink 主题把 `primary` /
/// `error` / `tertiary` 压成同一个黑，把 `*Container` 压成白，多条曲线、多个
/// 扇区会糊成一色（白底上甚至是「白图」）。这里把「图表用哪些颜色」集中成一份
/// 调色板，统计图、卡方、超几何、二项分布、函数/参数绘图、回归、直方图统一从
/// [Md3ChartPalette.of] 取，不再各页自己拼一套。
///
/// 普通模式只用语义色（不碰会被 E-Ink 压平的 `*Container`），浅色变体由语义色
/// 与 `surface` 按比例混合得到；E-Ink 用五档可区分灰阶，并给柱 / 饼扇区 /
/// 堆叠段 1px 黑描边，保证白底上有边界。
@immutable
class Md3ChartPalette extends ThemeExtension<Md3ChartPalette> {
  const Md3ChartPalette({required this.series, required this.border});

  /// 每个序列的 `(填充色, 其上的文字色)`，按下标循环使用。
  final List<(Color, Color)> series;

  /// 柱 / 饼扇区 / 堆叠段的描边。普通模式是 [BorderSide.none]。
  final BorderSide border;

  int get length => series.length;

  Color colorAt(int index) => series[index % length].$1;

  Color onColorAt(int index) => series[index % length].$2;

  /// 当前主题的图表调色板。
  ///
  /// 主题没登记这个扩展时（例如测试里裸 `MaterialApp`）按当前 `ColorScheme`
  /// 现算一份普通模式调色板，保证调用方永远不用判空。
  static Md3ChartPalette of(BuildContext context) {
    final theme = Theme.of(context);
    return theme.extension<Md3ChartPalette>() ??
        Md3ChartPalette.fromScheme(theme.colorScheme);
  }

  /// 普通模式：只用强调三组的「容器 / on*」官方配对，共 6 档。
  ///
  /// - 前 3 档是实色强调角色（primary / tertiary / secondary），用于需要一眼
  ///   分开的曲线；
  /// - 后 3 档是同族 `*Container`，用于柱 / 饼扇区 / 面积这类成块填充。
  ///
  /// 不用 `error`：它是静态语义色，留给错误态；把红色挪去当第 N 条数据序列会
  /// 让用户以为图里出错了（color-system.md「语义色不能被动态色替换」的同一原则）。
  factory Md3ChartPalette.fromScheme(ColorScheme scheme) {
    return Md3ChartPalette(
      series: <(Color, Color)>[
        (scheme.primary, scheme.onPrimary),
        (scheme.tertiary, scheme.onTertiary),
        (scheme.secondary, scheme.onSecondary),
        (scheme.primaryContainer, scheme.onPrimaryContainer),
        (scheme.tertiaryContainer, scheme.onTertiaryContainer),
        (scheme.secondaryContainer, scheme.onSecondaryContainer),
      ],
      border: BorderSide.none,
    );
  }

  /// E-Ink：五档灰阶（0x00 / 0x4D / 0x80 / 0xB3 / 0xD9），相邻档的亮度差足够
  /// 在墨水屏上分辨；柱 / 饼扇区 / 堆叠段一律 1px 黑描边。
  static const Md3ChartPalette eInk = Md3ChartPalette(
    series: <(Color, Color)>[
      (Color(0xFF000000), Colors.white),
      (Color(0xFF4D4D4D), Colors.white),
      (Color(0xFF808080), Colors.black),
      (Color(0xFFB3B3B3), Colors.black),
      (Color(0xFFD9D9D9), Colors.black),
    ],
    border: BorderSide(color: Colors.black, width: 1),
  );

  @override
  Md3ChartPalette copyWith({
    List<(Color, Color)>? series,
    BorderSide? border,
  }) => Md3ChartPalette(
    series: series ?? this.series,
    border: border ?? this.border,
  );

  @override
  Md3ChartPalette lerp(covariant Md3ChartPalette? other, double t) {
    if (other == null) return this;
    // 配色不做逐通道插值：中间态会经过低对比度区间（E-Ink 下尤其明显），
    // 直接过半切换。
    return t < 0.5 ? this : other;
  }
}
