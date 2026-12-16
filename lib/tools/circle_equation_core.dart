import 'dart:math' as math;

import 'core_util.dart';

class CircleEquationResult {
  const CircleEquationResult({
    required this.d,
    required this.e,
    required this.f,
    required this.centerX,
    required this.centerY,
    required this.radius,
  });

  final double d;
  final double e;
  final double f;
  final double centerX;
  final double centerY;
  final double radius;

  Map<String, Object?> toJson() => <String, Object?>{
        'd': d,
        'e': e,
        'f': f,
        'centerX': centerX,
        'centerY': centerY,
        'radius': radius,
      };
}

/// 过三点的圆：x² + y² + Dx + Ey + F = 0。
CircleEquationResult computeCircleEquation({
  required double x1,
  required double y1,
  required double x2,
  required double y2,
  required double x3,
  required double y3,
}) {
  for (final v in <double>[x1, y1, x2, y2, x3, y3]) {
    if (!v.isFinite) throw const ToolInputException('坐标必须是有限实数');
  }

  final det = x1 * (y2 - y3) - y1 * (x2 - x3) + (x2 * y3 - x3 * y2);
  // 共线判据按三点边跨度缩放，而不是绝对坐标：远离原点的正常三角形不应误判。
  var span = 0.0;
  for (final v in <double>[
    (x1 - x2).abs(),
    (x1 - x3).abs(),
    (x2 - x3).abs(),
    (y1 - y2).abs(),
    (y1 - y3).abs(),
    (y2 - y3).abs(),
  ]) {
    if (v > span) span = v;
  }
  if (det.abs() <= 1e-12 * span * span) {
    throw const ToolInputException('三点共线（没有外接圆）');
  }

  final r1 = -(x1 * x1 + y1 * y1);
  final r2 = -(x2 * x2 + y2 * y2);
  final r3 = -(x3 * x3 + y3 * y3);

  final detD = r1 * (y2 - y3) - y1 * (r2 - r3) + (r2 * y3 - y2 * r3);
  final detE = x1 * (r2 - r3) - r1 * (x2 - x3) + (x2 * r3 - r2 * x3);
  final detF =
      x1 * (y2 * r3 - r2 * y3) - y1 * (x2 * r3 - r2 * x3) + r1 * (x2 * y3 - y2 * x3);

  final d = detD / det;
  final e = detE / det;
  final f = detF / det;

  final radicand = d * d + e * e - 4 * f;
  final radicandScale = math.max(
    1.0,
    math.max(math.max(d * d, e * e), 4 * f.abs()),
  );
  if (radicand < -1e-9 * radicandScale) {
    throw const ToolInputException('圆的半径不是实数');
  }
  return CircleEquationResult(
    d: d,
    e: e,
    f: f,
    centerX: -d / 2,
    centerY: -e / 2,
    radius: math.sqrt(radicand < 0 ? 0 : radicand) / 2,
  );
}
