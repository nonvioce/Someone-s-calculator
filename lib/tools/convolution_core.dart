import 'core_util.dart';

class ConvolutionResult {
  const ConvolutionResult({
    required this.values,
    required this.probabilities,
    required this.total,
  });

  final List<double> values;
  final List<double> probabilities;
  final double total;

  Map<String, Object?> toJson() => <String, Object?>{
        'values': values,
        'probabilities': probabilities,
        'total': total,
      };
}

class _Pair {
  const _Pair(this.index, this.sum, this.prob);
  final int index;
  final double sum;
  final double prob;
}

/// 两个离散分布列的卷积（X + Y 的分布列）。
ConvolutionResult computeConvolution({
  required List<double> xValues,
  required List<double> xProbabilities,
  required List<double> yValues,
  required List<double> yProbabilities,
}) {
  if (xValues.isEmpty || yValues.isEmpty) {
    throw const ToolInputException('请至少填写一行分布数据');
  }
  if (xValues.length != xProbabilities.length) {
    throw const ToolInputException('X 的取值与概率个数必须一致');
  }
  if (yValues.length != yProbabilities.length) {
    throw const ToolInputException('Y 的取值与概率个数必须一致');
  }
  for (final v in <double>[
    ...xValues,
    ...xProbabilities,
    ...yValues,
    ...yProbabilities,
  ]) {
    if (!v.isFinite) {
      throw const ToolInputException('取值与概率必须是有限实数');
    }
  }
  for (final p in <double>[...xProbabilities, ...yProbabilities]) {
    if (p < 0) throw const ToolInputException('概率不能为负数');
  }

  var sumX = 0.0;
  for (final p in xProbabilities) {
    sumX += p;
  }
  if ((sumX - 1).abs() > toolEps) {
    throw const ToolInputException('X 的概率之和必须为 1');
  }
  var sumY = 0.0;
  for (final p in yProbabilities) {
    sumY += p;
  }
  if ((sumY - 1).abs() > toolEps) {
    throw const ToolInputException('Y 的概率之和必须为 1');
  }

  final pairs = <_Pair>[];
  var index = 0;
  for (var i = 0; i < xValues.length; i++) {
    for (var j = 0; j < yValues.length; j++) {
      pairs.add(
        _Pair(
          index++,
          xValues[i] + yValues[j],
          xProbabilities[i] * yProbabilities[j],
        ),
      );
    }
  }
  pairs.sort((p, q) {
    final bySum = p.sum.compareTo(q.sum);
    return bySum != 0 ? bySum : p.index.compareTo(q.index);
  });

  final values = <double>[];
  final probs = <double>[];
  for (final p in pairs) {
    if (values.isNotEmpty &&
        (p.sum - values.last).abs() <= 1e-15 * (1 + values.last.abs())) {
      probs[probs.length - 1] += p.prob;
    } else {
      values.add(p.sum);
      probs.add(p.prob);
    }
  }

  var total = 0.0;
  for (final p in probs) {
    total += p;
  }
  return ConvolutionResult(
    values: values,
    probabilities: probs,
    total: total,
  );
}
