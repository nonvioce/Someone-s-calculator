import 'dart:math' as math;

import 'core_util.dart';

class VectorPoint3 {
  const VectorPoint3(this.x, this.y, this.z);
  final double x;
  final double y;
  final double z;
}

class VectorNormalResult {
  const VectorNormalResult(this.x, this.y, this.z);
  final double x;
  final double y;
  final double z;

  Map<String, Object?> toJson() => <String, Object?>{
        'x': x,
        'y': y,
        'z': z,
      };
}

/// 三点确定平面的法向量：AB × AC。
VectorNormalResult computeVectorNormal(
  VectorPoint3 a,
  VectorPoint3 b,
  VectorPoint3 c,
) {
  final coords = <double>[a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z];
  for (final v in coords) {
    if (!v.isFinite) {
      throw const ToolInputException('坐标必须是有限实数');
    }
  }
  if (a.x == b.x && a.y == b.y && a.z == b.z) {
    throw const ToolInputException('A 与 B 不能是同一个点（AB 为零向量）');
  }
  if (a.x == c.x && a.y == c.y && a.z == c.z) {
    throw const ToolInputException('A 与 C 不能是同一个点（AC 为零向量）');
  }
  if (b.x == c.x && b.y == c.y && b.z == c.z) {
    throw const ToolInputException('B 与 C 不能是同一个点（BC 为零向量）');
  }

  final abx = b.x - a.x;
  final aby = b.y - a.y;
  final abz = b.z - a.z;
  final acx = c.x - a.x;
  final acy = c.y - a.y;
  final acz = c.z - a.z;

  final nx = aby * acz - abz * acy;
  final ny = abz * acx - abx * acz;
  final nz = abx * acy - aby * acx;
  final normAb = math.sqrt(abx * abx + aby * aby + abz * abz);
  final normAc = math.sqrt(acx * acx + acy * acy + acz * acz);
  final normCross = math.sqrt(nx * nx + ny * ny + nz * nz);
  if (!normCross.isFinite || normCross <= 1e-12 * normAb * normAc) {
    throw const ToolInputException('三点共线（AB × AC 为零向量）');
  }
  return VectorNormalResult(nx, ny, nz);
}
