import 'dart:math' as math;

import 'core_util.dart';

class DataPoint {
  const DataPoint(this.x, this.y);

  final double x;
  final double y;

  Map<String, Object?> toJson() => <String, Object?>{'x': x, 'y': y};
}

/// 一元线性回归的纯计算。
///
///   x̄、ȳ、Σ(x−x̄)²、Σ(y−ȳ)²、Σ(x−x̄)(y−ȳ)
///   r = Σxy / √(Σxx·Σyy)
///   b = Σxy/Σxx，a = ȳ − b·x̄
///   SSE = Σ(y − (a+bx))²，R² = 1 − SSE/Σyy
class RegressionResult {
  const RegressionResult({
    required this.xMean,
    required this.yMean,
    required this.sxx,
    required this.syy,
    required this.sxy,
    required this.r,
    required this.slope,
    required this.intercept,
    required this.sse,
    required this.r2,
    required this.points,
    required this.minX,
    required this.maxX,
    required this.lineStartY,
    required this.lineEndY,
  });

  final double xMean;
  final double yMean;
  final double sxx;
  final double syy;
  final double sxy;
  final double r;
  final double slope;
  final double intercept;
  final double sse;
  final double r2;

  final List<DataPoint> points;
  final double minX;
  final double maxX;
  final double lineStartY;
  final double lineEndY;

  Map<String, Object?> toJson() => <String, Object?>{
        'xMean': xMean,
        'yMean': yMean,
        'sxx': sxx,
        'syy': syy,
        'sxy': sxy,
        'r': r,
        'slope': slope,
        'intercept': intercept,
        'sse': sse,
        'r2': r2,
        'points': <Object?>[for (final p in points) p.toJson()],
        'line': <String, Object?>{
          'x0': minX,
          'y0': lineStartY,
          'x1': maxX,
          'y1': lineEndY,
        },
      };
}

RegressionResult computeRegression({
  required List<double> x,
  required List<double> y,
}) {
  if (x.isEmpty || y.isEmpty) {
    throw const ToolInputException('请输入 x 和 y 的数据');
  }
  if (x.length != y.length) {
    throw ToolInputException(
      'x 和 y 的个数必须一致（现在是 ${x.length} 和 ${y.length}）',
    );
  }

  final n = x.length;
  var xMean = 0.0;
  var yMean = 0.0;
  for (var i = 0; i < n; i++) {
    xMean += x[i];
    yMean += y[i];
  }
  xMean /= n;
  yMean /= n;

  var sxx = 0.0;
  var syy = 0.0;
  var sxy = 0.0;
  for (var i = 0; i < n; i++) {
    final dx = x[i] - xMean;
    final dy = y[i] - yMean;
    sxx += dx * dx;
    syy += dy * dy;
    sxy += dx * dy;
  }

  if (sxx == 0) {
    throw const ToolInputException(
      'x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）',
    );
  }
  if (syy == 0) {
    throw const ToolInputException(
      'y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）',
    );
  }

  final slope = sxy / sxx;
  final intercept = yMean - slope * xMean;
  final r = sxy / math.sqrt(sxx * syy);

  var sse = 0.0;
  for (var i = 0; i < n; i++) {
    final e = y[i] - (intercept + slope * x[i]);
    sse += e * e;
  }

  var minX = x[0];
  var maxX = x[0];
  for (final v in x) {
    if (v < minX) minX = v;
    if (v > maxX) maxX = v;
  }

  return RegressionResult(
    xMean: xMean,
    yMean: yMean,
    sxx: sxx,
    syy: syy,
    sxy: sxy,
    r: r,
    slope: slope,
    intercept: intercept,
    sse: sse,
    r2: 1 - sse / syy,
    points: <DataPoint>[
      for (var i = 0; i < n; i++) DataPoint(x[i], y[i]),
    ],
    minX: minX,
    maxX: maxX,
    lineStartY: intercept + slope * minX,
    lineEndY: intercept + slope * maxX,
  );
}
