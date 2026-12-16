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
  // 直线系数只定到比例常数：只拒绝真正的零系数，极小系数仍是一条合法直线。
  if (a == 0 && b == 0) {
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
  if (!denom.isFinite) {
    throw const ToolInputException('直线系数的绝对值过大（A²+B² 溢出）');
  }
  final t = (lineA * x + lineB * y + lineC) / denom;
  final rx = x - 2 * lineA * t;
  final ry = y - 2 * lineB * t;
  if (!rx.isFinite || !ry.isFinite) {
    throw const ToolInputException('对称点坐标溢出');
  }
  return SymmetryPointResult(rx, ry);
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
  final c = -2 * lineA * x - 2 * lineB * y - lineC;
  if (!c.isFinite) throw const ToolInputException('对称直线系数溢出');
  return SymmetryLineResult(lineA, lineB, c);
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
  final denom = axisA * axisA + axisB * axisB;
  if (!denom.isFinite) {
    throw const ToolInputException('直线系数的绝对值过大（A²+B² 溢出）');
  }
  final k = 2 * (p * axisA + q * axisB) / denom;
  if (!k.isFinite) throw const ToolInputException('对称轴系数溢出');
  final ra = p - axisA * k;
  final rb = q - axisB * k;
  final rc = r - axisC * k;
  if (!ra.isFinite || !rb.isFinite || !rc.isFinite) {
    throw const ToolInputException('对称直线系数溢出');
  }
  return SymmetryLineResult(ra, rb, rc);
}
