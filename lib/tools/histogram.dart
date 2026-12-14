// tools/histogram.dart
import 'package:flutter/material.dart';

import 'core_util.dart';
import 'histogram_chart.dart';
import 'histogram_core.dart';
import 'tool_kit.dart';

/// 直方图统计。
///
/// 校验与数值计算全部在 [computeHistogram]（flutter-free），这里只负责
/// 取输入、排版和把结果画成图。
class HistogramPage extends StatefulWidget {
  const HistogramPage({super.key});

  @override
  State<HistogramPage> createState() => _HistogramPageState();
}

class _HistogramPageState extends State<HistogramPage> {
  final _a = ToolField('左端点 a', hint: '如 0');
  final _d = ToolField('组距 d', hint: '如 1');
  final _f = ToolField('各组频率（用空格分隔）', hint: '用空格分隔多个值，和为 1');
  final _pct = ToolField('百分位数（可选）', hint: '留空则不算，如 3/4 或 0.75');

  @override
  Widget build(BuildContext context) => ToolScaffold(
        title: '直方图统计',
        fields: [_a, _d, _f, _pct],
        compute: (session) async {
          final a = parseNumber(_a.text, '左端点 a');
          final d = parseNumber(_d.text, '组距 d');
          final f = parseNumberList(_f.text, '各组频率');
          final pct = _pct.text.trim().isEmpty
              ? null
              : parseNumber(_pct.text, '百分位数');

          final r = computeHistogram(
            a: a,
            d: d,
            frequencies: f,
            percentile: pct,
          );

          return <ToolOutput>[
            ToolText('均值', formatNumber(r.mean)),
            ToolText('方差', formatNumber(r.variance)),
            ToolText('中位数', formatNumber(r.median)),
            if (r.percentile != null)
              ToolText('${_pct.text.trim()} 百分位数', formatNumber(r.percentile!)),
            ToolChart(
              '直方图',
              HistogramChart(
                edges: r.edges,
                heights: r.heights,
                edgeLabels: <String>[
                  for (final e in r.edges) formatNumber(e),
                ],
              ),
            ),
          ];
        },
      );
}
