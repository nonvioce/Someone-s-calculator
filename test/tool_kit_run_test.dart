// 工具外壳的运行控制：重入保护 + 过期结果丢弃。
//
// 回归点：
//  1. 连点两次（或自动跑 + 手点）会并发跑两遍 compute；
//  2. 换 field 组时只清了显示、没废掉在飞的 future，旧结果会写进新页面。
//
// compute 里不碰通道（连 session 都不用），所以这两个用例不需要 mock 原生侧。
import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';

import 'package:cal/symja.dart';
import 'package:cal/tools/tool_kit.dart';

void main() {
  Widget app({
    required List<ToolField> fields,
    required Future<List<ToolOutput>> Function(SymjaSession) compute,
    bool autoRun = false,
  }) =>
      ChangeNotifierProvider<SymjaSession>(
        create: (_) => SymjaSession(),
        child: MaterialApp(
          home: ToolScaffold(
            title: '测试工具',
            fields: fields,
            autoRun: autoRun,
            compute: compute,
          ),
        ),
      );

  /// 主按钮。按钮是 `FilledButton.icon`，按文字定位比按类型稳。
  final runButton = find.text('计算');

  testWidgets('连点两次只跑一遍（重入保护）', (tester) async {
    final fields = <ToolField>[ToolField('输入')];
    var runs = 0;
    final gate = Completer<List<ToolOutput>>();

    await tester.pumpWidget(
      app(fields: fields, compute: (_) {
        runs++;
        return gate.future;
      }),
    );

    // 中间不 pump：按钮还没重建，两次点击都进得了 _run。
    await tester.tap(runButton);
    await tester.tap(runButton);

    expect(runs, 1, reason: '第二次点击不该再发起一次计算');

    gate.complete(<ToolOutput>[const ToolText('结果', '42')]);
    await tester.pumpAndSettle();
    expect(find.text('42'), findsOneWidget);
  });

  testWidgets('运行中有可见反馈，结束后消失', (tester) async {
    final fields = <ToolField>[ToolField('输入')];
    final gate = Completer<List<ToolOutput>>();

    await tester.pumpWidget(app(fields: fields, compute: (_) => gate.future));
    await tester.tap(runButton);
    await tester.pump();
    expect(find.text('计算中…'), findsOneWidget);

    gate.complete(<ToolOutput>[const ToolText('结果', '42')]);
    await tester.pumpAndSettle();
    expect(find.text('计算中…'), findsNothing);
    expect(find.text('42'), findsOneWidget);
  });

  testWidgets('换 field 组后，在飞的旧结果被丢弃', (tester) async {
    final fieldsA = <ToolField>[ToolField('A')];
    final fieldsB = <ToolField>[ToolField('B')];
    final gate = Completer<List<ToolOutput>>();
    var runs = 0;

    await tester.pumpWidget(
      app(fields: fieldsA, compute: (_) {
        runs++;
        return gate.future;
      }),
    );
    await tester.tap(runButton);
    await tester.pump();
    expect(runs, 1);

    // 换一组输入框（对称变换那种切模式）：同一个 State，didUpdateWidget 生效。
    await tester.pumpWidget(
      app(fields: fieldsB, compute: (_) {
        runs++;
        return gate.future;
      }),
    );
    await tester.pump();

    // 旧 future 这时才回来 —— 它的结果属于 A 模式，不能写进 B 的页面。
    gate.complete(<ToolOutput>[const ToolText('旧结果', '来自 A 模式')]);
    await tester.pumpAndSettle();

    expect(find.text('来自 A 模式'), findsNothing);
  });

  testWidgets('换 field 组后按钮不会被旧 run 卡死，新模式能正常跑', (tester) async {
    final fieldsA = <ToolField>[ToolField('A')];
    final fieldsB = <ToolField>[ToolField('B')];
    final gate = Completer<List<ToolOutput>>();
    var runs = 0;

    await tester.pumpWidget(
      app(fields: fieldsA, compute: (_) {
        runs++;
        return gate.future;
      }),
    );
    await tester.tap(runButton);
    await tester.pump();

    await tester.pumpWidget(
      app(fields: fieldsB, compute: (_) async {
        runs++;
        return <ToolOutput>[const ToolText('新结果', 'B 模式')];
      }),
    );
    await tester.pump();

    // 旧 run 的 finally 因为代次变了不再复位 _busy，所以必须由 didUpdateWidget
    // 自己把按钮放开 —— 否则用户再也点不动（按钮灰着，tap 也不触发）。
    await tester.tap(runButton);
    await tester.pumpAndSettle();
    expect(runs, 2, reason: '换模式后按钮应该还能点');
    expect(find.text('B 模式'), findsOneWidget);

    // 旧 future 这时回来，也不能污染新页面
    gate.complete(<ToolOutput>[const ToolText('旧结果', '来自 A 模式')]);
    await tester.pumpAndSettle();
    expect(find.text('来自 A 模式'), findsNothing);
  });

  testWidgets('正常一次运行的结果照常显示', (tester) async {
    final fields = <ToolField>[ToolField('输入')];
    await tester.pumpWidget(
      app(
        fields: fields,
        compute: (_) async => <ToolOutput>[const ToolText('结果', '42')],
      ),
    );
    await tester.tap(runButton);
    await tester.pumpAndSettle();
    expect(find.text('42'), findsOneWidget);
  });

  testWidgets('autoRun 打开时自动跑一次', (tester) async {
    final fields = <ToolField>[ToolField('输入')];
    var runs = 0;
    await tester.pumpWidget(
      app(
        fields: fields,
        autoRun: true,
        compute: (_) async {
          runs++;
          return <ToolOutput>[const ToolText('结果', '自动')];
        },
      ),
    );
    await tester.pumpAndSettle();
    expect(runs, 1);
    expect(find.text('自动'), findsOneWidget);
  });
}
