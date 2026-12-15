// 绘图采样与折线构建的纯计算层（不 import Flutter）。
//
// 口径与 Dart 侧 function_plotter / parametric_plotter 的原逻辑一致：
//  · 显函数 y=f(x)：采样点数 = round((to-from)*perUnit).clamp(200, 2000)
//    （SymjaBridge.sample 实际会把 count 压到 2..2000，这里直接对齐有效次数）；
//  · 参数方程：n = round((tMax-tMin)/step)+1，clamp(2, 2000)；
//  · 任一分量是 NaN / ±Inf 都是「抬笔」断点：不连过去，也不当 0。
//
// 本文件是唯一实现源：Widget 调用这里的校验/构建，golden 生成器也调用这里，
// Kotlin 侧 `tools/PlotCore.kt` 逐函数对照。
library;

import 'dart:math' as math;

import 'core_util.dart';

class PlotPoint {
  const PlotPoint(this.x, this.y);

  final double x;
  final double y;

  bool get isFinite => x.isFinite && y.isFinite;

  @override
  String toString() => 'PlotPoint($x, $y)';
}

class ParametricSpec {
  const ParametricSpec({
    required this.tMin,
    required this.tMax,
    required this.step,
    required this.count,
  });

  final double tMin;
  final double tMax;
  final double step;
  final int count;

  Map<String, Object?> toJson() => <String, Object?>{
        'tMin': tMin,
        'tMax': tMax,
        'step': step,
        'count': count,
      };
}

class PlotSeriesData {
  const PlotSeriesData({
    required this.count,
    required this.points,
    required this.segments,
    required this.breaks,
    required this.closed,
  });

  final int count;
  final List<PlotPoint> points;
  final List<List<PlotPoint>> segments;

  /// 非有限点（NaN / ±Inf）的下标；这些位置就是抬笔断点。
  final List<int> breaks;
  final bool closed;
}

/// JSON 不能表示 NaN/±Infinity：golden 里统一编码成这三个字符串。
Object plotNumber(double v) {
  if (v.isNaN) return 'NaN';
  if (v.isInfinite) return v > 0 ? 'Infinity' : '-Infinity';
  return v;
}

double decodePlotNumber(Object? v) {
  if (v is num) return v.toDouble();
  switch (v) {
    case 'NaN':
      return double.nan;
    case 'Infinity':
      return double.infinity;
    case '-Infinity':
      return double.negativeInfinity;
  }
  throw FormatException('不是合法的绘图数值：$v');
}

List<double> decodePlotNumbers(List<Object?> raw) =>
    <double>[for (final v in raw) decodePlotNumber(v)];

Map<String, Object?> plotPointJson(PlotPoint p) => <String, Object?>{
      'x': plotNumber(p.x),
      'y': plotNumber(p.y),
    };

List<Map<String, Object?>> _pointsJson(List<PlotPoint> ps) =>
    <Map<String, Object?>>[for (final p in ps) plotPointJson(p)];

Map<String, Object?> plotSeriesJson(PlotSeriesData d) => <String, Object?>{
      'count': d.count,
      'points': _pointsJson(d.points),
      'breaks': d.breaks,
      'segmentCount': d.segments.length,
      'segments': <List<Map<String, Object?>>>[
        for (final seg in d.segments) _pointsJson(seg),
      ],
      'closed': d.closed,
      'first': plotPointJson(d.points.first),
      'last': plotPointJson(d.points.last),
    };

void _checkRange(double lo, double hi, String label) {
  if (!lo.isFinite || !hi.isFinite) {
    throw ToolInputException('$label范围必须是有限数');
  }
  if (lo >= hi) {
    throw ToolInputException('$label最小值必须小于最大值');
  }
}

/// 显函数 y=f(x) 在 [from, to] 上的采样点数。
int explicitSampleCount(
  double from,
  double to, {
  double perUnit = 60,
  int minCount = 200,
  int maxCount = 2000,
}) {
  _checkRange(from, to, '横轴');
  if (!perUnit.isFinite || perUnit <= 0) {
    throw const ToolInputException('每单位采样点数必须是有限正数');
  }
  if (minCount < 2 || maxCount < minCount) {
    throw const ToolInputException('采样点数上下限不合法');
  }
  final q = (to - from) * perUnit;
  if (!q.isFinite) return maxCount;
  final raw = q.round();
  if (raw < minCount) return minCount;
  if (raw > maxCount) return maxCount;
  return raw;
}

