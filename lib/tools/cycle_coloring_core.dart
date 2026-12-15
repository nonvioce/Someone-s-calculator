import 'core_util.dart';

class CycleColoringResult {
  const CycleColoringResult(this.count);
  final int count;

  Map<String, Object?> toJson() => <String, Object?>{'count': count};
}

/// n 边形（圈图 Cₙ）用 k 种颜色给顶点染色、相邻不同色的方案数：
///   (k−1)ⁿ + (k−1)(−1)ⁿ
CycleColoringResult computeCycleColoring({required int n, required int k}) {
  if (n < 3) throw const ToolInputException('n 要填一个不小于 3 的整数');
  if (k < 1) throw const ToolInputException('k 要填一个正整数');
  if (k <= 2) {
    final count = k == 1 ? 0 : (n.isEven ? 2 : 0);
    return CycleColoringResult(count);
  }
  if (n > 63) throw const ToolInputException('n 过大（上限 63）');
  final base = BigInt.from(k - 1);
  final term = base.pow(n);
  final countBig = n.isEven ? term + base : term - base;
  if (countBig > BigInt.from(0x7fffffffffffffff)) {
    throw const ToolInputException('结果超出 64 位整数范围，请减小 n 或 k');
  }
  return CycleColoringResult(countBig.toInt());
}
