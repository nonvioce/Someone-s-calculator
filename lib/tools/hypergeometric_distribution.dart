// tools/hypergeometric_distribution.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'tool_kit.dart';

/// 超几何分布。
///
///   期望 EX = n·M/N
///   方差 DX = n·M·(N-M)·(N-n) / (N²·(N-1))
///   P(X = k) = C(M,k)·C(N-M,n-k) / C(N,n)，k = max(0, n-(N-M)) … min(n, M)
///
/// Symja 里 `N` 是内置名（数值近似），所以表达式里的变量一律换成 nn/mm/kk。
/// 精确分数列的最大总数 N：超过后跳过 Rationalize，避免超大分数串拖垮界面。
const int kHypergeometricExactMaxN = 2000;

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
      // 计算时再取色：build 里捕获的 scheme 在切主题后不会跟着更新。
      final palette = Md3ChartPalette.of(context);
      final scheme = Theme.of(context).colorScheme;
      final total = int.tryParse(_total.text);
      final good = int.tryParse(_good.text);
      final draw = int.tryParse(_draw.text);
      if (total == null || good == null || draw == null) {
        throw Exception('总数 N、满足条件数 M、抽取数 n 都必须是整数');
      }
      if (total <= 1) {
        throw Exception('总数 N 必须大于 1（方差公式要除以 N-1）');
      }
      if (total > 100000) {
        throw Exception('总数 N 过大（上限 100000）');
      }
      if (good < 0 || good > total) {
        throw Exception('满足条件数 M 必须在 0 到 N 之间（现在是 $good，N = $total）');
      }
      if (draw < 0 || draw > total) {
        throw Exception('抽取数 n 必须在 0 到 N 之间（现在是 $draw，N = $total）');
      }

      // nn=N，mm=M，kk=n（避开内置名 N）。
      final wrap = 'With[{nn=$total,mm=$good,kk=$draw},';

      final outputs = <ToolOutput>[
        ...await exactAndApprox(session, '期望 EX', '$wrap kk*mm/nn]'),
        ...await exactAndApprox(
          session,
          '方差 DX',
          '$wrap kk*mm*(nn-mm)*(nn-kk)/(nn^2*(nn-1))]',
        ),
      ];

      // 表格里的 k 从 max(0, n-(N-M)) 起，是个偏移量。让 Symja 单独算一次，
      // 拿到起点后才能把第 j 项标成真实的 k。
      final startRes = await session.compute('$wrap Max[0,kk-(nn-mm)]]');
      final start = int.tryParse(startRes.text.trim());
      if (start == null) {
        throw Exception('无法确定 k 的起始值：${startRes.text}');
      }

      // 支撑区间 start..min(draw,good)，只让 Symja 算前 kDistributionDisplayLimit 项。
      final supportEnd = draw < good ? draw : good;
      final supportCount = supportEnd - start + 1;
      final shown = supportCount < kDistributionDisplayLimit
          ? supportCount
          : kDistributionDisplayLimit;
      final probs = total <= kHypergeometricExactMaxN
          ? parseSymjaList((await session.compute(
              '$wrap Rationalize[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/'
              'Binomial[nn,kk], {j, $start, ${start + shown - 1}}]]]',
            )).text)
          : const <String>[];
      final numeric = await session.compute(
        '$wrap N[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], '
        '{j, $start, ${start + shown - 1}}], ${session.approximateDigits}]]',
      );
      final nums = parseSymjaList(numeric.text);
      final itemCount = probs.isNotEmpty
          ? (shown < probs.length ? shown : probs.length)
          : (shown < nums.length ? shown : nums.length);
      for (var i = 0; i < itemCount; i++) {
        final exactText = i < probs.length ? '${probs[i]}' : '${nums[i]}';
        outputs.add(
          ToolText(
            'P(X = ${start + i})',
            withApprox(exactText, i < nums.length ? '${nums[i]}' : ''),
          ),
        );
      }
      if (supportCount > shown) {
        outputs.add(
          ToolText(
            '概率明细',
            '共 $supportCount 项，仅显示前 $shown 项（P(X = $start) … P(X = ${start + shown - 1})）',
          ),
        );
      }

      final values = nums
          .map(asNumber)
          .whereType<double>()
          .take(shown)
          .toList(growable: false);
      // 截断时不给图表：只拿左侧尾部算峰值会把第 200 项误标成峰。
      if (supportCount <= shown && values.length == shown) {
        outputs.add(
          ToolChart('概率分布', _barChart(start, values, palette, scheme)),
        );
      }
      return outputs;
    },
  );
  }

  /// 柱状图：最高的那一段（可能并排几个）用第 2 档强调，
  /// 左侧第 1 档、右侧第 3 档 —— 规则不变，颜色统一走图表调色板
  /// （E-Ink 下是黑 / 深灰 / 中灰，仍能分清三种分支）。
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
                    '${value.toInt()}',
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
                x: start + i,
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
