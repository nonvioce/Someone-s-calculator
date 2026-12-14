// tools/hypergeometric_distribution.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'core_util.dart';
import 'hypergeometric_distribution_core.dart';
import 'tool_kit.dart';

/// 超几何分布。
///
///   期望 EX = n·M/N
///   方差 DX = n·M·(N-M)·(N-n) / (N²·(N-1))
///   P(X = k) = C(M,k)·C(N-M,n-k) / C(N,n)，k = max(0, n-(N-M)) … min(n, M)
class HypergeometricDistributionPage extends StatefulWidget {
  const HypergeometricDistributionPage({super.key});

  @override
  State<HypergeometricDistributionPage> createState() =>
      _HypergeometricDistributionPageState();
}

class _HypergeometricDistributionPageState
    extends State<HypergeometricDistributionPage> {
  final _total = ToolField('总数 N', hint: '整数，如 10');
  final _good = ToolField('满足条件数 M', hint: '整数，如 4');
  final _draw = ToolField('抽取数 n', hint: '整数，如 3');

  @override
  Widget build(BuildContext context) {
    return ToolScaffold(
      title: '超几何分布',
      fields: [_total, _good, _draw],
      compute: (session) async {
        final palette = Md3ChartPalette.of(context);
        final scheme = Theme.of(context).colorScheme;
        final r = computeHypergeometric(
          total: parseInteger(_total.text, '总数 N'),
          good: parseInteger(_good.text, '满足条件数 M'),
          draw: parseInteger(_draw.text, '抽取数 n'),
        );

        return <ToolOutput>[
          ToolText('期望 EX', formatNumber(r.mean)),
          ToolText('方差 DX', formatNumber(r.variance)),
          for (var i = 0; i < r.probabilities.length; i++)
            ToolText('P(X = ${r.start + i})', formatNumber(r.probabilities[i])),
          ToolChart(
            '概率分布',
            _barChart(r.start, r.probabilities, palette, scheme),
          ),
        ];
      },
    );
  }

  /// 柱状图：最高的那一段（可能并排几个）用第 2 档强调，
  /// 左侧第 1 档、右侧第 3 档。
  Widget _barChart(
    int start,
    List<double> probs,
    Md3ChartPalette palette,
    ColorScheme scheme,
  ) {
    var maxProb = 0.0;
    for (final v in probs) {
      if (v > maxProb) maxProb = v;
    }
    var firstMax = -1, lastMax = -1;
    for (var i = 0; i < probs.length; i++) {
      if (probs[i] == maxProb) {
        if (firstMax < 0) firstMax = i;
        lastMax = i;
      }
    }
    Color colorAt(int i) {
      if (i >= firstMax && i <= lastMax) return palette.colorAt(1);
      return i < firstMax ? palette.colorAt(0) : palette.colorAt(2);
    }

    return SizedBox(
      height: 300,
      child: BarChart(
        BarChartData(
          barTouchData: BarTouchData(enabled: false),
          alignment: BarChartAlignment.spaceAround,
          maxY: maxProb == 0 ? 1.0 : maxProb * 1.1,
          borderData: FlBorderData(show: true),
          gridData: FlGridData(show: true),
          titlesData: FlTitlesData(
            bottomTitles: AxisTitles(
              sideTitles: SideTitles(
                showTitles: true,
                reservedSize: 30,
                getTitlesWidget: (value, meta) => Padding(
                  padding: const EdgeInsets.only(top: Md3Space.space100),
                  child: Text(
                    '${start + value.toInt()}',
                    style: Md3TypeScale.labelSmall.copyWith(
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                ),
              ),
            ),
            leftTitles: AxisTitles(
              sideTitles: SideTitles(
                showTitles: true,
                reservedSize: 40,
                getTitlesWidget: (value, meta) => value % 0.1 == 0
                    ? Text(
                        value.toStringAsFixed(1),
                        style: Md3TypeScale.labelSmall.copyWith(
                          color: scheme.onSurfaceVariant,
                        ),
                      )
                    : const Text(''),
              ),
            ),
            topTitles: AxisTitles(sideTitles: SideTitles(showTitles: false)),
            rightTitles: AxisTitles(sideTitles: SideTitles(showTitles: false)),
          ),
          barGroups: [
            for (var i = 0; i < probs.length; i++)
              BarChartGroupData(
                x: i,
                barRods: [
                  BarChartRodData(
                    toY: probs[i],
                    color: colorAt(i),
                    borderSide: palette.border,
                    width: 16,
                    borderRadius: Md3ShapeTokens.extraSmallRadius,
                  ),
                ],
              ),
          ],
        ),
      ),
    );
  }
}
