// tools/chi_square.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'chi_square_core.dart';
import 'core_util.dart';
import 'tool_kit.dart';

/// 卡方检验（2×2 列联表）。
///
///   K² = n(ad − bc)² / ((a+b)(c+d)(a+c)(b+d))，n = a+b+c+d
///
/// 校验与 K² 由 [computeChiSquare]（flutter-free）给出；图表只用它的比例。
class ChiSquarePage extends StatefulWidget {
  const ChiSquarePage({super.key});

  @override
  State<ChiSquarePage> createState() => _ChiSquarePageState();
}

class _ChiSquarePageState extends State<ChiSquarePage> {
  final _a = ToolField('a', hint: '第一行左');
  final _b = ToolField('b', hint: '第一行右', rowWithPrevious: true);
  final _c = ToolField('c', hint: '第二行左');
  final _d = ToolField('d', hint: '第二行右', rowWithPrevious: true);

  @override
  Widget build(BuildContext context) {
    return ToolScaffold(
      title: '卡方检验',
      fields: [_a, _b, _c, _d],
      compute: (session) async {
        final palette = Md3ChartPalette.of(context);
        final scheme = Theme.of(context).colorScheme;
        final r = computeChiSquare(
          a: parseNumber(_a.text, 'a'),
          b: parseNumber(_b.text, 'b'),
          c: parseNumber(_c.text, 'c'),
          d: parseNumber(_d.text, 'd'),
        );
        final p = r.proportions;

        return <ToolOutput>[
          ToolText('K²', formatNumber(r.k2)),
          ToolChart(
            '各组比例',
            _barChart(p[0], p[1], p[2], p[3], palette, scheme),
          ),
        ];
      },
    );
  }

  /// 等高堆积条形图：两组各按 类别A / 类别B 的比例堆积，纵轴百分比。
  Widget _barChart(
    double a1,
    double b1,
    double a2,
    double b2,
    Md3ChartPalette palette,
    ColorScheme scheme,
  ) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        SizedBox(
          height: 220,
          child: BarChart(
            BarChartData(
              alignment: BarChartAlignment.spaceAround,
              maxY: 1.0,
              barTouchData: BarTouchData(enabled: false),
              titlesData: FlTitlesData(
                show: true,
                bottomTitles: AxisTitles(
                  sideTitles: SideTitles(
                    showTitles: true,
                    getTitlesWidget: (value, meta) =>
                        Text(value.toInt() == 0 ? '组1' : '组2'),
                  ),
                ),
                leftTitles: AxisTitles(
                  sideTitles: SideTitles(
                    showTitles: true,
                    reservedSize: 40,
                    getTitlesWidget: (value, meta) =>
                        Text('${(value * 100).toInt()}%'),
                  ),
                ),
                topTitles:
                    AxisTitles(sideTitles: SideTitles(showTitles: false)),
                rightTitles:
                    AxisTitles(sideTitles: SideTitles(showTitles: false)),
              ),
              gridData: FlGridData(
                show: true,
                drawVerticalLine: false,
                getDrawingHorizontalLine: (value) => FlLine(
                  color: scheme.outlineVariant.withValues(alpha: 0.3),
                  strokeWidth: 1,
                ),
              ),
              borderData: FlBorderData(show: false),
              barGroups: [
                BarChartGroupData(
                  x: 0,
                  groupVertically: true,
                  barsSpace: 4,
                  barRods: [
                    BarChartRodData(
                      fromY: 0,
                      toY: a1,
                      color: palette.colorAt(0),
                      borderSide: palette.border,
                      width: 30,
                    ),
                    BarChartRodData(
                      fromY: a1,
                      toY: a1 + b1,
                      color: palette.colorAt(1),
                      borderSide: palette.border,
                      width: 30,
                    ),
                  ],
                ),
                BarChartGroupData(
                  x: 1,
                  groupVertically: true,
                  barsSpace: 4,
                  barRods: [
                    BarChartRodData(
                      fromY: 0,
                      toY: a2,
                      color: palette.colorAt(0),
                      borderSide: palette.border,
                      width: 30,
                    ),
                    BarChartRodData(
                      fromY: a2,
                      toY: a2 + b2,
                      color: palette.colorAt(1),
                      borderSide: palette.border,
                      width: 30,
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
        const SizedBox(height: Md3Space.space125),
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            _legend(palette.colorAt(0), '类别A', palette.border),
            const SizedBox(width: Md3Space.space250),
            _legend(palette.colorAt(1), '类别B', palette.border),
          ],
        ),
      ],
    );
  }

  Widget _legend(Color color, String text, BorderSide border) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: Md3Space.space200,
            height: Md3Space.space200,
            decoration: BoxDecoration(
              color: color,
              border: border.style == BorderStyle.none
                  ? null
                  : Border.all(color: border.color, width: border.width),
            ),
          ),
          const SizedBox(width: Md3Space.space100),
          Text(text),
        ],
      );
}
