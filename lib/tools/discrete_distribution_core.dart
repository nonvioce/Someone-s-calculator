import 'dart:math' as math;

import 'core_util.dart';

/// 离散分布（二项 / 超几何）的公共结果。
class DiscreteDistributionResult {
  const DiscreteDistributionResult({
    required this.mean,
    required this.variance,
    required this.start,
    required this.probabilities,
  });

  final double mean;
  final double variance;

  /// 第一个概率对应的 k。
  final int start;

  final List<double> probabilities;

  Map<String, Object?> toJson() => <String, Object?>{
        'mean': mean,
        'variance': variance,
        'start': start,
        'probabilities': probabilities,
      };
}

/// 二项分布 B(n, p)。
///
///   EX = n·p，DX = n·p·(1−p)
///   P(X=i) = C(n,i)·p^i·(1−p)^(n−i)
DiscreteDistributionResult computeBinomial({
  required int n,
  required double p,
}) {
  if (n < 0) {
    throw ToolInputException('试验次数 n 必须是非负整数，现在是「$n」');
  }
  if (n > 100000) {
    throw const ToolInputException('试验次数 n 过大（上限 100000）');
  }
  if (!(p >= 0 && p <= 1)) {
    throw ToolInputException('成功概率 p 必须在 0 到 1 之间，现在是「$p」');
  }

  final probabilities = <double>[];
  if (p == 0) {
    probabilities.add(1);
    for (var i = 1; i <= n; i++) {
      probabilities.add(0);
    }
  } else if (p == 1) {
    for (var i = 0; i < n; i++) {
      probabilities.add(0);
    }
    probabilities.add(1);
  } else {
    final logP = math.log(p);
    final logQ = math.log(1 - p);
    for (var i = 0; i <= n; i++) {
      probabilities.add(
        _unitClamp(math.exp(logChoose(n, i) + i * logP + (n - i) * logQ)),
      );
    }
  }

  return DiscreteDistributionResult(
    mean: n * p,
    variance: n * p * (1 - p),
    start: 0,
    probabilities: probabilities,
  );
}

/// 超几何分布。
///
///   EX = n·M/N
///   DX = n·M·(N−M)·(N−n) / (N²·(N−1))
///   P(X=k) = C(M,k)·C(N−M,n−k) / C(N,n)
DiscreteDistributionResult computeHypergeometric({
  required int total,
  required int good,
  required int draw,
}) {
  if (total <= 1) {
    throw const ToolInputException('总数 N 必须大于 1（方差公式要除以 N-1）');
  }
  if (total > 100000) {
    throw const ToolInputException('总数 N 过大（上限 100000）');
  }
  if (good < 0 || good > total) {
    throw ToolInputException(
      '满足条件数 M 必须在 0 到 N 之间（现在是 $good，N = $total）',
    );
  }
  if (draw < 0 || draw > total) {
    throw ToolInputException(
      '抽取数 n 必须在 0 到 N 之间（现在是 $draw，N = $total）',
    );
  }

  final start = math.max(0, draw - (total - good));
  final end = math.min(draw, good);
  final denominator = logChoose(total, draw);
  final probabilities = <double>[
    for (var k = start; k <= end; k++)
      _unitClamp(
        math.exp(
          logChoose(good, k) +
              logChoose(total - good, draw - k) -
              denominator,
        ),
      ),
  ];

  return DiscreteDistributionResult(
    mean: draw.toDouble() * good / total,
    variance: draw.toDouble() *
        good *
        (total - good) *
        (total - draw) /
        (total.toDouble() * total * (total - 1)),
    start: start,
    probabilities: probabilities,
  );
}

// ---------------------------------------------------------------------------
// 数值工具：ln Γ 与 ln C(n,k)。
//
// 直接算阶乘会溢出（n 大一点就 Infinity），所以概率一律在 log 空间算，
// 最后 exp 回 [0,1]。Lanczos 近似在 x ≥ 0.5 时相对误差 ~1e-15，足够。
// ---------------------------------------------------------------------------

const _lanczos = <double>[
  0.99999999999980993,
  676.5203681218851,
  -1259.1392167224028,
  771.32342877765313,
  -176.61502916214059,
  12.507343278686905,
  -0.13857109526572012,
  9.9843695780195716e-6,
  1.5056327351493116e-7,
];

/** 概率必须落在 [0, 1]：大 n 的浮点误差可能让值略超界或成 NaN。 */
double _unitClamp(double v) {
  if (!v.isFinite || v < 0) return 0;
  if (v > 1) return 1;
  return v;
}

double logGamma(double x) {
  if (!x.isFinite || x <= 0) {
    throw ArgumentError.value(x, 'x', 'logGamma 只定义在正实数上');
  }
  if (x < 0.5) {
    return math.log(math.pi / math.sin(math.pi * x)) - logGamma(1 - x);
  }
  final z = x - 1;
  var a = _lanczos[0];
  final t = z + 7.5;
  for (var i = 1; i < _lanczos.length; i++) {
    a += _lanczos[i] / (z + i);
  }
  return 0.5 * math.log(2 * math.pi) +
      (z + 0.5) * math.log(t) -
      t +
      math.log(a);
}

double logChoose(int n, int k) {
  if (k < 0 || k > n) return double.negativeInfinity;
  return logGamma(n + 1.0) - logGamma(k + 1.0) - logGamma(n - k + 1.0);
}
