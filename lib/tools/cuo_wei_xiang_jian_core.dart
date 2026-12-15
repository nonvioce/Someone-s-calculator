import 'core_util.dart';

class CuoWeiXiangJianResult {
  const CuoWeiXiangJianResult({
    required this.a,
    required this.b,
    required this.q,
  });

  final double a;
  final double b;
  final double q;

  Map<String, Object?> toJson() => <String, Object?>{
        'a': a,
        'b': b,
        'q': q,
      };
}

/// 错位相减法：aₙ = (a·n + b)·qⁿ⁺ᵐ，
///   A = a·q^(m+1)/(q−1)
///   B = (b·q^(m+1) − A)/(q−1)
CuoWeiXiangJianResult computeCuoWeiXiangJian({
  required double a,
  required double b,
  required double q,
  required int m,
}) {
  for (final v in <double>[a, b, q]) {
    if (!v.isFinite) throw const ToolInputException('输入必须是有限实数');
  }
  if ((q - 1).abs() <= 1e-12) {
    throw const ToolInputException('公比 q 不能等于 1（公式要除以 q−1）');
  }
  if (a == 0 && b == 0) {
    return CuoWeiXiangJianResult(a: 0, b: 0, q: q);
  }
  if (m < -1025 || m > 1023) {
    throw const ToolInputException('指数偏移 m 过大（|m+1| 不能超过 1024）');
  }

  var qPow = 1.0;
  final exp = m + 1;
  if (exp >= 0) {
    for (var i = 0; i < exp; i++) {
      qPow *= q;
    }
  } else {
    if (q == 0) {
      throw const ToolInputException('公比 q = 0 且指数为负时无定义');
    }
    var inv = 1 / q;
    for (var i = 0; i < -exp; i++) {
      qPow *= inv;
    }
  }

  final av = a * qPow / (q - 1);
  final bv = (b * qPow - av) / (q - 1);
  if (!av.isFinite || !bv.isFinite) {
    throw const ToolInputException('公比和指数导致结果不是有限实数');
  }
  return CuoWeiXiangJianResult(a: av, b: bv, q: q);
}
