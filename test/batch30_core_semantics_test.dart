import 'package:flutter_test/flutter_test.dart';

import 'package:cal/tools/circle_equation_core.dart';
import 'package:cal/tools/convolution_core.dart';
import 'package:cal/tools/core_util.dart';
import 'package:cal/tools/discrete_distribution_core.dart';
import 'package:cal/tools/regression_core.dart';
import 'package:cal/tools/statistical_charts_core.dart';
import 'package:cal/tools/symmetry_core.dart';
import 'package:cal/tools/vector_normal_core.dart';

/// 批次 30：Dart core 语义与 Kotlin ToolCores 同步（regression / pie / 几何 / 离散分布）。
void main() {
  test('regression 拒绝全相等 0.1 且 |r|、R² 落在合法区间', () {
    expect(
      () => computeRegression(x: const [0.1, 0.1, 0.1], y: const [1, 2, 3]),
      throwsA(isA<ToolInputException>().having(
        (e) => e.message,
        'message',
        'x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）',
      )),
    );
    expect(
      () => computeRegression(x: const [1], y: const [2]),
      throwsA(isA<ToolInputException>().having((e) => e.message, 'message', '至少需要两个数据点')),
    );
    final large = computeRegression(
      x: const [1e150, 2e150, 3e150],
      y: const [1e150, 2e150, 3.1e150],
    );
    expect(large.r.isFinite, isTrue);
    expect(large.r, inInclusiveRange(-1.0, 1.0));
    expect(large.r2.isFinite, isTrue);
    expect(large.r2, inInclusiveRange(0.0, 1.0));
  });

  test('统计图表饼图拒绝负数并保留总零空百分比', () {
    expect(
      () => computeStatisticalCharts(
        type: 'pie',
        rows: const [
          ['A', '-1'],
          ['B', '2'],
        ],
      ),
      throwsA(isA<ToolInputException>().having(
        (e) => e.message,
        'message',
        '饼图的数值不能为负数（第 1 行：-1）',
      )),
    );
    final pie = computeStatisticalCharts(
      type: 'pie',
      rows: const [
        ['A', '10'],
        ['B', '30'],
      ],
    );
    expect(pie.percentages, const [25.0, 75.0]);
    final zero = computeStatisticalCharts(
      type: 'pie',
      rows: const [
        ['A', '0'],
        ['B', '0'],
      ],
    );
    expect(zero.percentages, isEmpty);
  });

  test('圆方程按跨度判共线、卷积大数值不合并、对称极小白线有效', () {
    final far = computeCircleEquation(
      x1: 1e6, y1: 0, x2: 1e6, y2: 1, x3: 1e6 - 1, y3: 0,
    );
    expect(far.radius.isFinite, isTrue);
    expect(far.radius, greaterThan(0));
    expect(
      () => computeCircleEquation(x1: 0, y1: 0, x2: 1, y2: 1, x3: 2, y3: 2),
      throwsA(isA<ToolInputException>()),
    );

    final conv = computeConvolution(
      xValues: const [1e12, 1e12 + 1],
      xProbabilities: const [0.5, 0.5],
      yValues: const [0],
      yProbabilities: const [1],
    );
    expect(conv.values.length, 2);

    final tiny = computePointAboutLine(x: 1, y: 2, lineA: 1e-13, lineB: 0, lineC: 0);
    expect(tiny.x, closeTo(-1, 1e-12));
    expect(tiny.y, closeTo(2, 1e-12));
    expect(
      () => computePointAboutLine(x: 1, y: 2, lineA: 1e200, lineB: 0, lineC: 0),
      throwsA(isA<ToolInputException>()),
    );
  });

  test('法向量拒绝共线与 B=C，离散概率钳制且 logGamma 校验定义域', () {
    expect(
      () => computeVectorNormal(
        const VectorPoint3(0, 0, 0),
        const VectorPoint3(1, 1, 0),
        const VectorPoint3(2, 2, 0),
      ),
      throwsA(isA<ToolInputException>().having(
        (e) => e.message,
        'message',
        '三点共线（AB × AC 为零向量）',
      )),
    );
    expect(
      () => computeVectorNormal(
        const VectorPoint3(1, 2, 3),
        const VectorPoint3(4, 5, 6),
        const VectorPoint3(4, 5, 6),
      ),
      throwsA(isA<ToolInputException>()),
    );
    final h = computeHypergeometric(total: 100000, good: 50000, draw: 1);
    expect(h.probabilities.length, 2);
    for (final prob in h.probabilities) {
      expect(prob, inInclusiveRange(0.0, 1.0));
    }
    expect(h.probabilities[0], closeTo(0.5, 1e-6));
    expect(h.probabilities[1], closeTo(0.5, 1e-6));
    expect(() => logGamma(0), throwsArgumentError);
  });
}
