import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import 'about_page.dart';
import 'calculator_page.dart';
import 'console_page.dart';
import 'mcp.dart';
import 'nav_rail.dart';
import 'settings.dart';
import 'symja.dart';
import 'theme/md3_tokens.dart';
import 'tools_page.dart';

void main() => runApp(const CalApp());

class CalApp extends StatelessWidget {
  const CalApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MultiProvider(
      providers: [
        ChangeNotifierProvider(create: (_) => SymjaSession()),
        // 设置异步读盘，读完 notifyListeners 一次，界面自己会换上 E-Ink
        ChangeNotifierProvider(create: (_) => AppSettings()..load()),
      ],
      child: const _App(),
    );
  }
}

class _App extends StatelessWidget {
  const _App();

  @override
  Widget build(BuildContext context) {
    final settings = context.watch<AppSettings>();
    final eInk = settings.eInk;
    // 近似位数只有一个来源（设置里那个滑动条）：读出来直接给会话，
    // 计算器的"近似"和工具页的"（近似）"就都是这个位数。
    context.read<SymjaSession>().approximateDigits = settings.approxDigits;

    return MaterialApp(
      title: '某人的计算器2',
      debugShowCheckedModeBanner: false,
      theme: _theme(eInk),
      themeAnimationDuration: eInk ? Duration.zero : kThemeAnimationDuration,
      // **始终**套同样两层的 widget，只改参数：切 E-Ink 时若把这两层加进来／
      // 拿出去，Navigator 会因为"这一格的 widget 类型变了"被整个重建，
      // 表现是"一开 E-Ink 就被踢回首页、弹着的面板也没了"。
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context)
            .copyWith(disableAnimations: eInk),
        child: ColorFiltered(
          // 关掉时用单位矩阵，等于没过滤镜（`ColorFiltered` 本身还在，
          // 但任何颜色乘上单位矩阵都不变）
          colorFilter: eInk ? _Grayscale.filter : _Grayscale.identity,
          child: child!,
        ),
      ),
      home: const ShellPage(),
    );
  }

  /// E-Ink 模式下额外关掉动画：路由切换和点击水波纹是屏幕上最明显的两处动画。
  ThemeData _theme(bool eInk) => buildCalTheme(eInk: eInk);
}

/// 构建全 App 主题。
///
/// 公开给 `test/md3_theme_test.dart` 直接断言；测试不必启动 Provider、
/// 异步读盘或假装点设置开关。`_theme()` 只是它的薄包装。
ThemeData buildCalTheme({required bool eInk}) {
  final light = _lightTheme();
  return eInk ? _applyEInk(light) : light;
}

