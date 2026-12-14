// tools/binomial_distribution.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'binomial_distribution_core.dart';
import 'core_util.dart';
import 'tool_kit.dart';

/// 二项分布 B(n, p)。
///
///   期望 EX = n·p
///   方差 DX = n·p·(1-p)
///   P(X = i) = C(n,i)·p^i·(1-p)^(n-i)，i = 0…n
///
/// 校验、期望/方差与整列概率全部在 [computeBinomial]（flutter-free）里。
class BinomialDistributionPage extends StatefulWidget {
  const BinomialDistributionPage({super.key});

  @override
  State<BinomialDistributionPage> createState() =>
      _BinomialDistributionPageState();
}

class _BinomialDistributionPageState extends State<BinomialDistributionPage> {
  final _n = ToolField('n (试验次数)', hint: '整数，如 4');
  final _p = ToolField('p (成功概率)', hint: '分数或小数，如 1/3');

  @override
  Widget build(BuildContext context) {
    return ToolScaffold(
      title: '二项分布',
      fields: [_n, _p],
      compute: (session) async {
        final palette = Md3ChartPalette.of(context);
        final scheme = Theme.of(context).colorScheme;
        final r = computeBinomial(
          n: parseInteger(_n.text, 'n (试验次数)'),
          p: parseNumber(_p.text, 'p (成功概率)'),
        );

        final outputs = <ToolOutput>[
          ToolText('期望 EX', formatNumber(r.mean)),
          ToolText('方差 DX', formatNumber(r.variance)),
          for (var i = 0; i < r.probabilities.length; i++)
            ToolText('P(X = ${r.start + i})', formatNumber(r.probabilities[i])),
        ];

        outputs.add(
          ToolChart(
            '概率分布',
            _barChart(r.start, r.probabilities, palette, scheme),
          ),
        );
        return outputs;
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
