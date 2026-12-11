import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../theme/md3_tokens.dart';

/// 直方图用自绘，而不是 fl_chart 的 BarChart：
/// BarChart 是**类目轴**，横坐标只能取 0、1、2…，柱宽写死（原来是 16 像素），
/// `[0, 1)` 这种区间会被当成一个类目居中摆放，柱子之间必然留缝 ——
/// 做不出连续数值轴、贴边柱、柱宽等于组距像素宽这三件事。
/// 这里沿用 curve_plot.dart 里 CustomPainter 的坐标映射/网格/刻度画法，
/// 但只画统计直方图（不碰 curve_plot.dart）。

/// 需要标注文字的分组边界下标。
///
/// 抽成纯函数是为了能直接测 —— 标签会不会挤成一团靠截图看不出来。
/// 契约：binCount <= 0 时返回空列表（没有组就没有边界可标）；否则结果
/// 含首尾、严格递增、最多 maxTicks 个（maxTicks < 2 按 2 算）。
List<int> histogramTickIndices(int binCount, {int maxTicks = 6}) {
  if (binCount <= 0) return const <int>[];
  final count = maxTicks < 2 ? 2 : maxTicks;
  if (binCount + 1 <= count) {
    return [for (var i = 0; i <= binCount; i++) i];
  }
  return [
    for (var k = 0; k < count; k++) (k * binCount / (count - 1)).round(),
  ];
}

/// 连续数值轴上的直方图。edges 长度 = 组数 + 1，heights 长度 = 组数；
/// heights[i] 是频率密度 f/d（柱面积 = 该组频率，全部柱面积之和 = 1）。
///
/// 无状态、无手势：图只随数据变化，缩放平移对这个小图没有意义。
class HistogramChart extends StatelessWidget {
  const HistogramChart({
    super.key,
    required this.edges,
    required this.heights,
    this.height = 400,
    this.edgeLabels,
  });

  final List<double> edges;
  final List<double> heights;
  final double height;

  /// 与 edges 等长的精确值字符串（如 "0"、"1/2"）；缺省时显示数值。
  final List<String>? edgeLabels;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final palette = Md3ChartPalette.of(context);
    final fill = palette.colorAt(0);
    final available = math.min(heights.length, edges.length - 1);
    return SizedBox(
      height: height,
      child: LayoutBuilder(
        builder: (_, __) => CustomPaint(
          painter: _HistogramPainter(
            edges: edges,
            heights: heights,
            bins: available < 0 ? 0 : available,
            edgeLabels: edgeLabels,
            tickIndices: histogramTickIndices(heights.length),
            fill: fill.withValues(alpha: 0.28),
            // E-Ink 的调色板带 1px 黑描边；普通模式沿用填充色描边。
            stroke: palette.border.style == BorderStyle.none
                ? fill
                : palette.border.color,
            grid: colors.outlineVariant,
            label: colors.onSurfaceVariant,
          ),
          child: const SizedBox.expand(),
        ),
      ),
    );
  }
}

class _HistogramPainter extends CustomPainter {
  const _HistogramPainter({
    required this.edges,
    required this.heights,
    required this.bins,
    required this.edgeLabels,
    required this.tickIndices,
    required this.fill,
    required this.stroke,
    required this.grid,
    required this.label,
  });

  final List<double> edges;
  final List<double> heights;
  final int bins;
  final List<String>? edgeLabels;
  final List<int> tickIndices;
  final Color fill;
  final Color stroke;
  final Color grid;
  final Color label;

  static const _padLeft = 44.0;
  static const _padRight = 12.0;
  static const _padTop = 8.0;
  static const _padBottom = 34.0;