/// 浅色主题：字号 / 圆角 / 间距 / elevation / 组件主题全部从 token 取值。
ThemeData _lightTheme() {
  // 色值不手写十六进制（colors.json：不存死色值）。由种子色经 HCT 生成，
  // 等价 Material Theme Builder 的 baseline 输出；种子色沿用原来的 indigo。
  final generated = ColorScheme.fromSeed(
    seedColor: Colors.indigo,
    brightness: Brightness.light,
  );

  // 显式登记主题实际依赖的角色，而不是留空让 Flutter 版本决定默认值。
  // 值全部来自上面的生成结果，没有手调；组件主题再按语义挑 container 角色。
  final cs = generated.copyWith(
    primary: generated.primary,
    onPrimary: generated.onPrimary,
    primaryContainer: generated.primaryContainer,
    onPrimaryContainer: generated.onPrimaryContainer,
    secondary: generated.secondary,
    onSecondary: generated.onSecondary,
    secondaryContainer: generated.secondaryContainer,
    onSecondaryContainer: generated.onSecondaryContainer,
    tertiary: generated.tertiary,
    onTertiary: generated.onTertiary,
    error: generated.error,
    onError: generated.onError,
    errorContainer: generated.errorContainer,
    onErrorContainer: generated.onErrorContainer,
    surface: generated.surface,
    onSurface: generated.onSurface,
    onSurfaceVariant: generated.onSurfaceVariant,
    surfaceContainerLowest: generated.surfaceContainerLowest,
    surfaceContainerLow: generated.surfaceContainerLow,
    surfaceContainer: generated.surfaceContainer,
    surfaceContainerHigh: generated.surfaceContainerHigh,
    surfaceContainerHighest: generated.surfaceContainerHighest,
    outline: generated.outline,
    outlineVariant: generated.outlineVariant,
    inverseSurface: generated.inverseSurface,
    onInverseSurface: generated.onInverseSurface,
    inversePrimary: generated.inversePrimary,
    scrim: generated.scrim,
  );

  return ThemeData(
    useMaterial3: true,
    colorScheme: cs,
    // 15 档字阶。不整体乘 1.07：理由见 Md3TypeScale.mediumLanguageHeightFactor。
    textTheme: Md3TypeScale.textTheme,
    scaffoldBackgroundColor: cs.surface,
    appBarTheme: AppBarTheme(
      backgroundColor: cs.surface,
      foregroundColor: cs.onSurface,
      // 未滚动 App bar 是 Level 0，滚动后 Level 2（elevation.md 组件分级）。
      elevation: Md3Elevation.level0,
      scrolledUnderElevation: Md3Elevation.level2,
      // surfaceTint 已废弃，层级交给 surface container 色阶。
      surfaceTintColor: Colors.transparent,
      // App bar 基线是直角；档位仍然经过 token 映射，不手写数值。
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.appBar),
      titleTextStyle: Md3TypeScale.titleLarge.copyWith(color: cs.onSurface),
    ),
    cardTheme: CardThemeData(
      // Card（filled）是 Level 0；容器用 surfaceContainerHighest（M3 filled
      // card 的语义角色），靠色阶与页面 surface 区分，不靠阴影。
      color: cs.surfaceContainerHighest,
      elevation: Md3Elevation.level0,
      surfaceTintColor: Colors.transparent,
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.card),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: cs.surfaceContainerHigh,
      // 模态 Dialog 是 Level 3（6dp），不是 Level 5。
      elevation: Md3Elevation.level3,
      surfaceTintColor: Colors.transparent,
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.dialog),
      titleTextStyle: Md3TypeScale.headlineSmall.copyWith(color: cs.onSurface),
      contentTextStyle:
          Md3TypeScale.bodyMedium.copyWith(color: cs.onSurfaceVariant),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: cs.surfaceContainerLow,
      modalBackgroundColor: cs.surfaceContainerLow,
      // 模态 bottom sheet 是 Level 1；顶部圆角是 extraLarge 的非对称用法。
      elevation: Md3Elevation.level1,
      modalElevation: Md3Elevation.level1,
      surfaceTintColor: Colors.transparent,
      dragHandleColor: cs.onSurfaceVariant,
      shape: Md3ShapeTokens.extraLargeTopShape,
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        // 按钮圆角是 full（官方语义：容器短边 / 2）。
        shape: Md3ShapeTokens.resolve(Md3ComponentShapes.filledButton),
        minimumSize: const Size(Md3Space.space800, Md3Space.space500),
        padding: const EdgeInsets.symmetric(horizontal: Md3Space.space300),
        textStyle: Md3TypeScale.labelLarge,
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: Md3ShapeTokens.resolve(Md3ComponentShapes.textButton),
        minimumSize: const Size(Md3Space.space800, Md3Space.space500),
        padding: const EdgeInsets.symmetric(horizontal: Md3Space.space150),
        textStyle: Md3TypeScale.labelLarge,
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: Md3ShapeTokens.resolve(Md3ComponentShapes.outlinedButton),
        minimumSize: const Size(Md3Space.space800, Md3Space.space500),
        padding: const EdgeInsets.symmetric(horizontal: Md3Space.space300),
        textStyle: Md3TypeScale.labelLarge,
      ),
    ),
    iconButtonTheme: IconButtonThemeData(
      style: IconButton.styleFrom(
        // 按钮类形状都是 full；icon button 也不例外。
        shape: Md3ShapeTokens.resolve(Md3ComponentShapes.iconButton),
        // 视觉容器 40dp（space500）；触控目标由 MaterialTapTargetSize.padded
        // 补到 48dp（android-ui-rules F1）。直接写 48 会顶破 44dp 的顶栏。
        minimumSize: const Size(Md3Space.space500, Md3Space.space500),
      ),
    ),
    listTileTheme: ListTileThemeData(
      // 基线列表项是直角（lists.md 未给圆角）。
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.listTile),
      contentPadding:
          const EdgeInsets.symmetric(horizontal: Md3Space.space200),
      titleTextStyle: Md3TypeScale.bodyLarge.copyWith(color: cs.onSurface),
      subtitleTextStyle:
          Md3TypeScale.bodySmall.copyWith(color: cs.onSurfaceVariant),
    ),
    inputDecorationTheme: InputDecorationTheme(
      border: const OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
        borderSide: BorderSide(color: cs.outline),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
        borderSide: BorderSide(color: cs.primary, width: 2),
      ),
      contentPadding: const EdgeInsets.symmetric(
        horizontal: Md3Space.space200,
        vertical: Md3Space.space150,
      ),
      hintStyle: Md3TypeScale.bodySmall.copyWith(color: cs.onSurfaceVariant),
    ),
    chipTheme: ChipThemeData(
      backgroundColor: cs.surface,
      // Chip 圆角是 small（8dp）。
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.chip),
      side: BorderSide(color: cs.outlineVariant),
      labelStyle: Md3TypeScale.labelLarge.copyWith(color: cs.onSurface),
    ),
    navigationRailTheme: NavigationRailThemeData(
      backgroundColor: cs.surface,
      indicatorColor: cs.secondaryContainer,
      indicatorShape:
          Md3ShapeTokens.resolve(Md3ComponentShapes.navigationIndicator),
      selectedIconTheme: IconThemeData(
        color: cs.onSecondaryContainer,
        size: Md3Space.space300,
      ),
      unselectedIconTheme: IconThemeData(
        color: cs.onSurfaceVariant,
        size: Md3Space.space300,
      ),
      selectedLabelTextStyle:
          Md3TypeScale.labelMedium.copyWith(color: cs.onSurface),
      unselectedLabelTextStyle:
          Md3TypeScale.labelMedium.copyWith(color: cs.onSurfaceVariant),
    ),
    // Snackbar 圆角官方未给（snackbar.md：不要照抄 4dp/28dp），取 none。
    snackBarTheme: SnackBarThemeData(
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.snackBar),
    ),
    dividerTheme: DividerThemeData(
      // 分割线用 outlineVariant（color-system.md）。
      color: cs.outlineVariant,
      thickness: 1,
      space: Md3Space.space200,
    ),
  );
}

