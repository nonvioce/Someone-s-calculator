// tools/histogram.dart
import 'package:flutter/material.dart';

import 'histogram_chart.dart';
import 'tool_kit.dart';

/// 直方图统计。
///
///   组中值 midᵢ = a + i·d + d/2（i 从 0 起）
///   均值 = Σ midᵢfᵢ
///   方差 = Σ (midᵢ-均值)²fᵢ
///   中位数 / 百分位数：累计频率首次超过目标 p 的那一组内插
///
/// 频率和、均值、方差、分位数全部交给 Symja 求精确值；图表要 double，
/// 才另跑一份 `N[...]` 的数值版。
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
      final a = _a.text, d = _d.text;
      if (a.isEmpty || d.isEmpty) throw Exception('请填写左端点 a 和组距 d');
      if (_f.count == 0) throw Exception('请至少填一个频率');
      final f = _f.list;

      // 百分位数那一栏的单位是**比例**（0~1），不是百分数：hint 写的是「如 3/4 或 0.75」，
      // 中位数那一行用的也是 1/2，而 _quantile 是拿 p 去和累计频率（和为 1）比。
      // p >= 1 时 `q>p` 永远不命中，FirstPosition 返回空，Symja 只能吐垃圾；
      // p <= 0 时第一组必然命中，内插出来的值也不对。两种都是静默算错，所以先拦。
      // 比较用函数写法（Greater / Less / And）：这三个都在函数审计表里逐条验过。
      if (_pct.text.isNotEmpty) {
        final p = _pct.text;
        final pOk = await session.compute(
          'With[{p=$p}, And[Greater[p,0], Less[p,1]]]',
        );
        if (pOk.text != 'True') {
          throw Exception('百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$p」');
        }
      }

      // 频率之和必须为 1：交给 Symja 求 Total，再让 Symja 判等。
      //
      // 判等也要走 Symja：频率填小数时 `Total` 回的是 `1.0`，拿 Dart 的
      // 字符串去比 `1` 会把合法输入判成错的（用户实测反馈过）。
      final ok = await session.compute('Total[$f] == 1');
      if (ok.text != 'True') {
        final sum = await session.compute('Total[$f]');
        throw Exception('各组频率之和必须为 1，当前为 ${sum.text}');
      }

      // mid 在均值和方差两个式子里都要用，用嵌套 With 定义一次，避免重复一大串。
      final mean =
          'With[{a=$a,d=$d,f=$f}, '
          'With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]';
      final variance =
          'With[{a=$a,d=$d,f=$f}, '
          'With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, '
          'Total[(mid-Total[mid*f])^2*f]]]';

      final outputs = <ToolOutput>[
        ...await exactAndApprox(session, '均值', mean),
        ...await exactAndApprox(session, '方差', variance),
        ...await exactAndApprox(session, '中位数', _quantile(a, d, f, '1/2')),
      ];

      if (_pct.text.isNotEmpty) {
        outputs.addAll(
          await exactAndApprox(
            session,
            '${_pct.text} 百分位数',
            _quantile(a, d, f, _pct.text),
          ),
        );
      }

      // 图表：横轴是连续数值轴，边界从 a 起逐组累加 d，共 n+1 个。
      // 边界标签尽量用 Symja 原文（1/2 就写 1/2）；柱高是频率密度 f/d。
      final lr = parseSymjaList(
        (await session.compute(
          'With[{a=$a,d=$d,f=$f}, Table[{a+i*d, a+(i+1)*d}, {i,0,Length[f]-1}]]',
        )).text,
      );
      final dens = parseSymjaList(
        (await session.compute(
          'With[{a=$a,d=$d,f=$f}, N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]',
        )).text,
      ).map(asNumber).whereType<double>().toList(growable: false);
      // 数值边界也走 Symja 的 N[]：a、d 填分数时 Dart 的 double.parse
      // 解析不了 "1/2"，不能拿原文直接算坐标。
      final edges = parseSymjaList(
        (await session.compute(
          'With[{a=$a,d=$d,f=$f}, N[Table[a+i*d, {i,0,Length[f]}], 8]]',
        )).text,
      ).map(asNumber).whereType<double>().toList(growable: false);
      if (edges.length == dens.length + 1 && dens.isNotEmpty) {
        // 先放数值做兜底，再用 lr 里的精确端点替换（含末组右端点）。
        final edgeLabels = [
          for (var i = 0; i < edges.length; i++) '${edges[i]}',
        ];
        for (var i = 0; i < lr.length && i + 1 < edgeLabels.length; i++) {
          final item = lr[i];
          if (item is List && item.length >= 2) {
            edgeLabels[i] = '${item[0]}';
            edgeLabels[i + 1] = '${item[1]}';
          }
        }
        outputs.add(
          ToolChart(
            '直方图',
            HistogramChart(
              edges: edges,
              heights: dens,
              edgeLabels: edgeLabels,
            ),
          ),
        );
      }
      return outputs;
    },
  );

  /// 累计频率首次超过 p 的那一组内插。中位数把 p 取 1/2。
  String _quantile(String a, String d, String f, String p) =>
      'With[{a=$a,d=$d,f=$f,p=$p}, '
      'Module[{cum=Accumulate[f],k}, '
      'k=First[FirstPosition[cum, q_ /; q>p]]; '
      'a+(k-1)*d+(p-If[k==1,0,cum[[k-1]]])/f[[k]]*d]]';
}