  @override
  void paint(Canvas canvas, Size size) {
    final plot = Rect.fromLTRB(
      _padLeft,
      _padTop,
      size.width - _padRight,
      size.height - _padBottom,
    );
    if (plot.width <= 0 || plot.height <= 0) return;

    var maxH = 0.0;
    for (final v in heights) {
      if (v > maxH) maxH = v;
    }
    if (bins <= 0 || maxH <= 0) {
      _centerTop(
        canvas,
        '无数据',
        plot.center.dx,
        plot.center.dy - 8,
        label,
        Md3TypeScale.bodyMedium.fontSize!,
        size.width,
      );
      return;
    }

    final maxY = maxH * 1.15;
    final x0 = edges.first;
    final span = edges[bins] - x0;
    double sx(double x) => span > 0
        ? plot.left + (x - x0) / span * plot.width
        : plot.left;
    double sy(double y) => plot.bottom - y / maxY * plot.height;

    // 纵轴从 0 起，4 条虚线网格；左侧数值保留两位小数再去掉多余的 0。
    final gridPaint = Paint()
      ..color = grid
      ..strokeWidth = 0.6;
    for (var i = 0; i < 4; i++) {
      final value = maxY * i / 4;
      final py = sy(value);
      _dash(canvas, Offset(plot.left, py), Offset(plot.right, py), gridPaint);
      final text = _fmt(value);
      _text(
        canvas,
        text,
        Offset(
          plot.left -
              6 -
              _painter(
                text,
                label,
                Md3TypeScale.labelSmall.fontSize!,
              ).width,
          py - 6,
        ),
        label,
        Md3TypeScale.labelSmall.fontSize!,
      );
    }

    // 相邻柱共享边界像素：柱宽就是组距在屏幕上的宽度，中间不留缝。
    for (var i = 0; i < bins; i++) {
      final rect = Rect.fromLTRB(
        sx(edges[i]),
        sy(heights[i]),
        sx(edges[i + 1]),
        plot.bottom,
      );
      canvas.drawRect(rect, Paint()..color = fill);
      canvas.drawRect(
        rect,
        Paint()
          ..color = stroke
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1,
      );
    }

    final axis = Paint()
      ..color = grid
      ..strokeWidth = 1;
    canvas.drawLine(
      Offset(plot.left, plot.bottom),
      Offset(plot.right, plot.bottom),
      axis,
    );
    for (var i = 0; i <= bins; i++) {
      final px = sx(edges[i]);
      // 刻度线落在每个分组边界上；文字只标抽稀后选中的下标。
      canvas.drawLine(
        Offset(px, plot.bottom),
        Offset(px, plot.bottom + 4),
        axis,
      );
      if (!tickIndices.contains(i)) continue;
      final labels = edgeLabels;
      final text =
          (labels != null && i < labels.length) ? labels[i] : _fmt(edges[i]);
      _centerTop(
        canvas,
        text,
        px,
        plot.bottom + 7,
        label,
        Md3TypeScale.labelSmall.fontSize!,
        size.width,
      );
    }
  }

  void _dash(Canvas canvas, Offset a, Offset b, Paint paint) {
    const dash = 4.0, gap = 3.0;
    final length = (b - a).distance;
    if (length <= 0) return;
    final dx = (b.dx - a.dx) / length;
    final dy = (b.dy - a.dy) / length;
    for (var d = 0.0; d < length; d += dash + gap) {
      final end = math.min(d + dash, length);
      canvas.drawLine(
        a + Offset(dx * d, dy * d),
        a + Offset(dx * end, dy * end),
        paint,
      );
    }
  }

  TextPainter _painter(String s, Color color, double size) => TextPainter(
        text: TextSpan(
          text: s,
          style: TextStyle(color: color, fontSize: size),
        ),
        textDirection: TextDirection.ltr,
      )..layout();

  void _text(Canvas canvas, String s, Offset at, Color color, double size) {
    _painter(s, color, size).paint(canvas, at);
  }

  /// 水平居中、必要时贴边，避免窄屏上首尾刻度文字被裁掉。
  void _centerTop(
    Canvas canvas,
    String s,
    double cx,
    double top,
    Color color,
    double size,
    double maxWidth,
  ) {
    final tp = _painter(s, color, size);
    final left = math.max(
      0.0,
      math.min(cx - tp.width / 2, maxWidth - tp.width),
    );
    tp.paint(canvas, Offset(left, top));
  }

  static String _fmt(double v) =>
      v.toStringAsFixed(2).replaceFirst(RegExp(r'\.?0+$'), '');

  @override
  bool shouldRepaint(covariant _HistogramPainter old) =>
      old.edges != edges ||
      old.heights != heights ||
      old.bins != bins ||
      old.edgeLabels != edgeLabels ||
      old.tickIndices != tickIndices ||
      old.fill != fill ||
      old.stroke != stroke ||
      old.grid != grid ||
      old.label != label;
}