/// E-Ink 覆盖：在 token 主题之上压成白底黑字、0 阴影、1px 黑描边。
///
/// 只靠灰阶滤镜不够 —— 配色本来就有浅灰底、浅灰卡片，灰阶之后还是灰，
/// 看着发闷（而且键盘的浅色按键会跟浅色底糊在一起）。这里把配色压成
/// "白底、黑字、黑线"，再让控件自己描边；字号 / 圆角 / 间距仍沿用 token。
ThemeData _applyEInk(ThemeData base) {
  const inkBorder = BorderSide(color: Colors.black, width: 1);

  final cs = base.colorScheme.copyWith(
    primary: Colors.black,
    onPrimary: Colors.white,
    primaryContainer: Colors.white,
    onPrimaryContainer: Colors.black,
    secondary: Colors.black,
    onSecondary: Colors.white,
    secondaryContainer: const Color(0xFFE0E0E0),
    onSecondaryContainer: Colors.black,
    tertiary: Colors.black,
    onTertiary: Colors.white,
    tertiaryContainer: Colors.white,
    onTertiaryContainer: Colors.black,
    surface: Colors.white,
    onSurface: Colors.black,
    surfaceDim: Colors.white,
    surfaceBright: Colors.white,
    surfaceTint: Colors.white,
    surfaceContainerLowest: Colors.white,
    surfaceContainerLow: Colors.white,
    surfaceContainer: Colors.white,
    surfaceContainerHigh: Colors.white,
    surfaceContainerHighest: Colors.white,
    onSurfaceVariant: Colors.black,
    outline: Colors.black,
    // 分割线仍用灰：它不是可点击边界，纯黑会喧宾夺主（color-system.md）。
    outlineVariant: const Color(0xFF9E9E9E),
    inverseSurface: Colors.black,
    onInverseSurface: Colors.white,
    inversePrimary: Colors.white,
    error: Colors.black,
    onError: Colors.white,
    errorContainer: Colors.white,
    onErrorContainer: Colors.black,
    shadow: Colors.black,
    scrim: Colors.black,
  );

  return base.copyWith(
    colorScheme: cs,
    // textTheme 在 ThemeData 构造时已和默认 Typography 合并，颜色是浅色主题的
    // 深灰；E-Ink 要的是字面意义上的纯黑字，所以这里再显式压一次。
    textTheme: base.textTheme.apply(
      bodyColor: Colors.black,
      displayColor: Colors.black,
    ),
    primaryTextTheme: base.primaryTextTheme.apply(
      bodyColor: Colors.black,
      displayColor: Colors.black,
    ),
    scaffoldBackgroundColor: Colors.white,
    canvasColor: Colors.white,
    appBarTheme: AppBarTheme(
      backgroundColor: Colors.white,
      foregroundColor: Colors.black,
      elevation: Md3Elevation.level0,
      scrolledUnderElevation: Md3Elevation.level0,
      surfaceTintColor: Colors.transparent,
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.appBar),
      titleTextStyle: Md3TypeScale.titleLarge.copyWith(color: Colors.black),
    ),
    // 卡片全靠描边分辨，不靠阴影（墨水屏上阴影就是一团脏灰）。
    cardTheme: CardThemeData(
      color: Colors.white,
      elevation: Md3Elevation.level0,
      surfaceTintColor: Colors.transparent,
      shape: const RoundedRectangleBorder(
        borderRadius: Md3ShapeTokens.mediumRadius,
        side: inkBorder,
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: Colors.white,
      elevation: Md3Elevation.level0,
      surfaceTintColor: Colors.transparent,
      shape: const RoundedRectangleBorder(
        borderRadius: Md3ShapeTokens.extraLargeRadius,
        side: inkBorder,
      ),
      titleTextStyle:
          Md3TypeScale.headlineSmall.copyWith(color: Colors.black),
      contentTextStyle: Md3TypeScale.bodyMedium.copyWith(color: Colors.black),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: Colors.white,
      modalBackgroundColor: Colors.white,
      elevation: Md3Elevation.level0,
      modalElevation: Md3Elevation.level0,
      surfaceTintColor: Colors.transparent,
      dragHandleColor: Colors.black,
      shape: const RoundedRectangleBorder(
        borderRadius: Md3ShapeTokens.extraLargeTopRadius,
        side: inkBorder,
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      border: const OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
        borderSide: inkBorder,
      ),
      enabledBorder: const OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
        borderSide: inkBorder,
      ),
      focusedBorder: const OutlineInputBorder(
        borderRadius: Md3ComponentShapes.inputFieldRadius,
        borderSide: BorderSide(color: Colors.black, width: 2),
      ),
      contentPadding: const EdgeInsets.symmetric(
        horizontal: Md3Space.space200,
        vertical: Md3Space.space150,
      ),
      hintStyle: Md3TypeScale.bodySmall.copyWith(color: Colors.black),
    ),
    chipTheme: ChipThemeData(
      backgroundColor: Colors.white,
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.chip),
      side: inkBorder,
      labelStyle: Md3TypeScale.labelLarge.copyWith(color: Colors.black),
    ),
    navigationRailTheme: NavigationRailThemeData(
      backgroundColor: Colors.white,
      elevation: Md3Elevation.level0,
      indicatorColor: Colors.white,
      indicatorShape:
          Md3ShapeTokens.resolve(Md3ComponentShapes.navigationIndicator),
      selectedIconTheme:
          const IconThemeData(color: Colors.black, size: Md3Space.space300),
      unselectedIconTheme:
          const IconThemeData(color: Colors.black, size: Md3Space.space300),
      selectedLabelTextStyle:
          Md3TypeScale.labelMedium.copyWith(color: Colors.black),
      unselectedLabelTextStyle:
          Md3TypeScale.labelMedium.copyWith(color: Colors.black),
    ),
    // SnackBar 默认带 Level 3 阴影；E-Ink 下压到 0，仍用黑底白字。
    snackBarTheme: SnackBarThemeData(
      backgroundColor: Colors.black,
      actionTextColor: Colors.white,
      contentTextStyle: Md3TypeScale.bodyMedium.copyWith(color: Colors.white),
      elevation: Md3Elevation.level0,
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.snackBar),
    ),
    listTileTheme: ListTileThemeData(
      shape: Md3ShapeTokens.resolve(Md3ComponentShapes.listTile),
      contentPadding:
          const EdgeInsets.symmetric(horizontal: Md3Space.space200),
      titleTextStyle: Md3TypeScale.bodyLarge.copyWith(color: Colors.black),
      subtitleTextStyle: Md3TypeScale.bodySmall.copyWith(color: Colors.black),
    ),
    dividerTheme: const DividerThemeData(
      color: Color(0xFF9E9E9E),
      thickness: 1,
      space: Md3Space.space200,
    ),
    splashFactory: NoSplash.splashFactory,
    pageTransitionsTheme: const PageTransitionsTheme(
      builders: <TargetPlatform, PageTransitionsBuilder>{
        TargetPlatform.android: _NoTransition(),
        TargetPlatform.iOS: _NoTransition(),
        TargetPlatform.fuchsia: _NoTransition(),
        TargetPlatform.linux: _NoTransition(),
        TargetPlatform.macOS: _NoTransition(),
        TargetPlatform.windows: _NoTransition(),
      },
    ),
  );
}

