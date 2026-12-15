import 'core_util.dart';

class GroupAllocationResult {
  const GroupAllocationResult({required this.stirling, required this.ways});
  final int stirling;
  final int ways;

  Map<String, Object?> toJson() => <String, Object?>{
        'stirling': stirling,
        'ways': ways,
      };
}

/// n 个人分成 k 个有区别的、非空的组：k! · S(n, k)。
GroupAllocationResult computeGroupAllocation({
  required int n,
  required int k,
}) {
  if (n < 1) throw const ToolInputException('n 要填一个正整数');
  if (n > 20) throw const ToolInputException('n 过大（上限 20）');
  if (k < 1) throw const ToolInputException('k 要填一个正整数');
  if (k > 20) throw const ToolInputException('k 过大（上限 20）');
  if (k > n) {
    return const GroupAllocationResult(stirling: 0, ways: 0);
  }

  final dp = List<List<int>>.generate(
    n + 1,
    (_) => List<int>.filled(k + 1, 0),
  );
  dp[0][0] = 1;
  for (var i = 1; i <= n; i++) {
    for (var j = 1; j <= k && j <= i; j++) {
      dp[i][j] = dp[i - 1][j - 1] + j * dp[i - 1][j];
    }
  }
  final s = dp[n][k];
  var factorial = 1;
  for (var i = 2; i <= k; i++) {
    factorial *= i;
  }
  if (s != 0 && factorial > 9223372036854775807 ~/ s) {
    throw const ToolInputException('方案数超出 64 位整数范围');
  }
  return GroupAllocationResult(stirling: s, ways: factorial * s);
}
