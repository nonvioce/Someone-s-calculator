// 控制台补全的界面测试：沿用 widget_test.dart 里的 Symja 通道 mock 套路，
// 不真跑内核；这里只验证「输入 → 出建议 → 点击回填」和原有的命令行为没变。
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/console_page.dart';
import 'package:cal/symja.dart';

void main() {
  const symja = MethodChannel('com.nonvioce.cal/symja');
  final calls = <MethodCall>[];

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, (call) async {
          calls.add(call);
          switch (call.method) {
            case 'evaluate':
              return <String, dynamic>{
                'ok': true,
                'text': 'x^3/3',
                'tex': r'\frac{{x}^{3}}{3}',
                'ms': 12,
              };
            case 'variables':
              return <String, dynamic>{
                'ok': true,
                'vars': [
                  {'name': 'a', 'value': '42'},
                ],
              };
            case 'exportSession':
              return <String, dynamic>{'ok': true, 'defs': <String>[]};
            case 'importSession':
              return <String, dynamic>{'ok': true, 'applied': 0, 'failed': []};
            case 'clearVariable':
            case 'clearAll':
              return <String, dynamic>{'ok': true};
            case 'sample':
              return <String, dynamic>{
                'ok': true,
                'ys': [0.0, 1.0, 0.0],
                'ms': 5,
              };
            default:
              return null;
          }
        });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(symja, null);
  });

  /// 直接单挂控制台页：补全与导航无关，省去从计算器点进菜单的步骤。
  Future<void> pumpConsole(WidgetTester tester) async {
    await tester.pumpWidget(
      ChangeNotifierProvider<SymjaSession>(
        create: (_) => SymjaSession(),
        child: const MaterialApp(home: ConsolePage()),
      ),
    );
    await tester.pumpAndSettle();
  }

  Finder input() => find.byType(TextField);
  Finder suggestions() => find.byKey(const ValueKey('console-suggestions'));
  Finder suggestion(String name) =>
      find.byKey(ValueKey('console-suggestion-$name'));

  String inputText(WidgetTester tester) =>
      tester.widget<TextField>(input()).controller!.text;

  /// 只输入、不提交，模拟边打边看补全。
  Future<void> type(WidgetTester tester, String text) async {
    await tester.enterText(input(), text);
    await tester.pumpAndSettle();
  }

  /// 输入并回车，走完整的命令 / 求值流程（回归用）。
  Future<void> submit(WidgetTester tester, String text) async {
    await tester.enterText(input(), text);
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();
  }

  testWidgets('输入 cl 出现 clear 建议，点击后填入 clear 并收起', (tester) async {
    await pumpConsole(tester);
    await type(tester, 'cl');

    expect(suggestion('clear'), findsOneWidget);
    expect(suggestions(), findsOneWidget);

    await tester.tap(suggestion('clear'));
    await tester.pumpAndSettle();

    expect(inputText(tester), 'clear ');
    expect(suggestions(), findsNothing);
    // 焦点要留在输入框，方便接着敲表达式。
    expect(tester.widget<TextField>(input()).focusNode!.hasFocus, isTrue);
  });

  testWidgets('输入 Expa 出现 Expand，点击后填入函数模板', (tester) async {
    await pumpConsole(tester);
    await type(tester, 'Expa');

    expect(suggestion('Expand'), findsOneWidget);

    await tester.tap(suggestion('Expand'));
    await tester.pumpAndSettle();

    expect(inputText(tester), 'Expand[]');
    // 光标停在括号中间，直接输入参数即可。
    expect(
      tester.widget<TextField>(input()).controller!.selection.baseOffset,
      7,
    );
    expect(suggestions(), findsNothing);
  });

  testWidgets('输入 zzz 无建议', (tester) async {
    await pumpConsole(tester);
    await type(tester, 'zzz');
    expect(suggestions(), findsNothing);
  });

  testWidgets('输入为空或只有空白无建议', (tester) async {
    await pumpConsole(tester);
    await type(tester, '');
    expect(suggestions(), findsNothing);

    await type(tester, '   ');
    expect(suggestions(), findsNothing);
  });

  testWidgets('已完整输入唯一命令时不再弹建议', (tester) async {
    await pumpConsole(tester);
    await type(tester, 'vars');
    expect(suggestions(), findsNothing);
  });

  testWidgets('help 回归：命令清单仍渲染，点模板填 del', (tester) async {
    await pumpConsole(tester);
    await submit(tester, 'help');

    // 帮助页内容与结构不变：四节都在，命令条目来自 kConsoleCommands。
    expect(find.text('输入'), findsOneWidget);
    expect(find.text('命令'), findsOneWidget);
    expect(find.text('图形与工具'), findsOneWidget);
    expect(find.text('提示'), findsOneWidget);
    expect(
      calls.where(
        (c) => c.method == 'evaluate' && c.arguments['preview'] == false,
      ),
      isEmpty,
    );

    await tester.tap(find.text('del <变量名>'));
    await tester.pumpAndSettle();
    expect(inputText(tester), 'del ');
  });

  testWidgets('vars 回归：仍列出变量', (tester) async {
    await pumpConsole(tester);
    await submit(tester, 'vars');
    expect(find.text('a = 42'), findsOneWidget);
  });
}