class _NoTransition extends PageTransitionsBuilder {
  const _NoTransition();

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) =>
      child;
}

/// 灰阶滤镜。
///
/// 用**一个**颜色滤镜覆盖全局，而不是去给每个配色/每张图表换一套灰阶调色板 ——
/// 那些颜色散在主题、工具卡片、绘图组件、Symja 的 PNG 里，逐个改必然漏。
/// E-Ink 关掉时套的是单位矩阵（同样的 widget、同样的开销，只是颜色不变），
/// 这样切换不会动到 widget 树的形状。
class _Grayscale {
  const _Grayscale._();

  /// 亮度权重就是通常的 Rec.709 公式。
  static const ColorFilter filter = ColorFilter.matrix(<double>[
    0.2126, 0.7152, 0.0722, 0, 0, //
    0.2126, 0.7152, 0.0722, 0, 0, //
    0.2126, 0.7152, 0.0722, 0, 0, //
    0, 0, 0, 1, 0, //
  ]);

  static const ColorFilter identity = ColorFilter.matrix(<double>[
    1, 0, 0, 0, 0, //
    0, 1, 0, 0, 0, //
    0, 0, 1, 0, 0, //
    0, 0, 0, 1, 0, //
  ]);
}

/// 计算器是唯一主界面：工具 / 控制台 / 关于都是推入的路由，只能返回计算器；
/// MCP / 设置仍是底部面板，关掉面板自然回到计算器。
///
/// 图标条取代了原来的抽屉：抽屉要滑出整屏、遮住键盘，图标条只占顶栏一条，
/// 展开时计算器照常能用。也不再用 IndexedStack 保三页状态 —— 控制台历史由
/// SessionStore 落盘，工具页没有需要保住的状态。
class ShellPage extends StatefulWidget {
  const ShellPage({super.key});

