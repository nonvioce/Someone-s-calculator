import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import 'about_page.dart';
import 'calculator_page.dart';
import 'console_page.dart';
import 'mcp.dart';
import 'nav_rail.dart';
import 'settings.dart';
import 'symja.dart';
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
  ThemeData _theme(bool eInk) {
    final base = ThemeData(colorSchemeSeed: Colors.indigo, useMaterial3: true);
    if (!eInk) return base;

    // 白底黑字。只靠灰阶滤镜不够 —— 配色本来就有浅灰底、浅灰卡片，
    // 灰阶之后还是灰，看着发闷（而且键盘的浅色按键会跟浅色底糊在一起）。
    // 这里把整个配色压成"白底、黑字、黑线"，再让下面的控件自己描边。
    final cs = base.colorScheme.copyWith(
      primary: Colors.black,
      onPrimary: Colors.white,
      primaryContainer: Colors.white,
      onPrimaryContainer: Colors.black,
      secondary: Colors.black,
      onSecondary: Colors.white,
      secondaryContainer: const Color(0xFFE0E0E0),
      onSecondaryContainer: Colors.black,
      surface: Colors.white,
      onSurface: Colors.black,
      surfaceContainerLowest: Colors.white,
      surfaceContainerLow: Colors.white,
      surfaceContainer: Colors.white,
      surfaceContainerHigh: Colors.white,
      surfaceContainerHighest: Colors.white,
      onSurfaceVariant: Colors.black,
      outline: Colors.black,
      outlineVariant: const Color(0xFF9E9E9E),
      inverseSurface: Colors.black,
      onInverseSurface: Colors.white,
      error: Colors.black,
      onError: Colors.white,
      errorContainer: Colors.white,
      onErrorContainer: Colors.black,
      shadow: Colors.black,
      scrim: Colors.black,
    );

    return base.copyWith(
      colorScheme: cs,
      scaffoldBackgroundColor: Colors.white,
      canvasColor: Colors.white,
      appBarTheme: const AppBarTheme(
        backgroundColor: Colors.white,
        foregroundColor: Colors.black,
        elevation: 0,
        scrolledUnderElevation: 0,
      ),
      // 卡片全靠描边分辨，不靠阴影（墨水屏上阴影就是一团脏灰）
      cardTheme: CardThemeData(
        color: Colors.white,
        elevation: 0,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(12),
          side: const BorderSide(color: Color(0xFF9E9E9E)),
        ),
      ),
      dividerTheme: const DividerThemeData(color: Color(0xFF9E9E9E)),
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
