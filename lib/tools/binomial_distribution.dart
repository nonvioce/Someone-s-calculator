// tools/binomial_distribution.dart
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';
import 'tool_kit.dart';

/// 二项分布 B(n, p)。
///
///   期望 EX = n·p
///   方差 DX = n·p·(1-p)
///   P(X = i) = C(n,i)·p^i·(1-p)^(n-i)，i = 0…n
///
/// 算式全部交给 Symja：p 允许写 `1/3` 这样的分数，精确概率就原样给分数。
/// 只有画图要 double，才另跑一份数值版表达式（绘图是唯一允许在 Dart 侧碰数的地方）。
/// 精确分数列的最大 n：超过后跳过 Rationalize，避免超大分数串拖垮界面。
const int kBinomialExactMaxN = 2000;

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
      // 计算时再取色：build 里捕获的 scheme 在切主题后不会跟着更新。
      final palette = Md3ChartPalette.of(context);
      final scheme = Theme.of(context).colorScheme;
      // n 只用来数个数、定循环范围，取整数是记账不是算数；
      // p 原样交给 Symja 解析（1/3 这种分数不能被 Dart 折成小数）。
      final n = int.tryParse(_n.text);
      if (n == null || n < 0) {
        throw Exception('试验次数 n 必须是非负整数，现在是「${_n.text}」');
      }
      if (n > 100000) {
        throw Exception('试验次数 n 过大（上限 100000）');
      }
      final p = _p.text;
      if (p.isEmpty) throw Exception('请填写成功概率 p');
      // p 必须落在 [0, 1]：p > 1 或 p < 0 时 C(n,i)·p^i·(1-p)^(n-i) 会算出**负概率**，
      // 界面照常列出来、柱子画到轴下面 —— 静默算错。p 允许写分数（1/3），Dart 解析不了，
      // 所以交给 Symja 判；判不出来（p 是符号）同样按不合法处理。
      // 比较用函数写法（GreaterEqual / LessEqual / And）而不是 `>=` / `<=`：
      // 这三个都在函数审计表里逐条验过，运算符写法没有。
      final inRange = await session.compute(
        'With[{p=$p}, And[GreaterEqual[p,0], LessEqual[p,1]]]',
      );
      if (inRange.text != 'True') {
        throw Exception('成功概率 p 必须在 0 到 1 之间，现在是「$p」');
      }

      final outputs = <ToolOutput>[
        ...await exactAndApprox(session, '期望 EX', 'With[{n=$n,p=$p}, n*p]'),
        ...await exactAndApprox(
          session,
          '方差 DX',
          'With[{n=$n,p=$p}, n*p*(1-p)]',
        ),
      ];

      // 每个 i 的概率：整列一次算出来，再拆成一条一条，这样每条都能单独复制。
      // 精确列走 Rationalize（p 填小数时也能给成分数），数值列给图表用。
      // 只让 Symja 算前 kDistributionDisplayLimit 项：明细本来只展示这些，
      // 大 n 时把全部 n+1 项交给 Symja 会把主线程/内存拖垮。
      final totalCount = n + 1;
      final shown = totalCount < kDistributionDisplayLimit
          ? totalCount
          : kDistributionDisplayLimit;
      // 精确分数列在 n 很大时（如 p=1/3、n=100000 会生成 3^100000 分母）会产出
      // 数 MB 文本拖垮 UI/超时；超过上限时跳过 Rationalize，只展示数值列。
      final probs = n <= kBinomialExactMaxN
          ? parseSymjaList((await session.compute(
              'Rationalize[With[{n=$n,p=$p}, '
              'Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,${shown - 1}}]]]',
            )).text)
          : const <String>[];
      final numeric = await session.compute(
        'With[{n=$n,p=$p}, N[Table[Binomial[n,i]*p^i*(1-p)^(n-i), '
        '{i,0,${shown - 1}}], ${session.approximateDigits}]]',
      );
      final nums = parseSymjaList(numeric.text);
      final itemCount = probs.isNotEmpty
          ? (shown < probs.length ? shown : probs.length)
          : (shown < nums.length ? shown : nums.length);
      for (var i = 0; i < itemCount; i++) {
        final exactText = i < probs.length ? '${probs[i]}' : '${nums[i]}';
        outputs.add(
          ToolText(
            'P(X = $i)',
            withApprox(exactText, i < nums.length ? '${nums[i]}' : ''),
          ),
        );
      }
      if (totalCount > shown) {
        outputs.add(
          ToolText(
            '概率明细',
            '共 $totalCount 项，仅显示前 $shown 项（P(X = 0) … P(X = ${shown - 1})）',
          ),
        );
      }

      final values = nums
          .map(asNumber)
          .whereType<double>()
          .take(shown)
          .toList(growable: false);
      // 截断时不给图表：用前 200 项算峰值会把最后一个截断柱误当成峰，标题却写「概率分布」。
      if (totalCount <= shown && values.length == shown) {
        outputs.add(ToolChart('概率分布', _barChart(values, palette, scheme)));
      }
      return outputs;
    },
  );
  }

  /// 柱状图：最高的那一段（可能并排几个）用第 2 档强调，
  /// 左侧第 1 档、右侧第 3 档 —— 规则不变，颜色统一走图表调色板
  /// （E-Ink 下是黑 / 深灰 / 中灰，仍能分清三种分支）。
  Widget _barChart(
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