/// 显函数请求校验 + 采样计划。非法表达式（空串）在这里拦住。
Map<String, Object?> planExplicitRequest({
  required String expr,
  required double from,
  required double to,
  double perUnit = 60,
  int minCount = 200,
  int maxCount = 2000,
}) {
  if (expr.trim().isEmpty) {
    throw const ToolInputException('请填写函数表达式');
  }
  return <String, Object?>{
    'count': explicitSampleCount(
      from,
      to,
      perUnit: perUnit,
      minCount: minCount,
      maxCount: maxCount,
    ),
  };
}

/// 第 i 个采样点的横坐标，与 SymjaSamples.xAt / SymjaBridge.sample 对齐。
double plotXAt(int i, int count, double from, double to) {
  if (!from.isFinite || !to.isFinite) {
    throw const ToolInputException('采样区间必须是有限数');
  }
  if (from >= to) {
    throw const ToolInputException('采样区间左端点必须小于右端点');
  }
  if (count < 2) {
    throw const ToolInputException('采样点数至少为 2');
  }
  return from + i * (to - from) / (count - 1);
}

List<int> _breakIndices(List<PlotPoint> points) {
  final out = <int>[];
  for (var i = 0; i < points.length; i++) {
    if (!points[i].isFinite) out.add(i);
  }
  return out;
}

/// 把含 NaN/±Inf 的点列切成有限折线段：遇到非有限点就抬笔。
List<List<PlotPoint>> splitPlotSegments(List<PlotPoint> points) {
  final out = <List<PlotPoint>>[];
  var cur = <PlotPoint>[];
  for (final p in points) {
    if (!p.isFinite) {
      if (cur.isNotEmpty) {
        out.add(cur);
        cur = <PlotPoint>[];
      }
      continue;
    }
    cur.add(p);
  }
  if (cur.isNotEmpty) out.add(cur);
  return out;
}

(PlotPoint, PlotPoint)? _clipSegment(
  PlotPoint a,
  PlotPoint b,
  double xMin,
  double xMax,
  double yMin,
  double yMax,
) {
  var t0 = 0.0;
  var t1 = 1.0;
  final dx = b.x - a.x;
  final dy = b.y - a.y;

  bool clip(double p, double q) {
    if (p == 0) return q >= 0;
    final r = q / p;
    if (p < 0) {
      if (r > t1) return false;
      if (r > t0) t0 = r;
    } else {
      if (r < t0) return false;
      if (r < t1) t1 = r;
    }
    return true;
  }

  if (!clip(-dx, a.x - xMin)) return null;
  if (!clip(dx, xMax - a.x)) return null;
  if (!clip(-dy, a.y - yMin)) return null;
  if (!clip(dy, yMax - a.y)) return null;
  if (t0 > t1) return null;

  PlotPoint at(double t) => PlotPoint(a.x + t * dx, a.y + t * dy);
  final p = t0 == 0.0 ? a : at(t0);
  final q = t1 == 1.0 ? b : at(t1);
  if (!p.isFinite || !q.isFinite) return null;
  return (p, q);
}

/// 把有限折线裁剪到矩形窗口（Liang–Barsky）。出窗的段直接丢弃/截断，
/// 断点处绝不跨段连线。
List<List<PlotPoint>> clipPlotSegments(
  List<List<PlotPoint>> segments, {
  required double xMin,
  required double xMax,
  required double yMin,
  required double yMax,
}) {
  _checkRange(xMin, xMax, '横轴');
  _checkRange(yMin, yMax, '纵轴');
  final out = <List<PlotPoint>>[];
  for (final seg in segments) {
    List<PlotPoint>? cur;
    PlotPoint? prevEnd;
    for (var i = 0; i + 1 < seg.length; i++) {
      final a = seg[i];
      final b = seg[i + 1];
      if (!a.isFinite || !b.isFinite) {
        cur = null;
        prevEnd = null;
        continue;
      }
      final clipped = _clipSegment(a, b, xMin, xMax, yMin, yMax);
      if (clipped == null) {
        cur = null;
        prevEnd = null;
        continue;
      }
      final (p, q) = clipped;
      if (cur != null &&
          prevEnd != null &&
          prevEnd.x == p.x &&
          prevEnd.y == p.y) {
        cur.add(q);
      } else {
        cur = <PlotPoint>[p, q];
        out.add(cur);
      }
      prevEnd = q;
    }
  }
  return out;
}

