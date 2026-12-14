import 'package:flutter/material.dart';

import 'core_util.dart';
import 'mixed_variance_core.dart';
import 'tool_kit.dart';

/// 混合方差。
///
///   总均值   μ = Σ nᵢmᵢ / Σ nᵢ
///   混合方差   = Σ nᵢ(vᵢ + (mᵢ-μ)²) / Σ nᵢ
///
/// 校验与数值由 [computeMixedVariance]（flutter-free）完成。
class MixedVariancePage extends StatefulWidget {
  const MixedVariancePage({super.key});

  @override
  State<MixedVariancePage> createState() => _MixedVariancePageState();
}

class _MixedVariancePageState extends State<MixedVariancePage> {
  final _sizes = ToolField('各层样本量 nᵢ', hint: '用空格分隔多个值');
  final _means = ToolField('各层均值 mᵢ', hint: '用空格分隔多个值');
  final _variances = ToolField('各层方差 vᵢ', hint: '用空格分隔多个值');

  @override
  Widget build(BuildContext context) => ToolScaffold(
        title: '混合方差',
        fields: [_sizes, _means, _variances],
        compute: (session) async {
          // 保留原工具的行为：三组都空时给「至少填一组」，而不是逐个字段报空。
          if (_sizes.text.trim().isEmpty) {
            throw const ToolInputException(
              '请至少填写一组数据（各层样本量、均值、方差都要填）',
            );
          }
          final r = computeMixedVariance(
            sizes: parseNumberList(_sizes.text, '各层样本量 nᵢ'),
            means: parseNumberList(_means.text, '各层均值 mᵢ'),
            variances: parseNumberList(_variances.text, '各层方差 vᵢ'),
          );
          return <ToolOutput>[
            ToolText('总均值 μ', formatNumber(r.mean)),
            ToolText('混合方差', formatNumber(r.variance)),
          ];
        },
      );
}
