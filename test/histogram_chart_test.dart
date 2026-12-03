// 只测直方图的纯逻辑与组件能否构建，不做 golden 图。
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/tools/histogram_chart.dart';

void main() {
  group('histogramTickIndices：边界刻度抽稀', () {
    test('1 组 → 首尾两个边界', () {
      expect(histogramTickIndices(1), [0, 1]);
    });

    test('5 组 → 全部 6 个边界，递增且含首尾', () {
      final ticks = histogramTickIndices(5);
      expect(ticks, [0, 1, 2, 3, 4, 5]);
      for (var i = 1; i < ticks.length; i++) {
        expect(ticks[i], greaterThan(ticks[i - 1]));
      }
    });

    test('20 组 → 至多 maxTicks 个，均匀取且含首尾', () {
      final ticks = histogramTickIndices(20);
      expect(ticks.length, lessThanOrEqualTo(6));
      expect(ticks.first, 0);
      expect(ticks.last, 20);
      for (var i = 1; i < ticks.length; i++) {
        expect(ticks[i], greaterThan(ticks[i - 1]));
      }
      expect(ticks, [0, 4, 8, 12, 16, 20]);
    });

    // 契约：没有组就没有边界，返回空列表。
    test('0 组（以及负数）→ 空列表', () {
      expect(histogramTickIndices(0), isEmpty);
      expect(histogramTickIndices(-2), isEmpty);
    });

    test('maxTicks 小于 2 时按 2 算，仍含首尾', () {
      expect(histogramTickIndices(20, maxTicks: 1), [0, 20]);
    });
  });

  testWidgets('HistogramChart 能直接 pump 构建', (tester) async {
    await tester.pumpWidget(const MaterialApp(
      home: Scaffold(
        body: HistogramChart(
          edges: [0, 1, 2, 3],
          heights: [0.2, 0.5, 0.3],
        ),
      ),
    ));
    await tester.pump();
    expect(tester.takeException(), isNull);
  });
}
