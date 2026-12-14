// tools/regression.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'core_util.dart';
import 'regression_core.dart';
import 'tool_kit.dart';

/// 线性回归 —— 十个统计量与散点/回归直线。
///
/// 数值全部由 [computeRegression]（flutter-free）算好，这里只排版和画图。
class RegressionPage extends StatefulWidget {
  const RegressionPage({super.key});

  @override
  State<RegressionPage> createState() => _RegressionPageState();
}

class _RegressionPageState extends State<RegressionPage> {
  final _x = ToolField('x值', hint: '用空格分隔多个值');
  final _y = ToolField('y值', hint: '用空格分隔多个值');

  @override
  Widget build(BuildContext context) {
    return ToolScaffold(
      title: '线性回归',
      fields: [_x, _y],
      compute: (session) async {
        final palette = Md3ChartPalette.of(context);
        final x = parseNumberList(_x.text, 'x值');
        final y = parseNumberList(_y.text, 'y值');
        final r = computeRegression(x: x, y: y);

        final scatter = <FlSpot>[
          for (final p in r.points) FlSpot(p.x, p.y),
        ];
        final line = <FlSpot>[
          FlSpot(r.minX, r.lineStartY),
          FlSpot(r.maxX, r.lineEndY),
        ];

        return <ToolOutput>[
          ToolText('x 均值 x̄', formatNumber(r.xMean)),
          ToolText('y 均值 ȳ', formatNumber(r.yMean)),
          ToolText('Σ(x−x̄)²', formatNumber(r.sxx)),
          ToolText('Σ(y−ȳ)²', formatNumber(r.syy)),
          ToolText('Σ(x−x̄)(y−ȳ)', formatNumber(r.sxy)),
          ToolText('相关系数 r', formatNumber(r.r)),
          ToolText('斜率 b', formatNumber(r.slope)),
          ToolText('截距 a', formatNumber(r.intercept)),
          ToolText('残差平方和', formatNumber(r.sse)),
          ToolText('决定系数 R²', formatNumber(r.r2)),
          ToolChart(
            '散点与回归直线',
            _scatterWithLine(scatter, line, palette),
          ),
        ];
      },
    );
  }
}

/// 散点 + 回归直线（图不参与复制，所以没有 tex/文本）。
Widget _scatterWithLine(
  List<FlSpot> scatter,
  List<FlSpot> line,
  Md3ChartPalette palette,
) {
  if (scatter.isEmpty && line.isEmpty) {
    return const SizedBox(
      height: 200,
      child: Center(child: Text('没有可绘制的数据')),
    );
  }

  final xs = <double>[...scatter.map((s) => s.x), ...line.map((s) => s.x)];
  final ys = <double>[...scatter.map((s) => s.y), ...line.map((s) => s.y)];
  double lo(Iterable<double> v) => v.reduce((a, b) => a < b ? a : b);
  double hi(Iterable<double> v) => v.reduce((a, b) => a > b ? a : b);

  return SizedBox(
    height: 280,
    child: LineChart(
      LineChartData(
        gridData: FlGridData(show: true),
        titlesData: FlTitlesData(
          topTitles: AxisTitles(sideTitles: SideTitles(showTitles: false)),
          rightTitles: AxisTitles(sideTitles: SideTitles(showTitles: false)),
        ),
        borderData: FlBorderData(show: true),
        minX: lo(xs) - 1,
        maxX: hi(xs) + 1,
        minY: lo(ys) - 1,
        maxY: hi(ys) + 1,
        lineBarsData: [
          if (scatter.isNotEmpty)
            LineChartBarData(
              spots: scatter,
              isCurved: false,
              barWidth: 0,
              color: Colors.transparent,
              dotData: FlDotData(
                show: true,
                getDotPainter: (spot, percent, bar, index) =>
                    FlDotCirclePainter(
                  radius: 4,
                  color: palette.colorAt(0),
                  strokeWidth: 2,
                  strokeColor: palette.colorAt(0),
                ),
              ),
            ),
          if (line.isNotEmpty)
            LineChartBarData(
              spots: line,
              isCurved: false,
              barWidth: 2,
              color: palette.colorAt(1),
              dotData: FlDotData(show: false),
            ),
        ],
      ),
    ),
  );
}
