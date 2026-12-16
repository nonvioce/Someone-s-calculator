import 'package:flutter_test/flutter_test.dart';

import 'package:cal/tools/chi_square_core.dart';
import 'package:cal/tools/core_util.dart';
import 'package:cal/tools/histogram_core.dart';
import 'package:cal/tools/mixed_variance_core.dart';
import 'package:cal/tools/symmetry_core.dart';

/// 批次 27：Dart core 边界校验（与 Kotlin ToolCores 同步）。
void main() {
  test('直方图拒绝非正组距与非有限频率', () {
    expect(
      () => computeHistogram(a: 0, d: -1, frequencies: [0.5, 0.5]),
      throwsA(isA<ToolInputException>().having((e) => e.message, 'message', '组距 d 必须大于 0')),
    );
    expect(
      () => computeHistogram(a: 0, d: 1, frequencies: [double.nan, 1]),
      throwsA(isA<ToolInputException>()),
    );
  });

  test('混合方差拒绝负样本量与负方差', () {
    expect(
      () => computeMixedVariance(sizes: [-1, 2], means: [1, 2], variances: [1, 1]),
      throwsA(isA<ToolInputException>().having((e) => e.message, 'message', '各层样本量必须是非负实数')),
    );
    expect(
      () => computeMixedVariance(sizes: [1, 2], means: [1, 2], variances: [-1, 1]),
      throwsA(isA<ToolInputException>().having((e) => e.message, 'message', '各层方差必须是非负实数')),
    );
  });

  test('卡方拒绝 NaN 计数', () {
    expect(
      () => computeChiSquare(a: double.nan, b: 1, c: 1, d: 1),
      throwsA(isA<ToolInputException>()),
    );
  });

  test('对称变换拒绝系数溢出并保留正常结果', () {
    expect(
      () => computePointAboutLine(x: 1, y: 2, lineA: 1e200, lineB: 0, lineC: 0),
      throwsA(isA<ToolInputException>()),
    );
    expect(
      () => computeLineAboutLine(p: 1, q: 0, r: 0, axisA: 1e200, axisB: 0, axisC: 0),
      throwsA(isA<ToolInputException>()),
    );
    final normal = computePointAboutLine(x: 1, y: 2, lineA: 1, lineB: 0, lineC: 0);
    expect(normal.x, closeTo(-1, 1e-12));
    expect(normal.y, closeTo(2, 1e-12));
  });
}
