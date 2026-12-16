import 'core_util.dart';

/// 混合方差。
///
///   总均值 μ = Σ nᵢmᵢ / Σ nᵢ
///   混合方差 = Σ nᵢ(vᵢ + (mᵢ−μ)²) / Σ nᵢ
class MixedVarianceResult {
  const MixedVarianceResult({required this.mean, required this.variance});

  final double mean;
  final double variance;

  Map<String, Object?> toJson() => <String, Object?>{
        'mean': mean,
        'variance': variance,
      };
}

MixedVarianceResult computeMixedVariance({
  required List<double> sizes,
  required List<double> means,
  required List<double> variances,
}) {
  if (sizes.isEmpty) {
    throw const ToolInputException('请至少填写一组数据（各层样本量、均值、方差都要填）');
  }
  if (sizes.length != means.length || sizes.length != variances.length) {
    throw ToolInputException(
      '三组数据的个数必须一致（现在是 ${sizes.length}、'
      '${means.length}、${variances.length}）',
    );
  }

  var total = 0.0;
  for (final n in sizes) {
    if (!n.isFinite || n < 0) {
      throw const ToolInputException('各层样本量必须是非负实数');
    }
    total += n;
  }
  for (final m in means) {
    if (!m.isFinite) throw const ToolInputException('各层均值必须是有限实数');
  }
  for (final v in variances) {
    if (!v.isFinite || v < 0) {
      throw const ToolInputException('各层方差必须是非负实数');
    }
  }
  if (total == 0) {
    throw const ToolInputException('各层样本量之和不能为 0');
  }

  var weighted = 0.0;
  for (var i = 0; i < sizes.length; i++) {
    weighted += sizes[i] * means[i];
  }
  final mean = weighted / total;

  var variance = 0.0;
  for (var i = 0; i < sizes.length; i++) {
    final delta = means[i] - mean;
    variance += sizes[i] * (variances[i] + delta * delta);
  }
  variance /= total;

  return MixedVarianceResult(mean: mean, variance: variance);
}
