import 'core_util.dart';

/// 直方图统计的纯计算。
///
///   组中值 midᵢ = a + i·d + d/2
///   均值 = Σ midᵢfᵢ
///   方差 = Σ (midᵢ-均值)²fᵢ
///   中位数 / 百分位数：累计频率首次超过 p 的那一组内插
class HistogramResult {
  const HistogramResult({
    required this.mean,
    required this.variance,
    required this.median,
    required this.percentile,
    required this.edges,
    required this.heights,
  });

  final double mean;
  final double variance;
  final double median;
  final double? percentile;

  /// 分组边界，长度 = 组数 + 1。
  final List<double> edges;

  /// 频率密度 f/d，柱面积 = 该组频率。
  final List<double> heights;

  Map<String, Object?> toJson() => <String, Object?>{
        'mean': mean,
        'variance': variance,
        'median': median,
        if (percentile != null) 'percentile': percentile,
        'edges': edges,
        'heights': heights,
      };
}

HistogramResult computeHistogram({
  required double a,
  required double d,
  required List<double> frequencies,
  double? percentile,
}) {
  if (frequencies.isEmpty) {
    throw const ToolInputException('请至少填一个频率');
  }
  if (!a.isFinite) {
    throw const ToolInputException('起点 a 必须是有限实数');
  }
  if (d == 0) {
    throw const ToolInputException('组距 d 不能为 0');
  }
  if (!d.isFinite || d < 0) {
    throw const ToolInputException('组距 d 必须大于 0');
  }
  if (percentile != null && !(percentile > 0 && percentile < 1)) {
    throw const ToolInputException(
      '百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75）',
    );
  }

  var sum = 0.0;
  for (final f in frequencies) {
    if (!f.isFinite || f < 0) {
      throw const ToolInputException('各组频率必须是非负有限实数');
    }
    sum += f;
  }
  if ((sum - 1).abs() > toolEps) {
    throw ToolInputException(
      '各组频率之和必须为 1，当前为 ${formatNumber(sum)}',
    );
  }

  final n = frequencies.length;
  final mids = <double>[
    for (var i = 0; i < n; i++) a + i * d + d / 2,
  ];

  var mean = 0.0;
  for (var i = 0; i < n; i++) {
    mean += mids[i] * frequencies[i];
  }

  var variance = 0.0;
  for (var i = 0; i < n; i++) {
    final delta = mids[i] - mean;
    variance += delta * delta * frequencies[i];
  }

  double quantile(double p) {
    var cum = 0.0;
    for (var i = 0; i < n; i++) {
      cum += frequencies[i];
      if (cum > p) {
        final prev = i == 0 ? 0.0 : cum - frequencies[i];
        return a + i * d + (p - prev) / frequencies[i] * d;
      }
    }
    // p 已在 (0,1) 内，频率和又校验为 1，理论到不了这里；给末组右端点兜底。
    return a + n * d;
  }

  return HistogramResult(
    mean: mean,
    variance: variance,
    median: quantile(0.5),
    percentile: percentile == null ? null : quantile(percentile),
    edges: <double>[for (var i = 0; i <= n; i++) a + i * d],
    heights: <double>[for (final f in frequencies) f / d],
  );
}
