import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import 'about_page.dart';
import 'calculator_page.dart';
import 'console_page.dart';
import 'mcp.dart';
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
      // 抽屉不能只靠默认色：M3 的 surface 层色经过灰阶滤镜会糊成一片浅灰，
      // 某些默认色再被压白就成了白底白字。底色写死纯白，再描一圈黑边，
      // 让抽屉和页面在墨水屏上分得开。
      drawerTheme: const DrawerThemeData(
        backgroundColor: Colors.white,
        scrimColor: Colors.black54,
        elevation: 0,
        shape: RoundedRectangleBorder(
          side: BorderSide(color: Colors.black, width: 1.5),
        ),
      ),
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

/// 三个页面共用一个外壳：
///   计算器 —— 默认入口，卡西欧式按键
///   工具   —— 16 个插件的网格入口
///   控制台 —— 表达式 REPL
///
/// 底部栏改成左上角菜单拉出的抽屉：NavigationBar 常驻要占掉约 80dp，
/// 竖屏时那正是计算器键盘最需要的高度。抽屉默认收起，只在打开时占屏。
///
/// 仍用 IndexedStack 保住各页状态：切回来时控制台的历史、计算器正在输入的
/// 表达式都还在。
class ShellPage extends StatefulWidget {
  const ShellPage({super.key});

  @override
  State<ShellPage> createState() => _ShellPageState();
}

class _ShellPageState extends State<ShellPage> {
  int _index = 0;
  final _scaffoldKey = GlobalKey<ScaffoldState>();

  void _openMenu() => _scaffoldKey.currentState?.openDrawer();

  /// 抽屉里点页面：先收起抽屉再换页，免得抽屉悬在新页面上。
  void _selectPage(int index) {
    Navigator.of(context).pop();
    setState(() => _index = index);
  }

  /// 先收起抽屉，等这一帧过完再弹面板。
  /// 面板是一个新的 ModalRoute，若跟抽屉的退场重叠，抽屉会卡在面板底下。
  void _closeDrawerThen(VoidCallback action) {
    Navigator.of(context).pop();
    WidgetsBinding.instance.addPostFrameCallback((_) => action());
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      key: _scaffoldKey,
      drawer: _AppDrawer(
        index: _index,
        onSelect: _selectPage,
        onMcp: () => _closeDrawerThen(() => showMcpPanel(context)),
        onSettings: () => _closeDrawerThen(() => showSettingsPanel(context)),
        onAbout: () => _closeDrawerThen(
          () => Navigator.of(context).push(
            MaterialPageRoute<void>(builder: (_) => const AboutPage()),
          ),
        ),
      ),
      body: IndexedStack(
        index: _index,
        children: [
          CalculatorPage(onMenu: _openMenu),
          ToolsPage(onMenu: _openMenu),
          ConsolePage(onMenu: _openMenu),
        ],
      ),
    );
  }
}

/// 左上角菜单拉出的抽屉。三页共用，当前页那一条高亮。
/// MCP / 设置 / 关于也放这里：控制台顶栏和设置面板里的入口都撤了。
class _AppDrawer extends StatelessWidget {
  const _AppDrawer({
    required this.index,
    required this.onSelect,
    required this.onMcp,
    required this.onSettings,
    required this.onAbout,
  });

  final int index;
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
    // 必须 watch：read 只取一次，切 E-Ink 后抽屉不会重建，配色就留在旧的。
    final eInk = context.watch<AppSettings>().eInk;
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
