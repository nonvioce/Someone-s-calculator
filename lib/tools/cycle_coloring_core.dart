import 'core_util.dart';

class CycleColoringResult {
  const CycleColoringResult(this.count);
  final int count;

  Map<String, Object?> toJson() => <String, Object?>{'count': count};
}

int _intPow(int base, int exp) {
  var result = 1;
  for (var i = 0; i < exp; i++) {
    result *= base;
  }
  return result;
}

/// n 边形（圈图 Cₙ）用 k 种颜色给顶点染色、相邻不同色的方案数：
///   (k−1)ⁿ + (k−1)(−1)ⁿ
CycleColoringResult computeCycleColoring({required int n, required int k}) {
  if (n < 3) throw const ToolInputException('n 要填一个不小于 3 的整数');
  if (n > 62) throw const ToolInputException('n 过大（上限 62）');
  if (k < 1) throw const ToolInputException('k 要填一个正整数');
  final base = k - 1;
  final term = _intPow(base, n);
  final count = n.isEven ? term + base : term - base;
  return CycleColoringResult(count);
}
