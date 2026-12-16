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

  // 平移到点1为原点再解圆：远离原点时避免大数相减的灾难性抵消。
  final x2r = x2 - x1;
  final y2r = y2 - y1;
  final x3r = x3 - x1;
  final y3r = y3 - y1;
  final det = x2r * y3r - x3r * y2r;
  // 共线判据按三点边跨度缩放，而不是绝对坐标。
  var span = 0.0;
  for (final v in <double>[
    x2r.abs(),
    x3r.abs(),
    (x2r - x3r).abs(),
    y2r.abs(),
    y3r.abs(),
    (y2r - y3r).abs(),
  ]) {
    if (v > span) span = v;
  }
  if (!det.isFinite || det.abs() <= 1e-12 * span * span) {
    throw const ToolInputException('三点共线（没有外接圆）');
  }

  final r2 = -(x2r * x2r + y2r * y2r);
  final r3 = -(x3r * x3r + y3r * y3r);
  final relD = (r2 * y3r - y2r * r3) / det;
  final relE = (x2r * r3 - r2 * x3r) / det;
  final d = relD - 2 * x1;
  final e = relE - 2 * y1;
  final f = x1 * x1 + y1 * y1 - relD * x1 - relE * y1;
  final radius = math.sqrt(relD * relD + relE * relE) / 2;
  if (!d.isFinite || !e.isFinite || !f.isFinite || !radius.isFinite) {
    throw const ToolInputException('圆的半径不是实数');
  }
  return CircleEquationResult(
    d: d,
    e: e,
    f: f,
    centerX: -d / 2,
    centerY: -e / 2,
    radius: radius,
  );
}