/// 由显函数采样结果构建点列与折线段。
///
/// [ys] 是等间隔采样得到的 y；x 由 [plotXAt] 计算。给了 [yMin]/[yMax] 时
/// 对折线做窗口裁剪（边界裁剪），否则原样保留（由绘制层 clipRect 兜底）。
PlotSeriesData buildExplicitSeries({
  required List<double> ys,
  required double from,
  required double to,
  double? yMin,
  double? yMax,
}) {
  _checkRange(from, to, '横轴');
  if (ys.length < 2) {
    throw const ToolInputException('采样点数至少为 2');
  }
  if ((yMin == null) != (yMax == null)) {
    throw const ToolInputException('纵轴范围必须同时给出上下界');
  }
  final points = <PlotPoint>[
    for (var i = 0; i < ys.length; i++)
      PlotPoint(plotXAt(i, ys.length, from, to), ys[i]),
  ];
  var segments = splitPlotSegments(points);
  if (yMin != null && yMax != null) {
    segments = clipPlotSegments(
      segments,
      xMin: from,
      xMax: to,
      yMin: yMin,
      yMax: yMax,
    );
  }
  return PlotSeriesData(
    count: points.length,
    points: points,
    segments: segments,
    breaks: _breakIndices(points),
    closed: false,
  );
}

/// 参数方程请求校验与点数计算（错误文案与 Dart Widget 原逻辑逐字一致）。
ParametricSpec planParametricRequest({
  required String xExpr,
  required String yExpr,
  required String tMinRaw,
  required String tMaxRaw,
  required String stepRaw,
}) {
  if (xExpr.trim().isEmpty || yExpr.trim().isEmpty) {
    throw const ToolInputException('请填写 x(t) 和 y(t) 表达式');
  }
  final tMin = double.tryParse(tMinRaw.trim());
  final tMax = double.tryParse(tMaxRaw.trim());
  final step = double.tryParse(stepRaw.trim());
  if (tMin == null || tMax == null || step == null) {
    throw const ToolInputException('请输入有效的 t 范围与步长');
  }
  if (!tMin.isFinite || !tMax.isFinite || !step.isFinite) {
    throw const ToolInputException('t 范围与步长必须是有限数');
  }
  if (tMin >= tMax) {
    throw const ToolInputException('t 最小值必须小于 t 最大值');
  }
  if (step <= 0) {
    throw const ToolInputException('步长必须大于 0');
  }
  final q = (tMax - tMin) / step;
  final n = q >= 1999.0 ? 2000 : (q.round() + 1 < 2 ? 2 : (q.round() + 1 > 2000 ? 2000 : q.round() + 1));
  return ParametricSpec(tMin: tMin, tMax: tMax, step: step, count: n);
}

/// 参数曲线闭合判断：首尾都有限，且两点距离不超过跨度 * eps。
bool isParametricClosed(List<PlotPoint> points, {double eps = 1e-9}) {
  if (points.length < 2) return false;
  final first = points.first;
  final last = points.last;
  if (!first.isFinite || !last.isFinite) return false;
  var minX = first.x;
  var maxX = first.x;
  var minY = first.y;
  var maxY = first.y;
  for (final p in points) {
    if (!p.isFinite) continue;
    minX = math.min(minX, p.x);
    maxX = math.max(maxX, p.x);
    minY = math.min(minY, p.y);
    maxY = math.max(maxY, p.y);
  }
  final span = math.max(maxX - minX, maxY - minY);
  final scale = span > 0 ? span : 1.0;
  final dx = last.x - first.x;
  final dy = last.y - first.y;
  return math.sqrt(dx * dx + dy * dy) <= eps * scale;
}

/// 由 x(t)/y(t) 两条等长采样列构建参数曲线点列/折线段。
PlotSeriesData buildParametricSeries({
  required List<double> xs,
  required List<double> ys,
  double? xMin,
  double? xMax,
  double? yMin,
  double? yMax,
}) {
  if (xs.isEmpty || ys.isEmpty) {
    throw const ToolInputException('采样结果为空');
  }
  final n = math.min(xs.length, ys.length);
  final points = <PlotPoint>[
    for (var i = 0; i < n; i++) PlotPoint(xs[i], ys[i]),
  ];
  var segments = splitPlotSegments(points);
  final hasRect =
      xMin != null || xMax != null || yMin != null || yMax != null;
  if (hasRect) {
    if (xMin == null || xMax == null || yMin == null || yMax == null) {
      throw const ToolInputException('裁剪范围必须同时给出上下界');
    }
    segments = clipPlotSegments(
      segments,
      xMin: xMin,
      xMax: xMax,
      yMin: yMin,
      yMax: yMax,
    );
  }
  return PlotSeriesData(
    count: n,
    points: points,
    segments: segments,
    breaks: _breakIndices(points),
    closed: isParametricClosed(points),
  );
}
