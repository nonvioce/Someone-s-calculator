// 排版画廊：把一组有代表性的表达式渲染成**一张** PNG，用肉眼检查"像不像手写的样子"。
//
// 用法：flutter test test/gallery_test.dart
// 输出：/tmp/cal-shots/gallery.png
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/expr_editor.dart';
import 'package:cal/expr_node.dart';
import 'package:cal/expr_parse.dart';

const samples = <String>[
  'x+1',
  'x^2+x^(n+1)',
  '1/2',
  '(x+1)/(x-1)+3',
  '(x+1)^(1/2)',
  'Sqrt[x+1]',
  'Integrate[x^2, {x, 0, 1}]',
  'Sum[1/n^2, {n, 1, Infinity}]',
  'Limit[Sin[x]/x, x -> 0]',
  'Sin[x]+Cos[2x]',
  'Solve[x^2-1==0, x]',
  'Sqrt[x]/2+Integrate[1/(x^2+1), x]',
];

void main() {
  testWidgets('gallery', (tester) async {
    tester.view.physicalSize = const Size(900, 2000);
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);

    final key = GlobalKey();
    final docs = [for (final s in samples) (s, _docOf(s))];

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(colorSchemeSeed: Colors.indigo, useMaterial3: true),
        home: Scaffold(
          backgroundColor: const Color(0xFFEEEEF4),
          body: SingleChildScrollView(
            child: RepaintBoundary(
              key: key,
              child: ColoredBox(
                color: Colors.white,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final (src, doc) in docs)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(4, 2, 4, 6),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(src,
                                style: const TextStyle(
                                    fontSize: 9, color: Color(0xFF999999))),
                            ExprEditor(
                                doc: doc,
                                onChanged: () {},
                                onCaretTapped: () {}),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final boundary =
        key.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await boundary.toImage(pixelRatio: 1.5);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      File('/tmp/cal-shots/gallery.png')
        ..createSync(recursive: true)
        ..writeAsBytesSync(bytes!.buffer.asUint8List());
    });
  });
}

ExprDoc _docOf(String src) {
  final d = ExprDoc();
  d.replaceWith(parseSymjaExpr(src));
  return d;
}