  @override
  State<ShellPage> createState() => _ShellPageState();
}

class _ShellPageState extends State<ShellPage> {
  bool _railOpen = false;

  /// 点任意图标先收起图标条，再执行动作 —— 推了页面 / 弹了面板之后，
  /// 图标条不该继续悬在新页面上方。
  void _run(VoidCallback action) {
    setState(() => _railOpen = false);
    action();
  }

  void _push(Widget page) => Navigator.of(context).push(
        MaterialPageRoute<void>(builder: (_) => page),
      );

  @override
  Widget build(BuildContext context) {
    // 必须在这里 watch：图标条自己不读 Provider，这里若用 read（或不读），
    // 切 E-Ink 时 ShellPage 不会重建，图标条配色就留在旧值上。
    final eInk = context.watch<AppSettings>().eInk;

    // 五个入口只给图标，tooltip 供无障碍和测试定位，界面上没有汉字。
    final navItems = <NavRailItem>[
      NavRailItem(
        icon: Icons.widgets_outlined,
        tooltip: '工具',
        onTap: () => _run(() => _push(const ToolsPage())),
      ),
      NavRailItem(
        icon: Icons.terminal_outlined,
        tooltip: '控制台',
        onTap: () => _run(() => _push(const ConsolePage())),
      ),
      NavRailItem(
        icon: Icons.cloud_outlined,
        tooltip: 'MCP 服务器',
        onTap: () => _run(() => showMcpPanel(context)),
      ),
      NavRailItem(
        icon: Icons.settings_outlined,
        tooltip: '设置',
        onTap: () => _run(() => showSettingsPanel(context)),
      ),
      NavRailItem(
        icon: Icons.info_outline,
        tooltip: '关于',
        onTap: () => _run(() => _push(const AboutPage())),
      ),
    ];

    return Scaffold(
      body: CalculatorPage(
        navItems: navItems,
        railExpanded: _railOpen,
        onToggleRail: () => setState(() => _railOpen = !_railOpen),
        eInk: eInk,
      ),
    );
  }
}
