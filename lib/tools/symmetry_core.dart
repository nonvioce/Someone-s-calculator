import 'core_util.dart';

class SymmetryPointResult {
  const SymmetryPointResult(this.x, this.y);
  final double x;
  final double y;

  Map<String, Object?> toJson() => <String, Object?>{'x': x, 'y': y};
}

class SymmetryLineResult {
  const SymmetryLineResult(this.a, this.b, this.c);
  final double a;
  final double b;
  final double c;

  Map<String, Object?> toJson() => <String, Object?>{'a': a, 'b': b, 'c': c};
}

void _finite(List<double> values) {
  for (final v in values) {
    if (!v.isFinite) throw const ToolInputException('输入必须是有限实数');
  }
}

void _requireLine(double a, double b) {
  if (a * a + b * b <= 1e-24) {
    throw const ToolInputException('A 和 B 不能同时为 0（那不是一条直线）');
  }
}

/// 点 (x, y) 关于直线 Ax + By + C = 0 的对称点。
SymmetryPointResult computePointAboutLine({
  required double x,
  required double y,
  required double lineA,
  required double lineB,
  required double lineC,
}) {
  _finite(<double>[x, y, lineA, lineB, lineC]);
  _requireLine(lineA, lineB);
  final denom = lineA * lineA + lineB * lineB;
  final t = (lineA * x + lineB * y + lineC) / denom;
  return SymmetryPointResult(
    x - 2 * lineA * t,
    y - 2 * lineB * t,
  );
}

/// 直线 Ax + By + C = 0 关于点 (x, y) 的对称直线。
SymmetryLineResult computeLineAboutPoint({
  required double lineA,
  required double lineB,
  required double lineC,
  required double x,
  required double y,
}) {
  _finite(<double>[lineA, lineB, lineC, x, y]);
  _requireLine(lineA, lineB);
  return SymmetryLineResult(
    lineA,
    lineB,
    -2 * lineA * x - 2 * lineB * y - lineC,
  );
}

/// 原直线 Px + Qy + R = 0 关于对称轴 Ax + By + C = 0 的对称直线。
SymmetryLineResult computeLineAboutLine({
  required double p,
  required double q,
  required double r,
  required double axisA,
  required double axisB,
  required double axisC,
}) {
  _finite(<double>[p, q, r, axisA, axisB, axisC]);
  _requireLine(axisA, axisB);
  _requireLine(p, q);
  final k = 2 * (p * axisA + q * axisB) / (axisA * axisA + axisB * axisB);
  return SymmetryLineResult(
    p - axisA * k,
    q - axisB * k,
    r - axisC * k,
  );
}
