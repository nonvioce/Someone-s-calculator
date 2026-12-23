package com.nonvioce.cal.mathplugin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 批次 2 的统计图表自绘视图。
 *
 * 不引图表库：直方图 / 柱状图 / 折线 / 散点+直线 / 饼图 / 堆积条 / 雷达都由
 * Canvas 直接画。配色由调用方按 MD3 语义角色解析后传入（E-Ink 下是灰阶 +
 * 1dp 黑描边），本类不写死任何品牌色。
 */
data class ChartColors(
    val series: List<Int>,
    val grid: Int,
    val label: Int,
    val stroke: Int,
    val background: Int,
    val textOnSeries: List<Int>,
    val eInk: Boolean,
) {
    fun seriesAt(i: Int): Int = series[i % series.size]
    fun onSeriesAt(i: Int): Int = textOnSeries[i % textOnSeries.size]
}

enum class ChartKind { HISTOGRAM, BAR, LINE, SCATTER, PIE, STACKED, RADAR }

data class ChartSpec(
    val kind: ChartKind,
    val labels: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
    val edges: List<Double> = emptyList(),
    val heights: List<Double> = emptyList(),
    val points: List<Pair<Double, Double>> = emptyList(),
    val line: List<Pair<Double, Double>> = emptyList(),
    /** 堆积条：组1 A、组1 B、组2 A、组2 B（比例 0..1）。 */
    val proportions: List<Double> = emptyList(),
    /** 折线图是否用光滑曲线（对齐 Dart 统计图表的「光滑曲线」选项）。 */
    val curved: Boolean = false,
    /** 线性回归散点图是否显示回归直线（批次 25 可取消/恢复，默认显示，对齐 Dart 版始终显示）。 */
    val showRegressionLine: Boolean = true,
)

class ChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var spec: ChartSpec? = null
    private var colors = ChartColors(
        series = listOf(Color.BLACK, Color.DKGRAY, Color.GRAY),
        grid = Color.LTGRAY,
        label = Color.DKGRAY,
        stroke = Color.BLACK,
        background = Color.WHITE,
        textOnSeries = listOf(Color.WHITE, Color.WHITE, Color.BLACK),
        eInk = true,
    )

    private val density = resources.displayMetrics.density
    private val textSize = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics,
    )
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun setChart(spec: ChartSpec?, colors: ChartColors) {
        this.spec = spec
        this.colors = colors
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = spec
        if (s == null) {
            drawCenteredText(canvas, "无数据", width / 2f, height / 2f)
            return
        }
        when (s.kind) {
            ChartKind.HISTOGRAM -> drawHistogram(canvas, s)
            ChartKind.BAR -> drawBars(canvas, s)
            ChartKind.LINE -> drawLine(canvas, s)
            ChartKind.SCATTER -> drawScatter(canvas, s)
            ChartKind.PIE -> drawPie(canvas, s)
            ChartKind.STACKED -> drawStacked(canvas, s)
            ChartKind.RADAR -> drawRadar(canvas, s)
        }
    }

    // ------------------------------------------------------------------ 直方图

    private fun drawHistogram(canvas: Canvas, s: ChartSpec) {
        val plot = RectF(padLeft(), padTop(), width - padRight(), height - padBottom())
        if (plot.width() <= 0 || plot.height() <= 0) return
        val bins = min(s.heights.size, s.edges.size - 1)
        var maxH = 0.0
        for (v in s.heights) if (v > maxH) maxH = v
        if (bins <= 0 || maxH <= 0) {
            drawCenteredText(canvas, "无数据", plot.centerX(), plot.centerY())
            return
        }
        val maxY = maxH * 1.15
        val x0 = s.edges.first()
        val span = s.edges[bins] - x0
        fun sx(x: Double): Float =
            if (span > 0) plot.left + ((x - x0) / span * plot.width()).toFloat() else plot.left
        fun sy(y: Double): Float = plot.bottom - (y / maxY * plot.height()).toFloat()

        labelPaint.textSize = textSize
        labelPaint.color = colors.grid
        for (i in 0 until 4) {
            val value = maxY * i / 4
            val py = sy(value)
            canvas.drawLine(plot.left, py, plot.right, py, gridPaint())
            labelPaint.color = colors.label
            canvas.drawText(fmt(value), plot.left - 6 * density, py - 3 * density, labelPaint)
        }

        val fill = fillPaint.apply {
            color = colors.seriesAt(0)
            alpha = 0x46
        }
        val stroke = linePaint.apply {
            color = colors.stroke
            strokeWidth = if (colors.eInk) 1f * density else 0.8f * density
        }
        for (i in 0 until bins) {
            val rect = RectF(sx(s.edges[i]), sy(s.heights[i]), sx(s.edges[i + 1]), plot.bottom)
            canvas.drawRect(rect, fill)
            canvas.drawRect(rect, stroke)
        }

        val axis = linePaint.apply { color = colors.grid; strokeWidth = 1f * density }
        canvas.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, axis)
        val ticks = tickIndices(bins, 6)
        for (i in 0..bins) {
            val px = sx(s.edges[i])
            canvas.drawLine(px, plot.bottom, px, plot.bottom + 4 * density, axis)
            if (i !in ticks) continue
            val text = s.labels.getOrNull(i) ?: fmt(s.edges[i])
            drawLabel(canvas, text, px, plot.bottom + 7 * density)
        }
    }

    // ------------------------------------------------------------------ 柱状图

    private fun drawBars(canvas: Canvas, s: ChartSpec) {
        if (s.values.isEmpty()) {
            drawCenteredText(canvas, "无数据", width / 2f, height / 2f)
            return
        }
        val plot = RectF(padLeft(), padTop(), width - padRight(), height - padBottom())
        if (plot.width() <= 0 || plot.height() <= 0) return
        val minV = s.values.minOrNull() ?: 0.0
        val maxV = s.values.maxOrNull() ?: 0.0
        val minY = if (s.values.all { it >= 0 }) 0.0 else minV * 1.2
        val maxY = if (maxV <= 0) 1.0 else maxV * 1.2
        fun sy(y: Double): Float =
            plot.bottom - ((y - minY) / (maxY - minY)).toFloat() * plot.height()
        drawGrid(canvas, plot, minY, maxY, ::sy)

        val slot = plot.width() / s.values.size
        val barWidth = min(slot * 0.6f, 32 * density)
        val fill = fillPaint.apply { color = colors.seriesAt(0); alpha = 255 }
        val stroke = linePaint.apply {
            color = colors.stroke
            strokeWidth = if (colors.eInk) 1f * density else 0.8f * density
        }
        for (i in s.values.indices) {
            val cx = plot.left + slot * (i + 0.5f)
            val top = min(sy(s.values[i]), sy(if (minY > 0) minY else 0.0))
            val bottom = max(sy(s.values[i]), sy(if (minY > 0) minY else 0.0))
            val rect = RectF(cx - barWidth / 2, top, cx + barWidth / 2, bottom)
            canvas.drawRect(rect, fill)
            if (colors.eInk) canvas.drawRect(rect, stroke)
            s.labels.getOrNull(i)?.let { drawLabel(canvas, it, cx, plot.bottom + 7 * density) }
        }
        val axis = linePaint.apply { color = colors.grid; strokeWidth = 1f * density }
        canvas.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, axis)
    }

    // ------------------------------------------------------------------ 折线图

    private fun drawLine(canvas: Canvas, s: ChartSpec) {
        if (s.values.isEmpty()) {
            drawCenteredText(canvas, "无数据", width / 2f, height / 2f)
            return
        }
        val plot = RectF(padLeft(), padTop(), width - padRight(), height - padBottom())
        if (plot.width() <= 0 || plot.height() <= 0) return
        val minV = s.values.minOrNull() ?: 0.0
        val maxV = s.values.maxOrNull() ?: 0.0
        val minY = if (s.values.all { it >= 0 }) 0.0 else minV * 1.2
        val maxY = if (maxV <= 0) 1.0 else maxV * 1.2
        fun sy(y: Double): Float =
            plot.bottom - ((y - minY) / (maxY - minY)).toFloat() * plot.height()
        drawGrid(canvas, plot, minY, maxY, ::sy)

        val n = s.values.size
        fun sx(i: Int): Float =
            if (n <= 1) plot.centerX() else plot.left + plot.width() * i / (n - 1)
        val path = Path()
        path.moveTo(sx(0), sy(s.values[0]))
        if (s.curved && n >= 2) {
            // 批次 25：单调三次 Hermite（PCHIP）平滑，段内单调、不过冲，经过每个数据点。
            val xs = DoubleArray(n) { sx(it).toDouble() }
            val ys = DoubleArray(n) { sy(s.values[it]).toDouble() }
            for (seg in MonotoneCubic.segments(xs, ys)) {
                path.cubicTo(
                    seg.c1x.toFloat(), seg.c1y.toFloat(),
                    seg.c2x.toFloat(), seg.c2y.toFloat(),
                    seg.x1.toFloat(), seg.y1.toFloat(),
                )
            }
        } else {
            for (i in 0 until n - 1) {
                path.lineTo(sx(i + 1), sy(s.values[i + 1]))
            }
        }
        val line = linePaint.apply {
            color = colors.seriesAt(0)
            strokeWidth = 2.5f * density
        }
        canvas.drawPath(path, line)
        val dot = fillPaint.apply { color = colors.seriesAt(0); alpha = 255 }
        for (i in 0 until n) {
            canvas.drawCircle(sx(i), sy(s.values[i]), 4 * density, dot)
            s.labels.getOrNull(i)?.let { drawLabel(canvas, it, sx(i), plot.bottom + 7 * density) }
        }
        val axis = linePaint.apply { color = colors.grid; strokeWidth = 1f * density }
        canvas.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, axis)
    }

    // ------------------------------------------------------------------ 散点 + 直线

    private fun drawScatter(canvas: Canvas, s: ChartSpec) {
        if (s.points.isEmpty() && s.line.isEmpty()) {
            drawCenteredText(canvas, "没有可绘制的数据", width / 2f, height / 2f)
            return
        }
        val plot = RectF(padLeft(), padTop(), width - padRight(), height - padBottom())
        if (plot.width() <= 0 || plot.height() <= 0) return
        val all = s.points + s.line
        val minX = all.minOf { it.first } - 1
        val maxX = all.maxOf { it.first } + 1
        val minY = all.minOf { it.second } - 1
        val maxY = all.maxOf { it.second } + 1
        fun sx(x: Double): Float =
            plot.left + ((x - minX) / (maxX - minX)).toFloat() * plot.width()
        fun sy(y: Double): Float =
            plot.bottom - ((y - minY) / (maxY - minY)).toFloat() * plot.height()

        for (i in 0 until 4) {
            val py = plot.top + plot.height() * i / 3f
            canvas.drawLine(plot.left, py, plot.right, py, gridPaint())
        }
        val axis = linePaint.apply { color = colors.grid; strokeWidth = 1f * density }
        canvas.drawRect(plot, axis)

        // 批次 25：散点图坐标轴刻度线 + 数字标签（x/y 轴），只作用于 SCATTER，不碰其它图。
        labelPaint.textSize = textSize
        val tickLen = 4 * density
        for (i in 0..4) {
            val value = maxY - (maxY - minY) * i / 4
            val py = sy(value)
            canvas.drawLine(plot.left - tickLen, py, plot.left, py, axis)
            if (i in 1..3) {
                canvas.drawLine(plot.left, py, plot.right, py, gridPaint())
            }
            labelPaint.apply { color = colors.label; textAlign = Paint.Align.RIGHT }
            canvas.drawText(
                fmt(value),
                plot.left - tickLen - 3 * density,
                py + textSize / 3,
                labelPaint,
            )
        }
        for (i in 0..4) {
            val value = minX + (maxX - minX) * i / 4
            val px = sx(value)
            canvas.drawLine(px, plot.bottom, px, plot.bottom + tickLen, axis)
            if (i in 1..3) {
                canvas.drawLine(px, plot.top, px, plot.bottom, gridPaint())
            }
            labelPaint.apply { color = colors.label; textAlign = Paint.Align.CENTER }
            canvas.drawText(valueLabel(value), px, plot.bottom + tickLen + textSize, labelPaint)
        }
        labelPaint.textAlign = Paint.Align.CENTER

        if (s.showRegressionLine && s.line.size >= 2) {
            linePaint.apply { color = colors.seriesAt(1); strokeWidth = 2f * density }
            canvas.drawLine(
                sx(s.line[0].first), sy(s.line[0].second),
                sx(s.line[1].first), sy(s.line[1].second),
                linePaint,
            )
        }
        val dot = fillPaint.apply { color = colors.seriesAt(0); alpha = 255 }
        val ring = linePaint.apply { color = colors.seriesAt(0); strokeWidth = 1.5f * density }
        for ((x, y) in s.points) {
            canvas.drawCircle(sx(x), sy(y), 4 * density, dot)
            canvas.drawCircle(sx(x), sy(y), 4 * density, ring)
        }
    }

    // ------------------------------------------------------------------ 饼图

    private fun drawPie(canvas: Canvas, s: ChartSpec) {
        if (s.values.isEmpty() || s.values.sum() == 0.0) {
            drawCenteredText(canvas, "无数据", width / 2f, height / 2f)
            return
        }
        val total = s.values.sum()
        val radius = min(width, height) * 0.36f
        val cx = width / 2f
        val cy = height / 2f
        val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        var start = -90f
        val stroke = linePaint.apply {
            color = colors.stroke
            strokeWidth = if (colors.eInk) 1f * density else 0f
        }
        for (i in s.values.indices) {
            val sweep = (s.values[i] / total * 360).toFloat()
            fillPaint.apply {
                color = colors.seriesAt(i)
                alpha = 255
            }
            canvas.drawArc(rect, start, sweep, true, fillPaint)
            if (colors.eInk) canvas.drawArc(rect, start, sweep, true, stroke)
            val mid = Math.toRadians((start + sweep / 2).toDouble())
            val tx = cx + cos(mid).toFloat() * radius * 0.62f
            val ty = cy + sin(mid).toFloat() * radius * 0.62f
            if (sweep >= 18f) {
                val pct = s.values[i] / total * 100
                labelPaint.apply {
                    color = colors.onSeriesAt(i)
                    textSize = this@ChartView.textSize
                }
                canvas.drawText(String.format(java.util.Locale.ROOT, "%.1f%%", pct), tx, ty + textSize / 3, labelPaint)
            }
            start += sweep
        }
        labelPaint.apply { color = colors.label; textSize = this@ChartView.textSize }
        for (i in s.values.indices) {
            val label = s.labels.getOrNull(i) ?: continue
            val y = padTop() + (i + 1) * (textSize + 4 * density)
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("■ $label", 8 * density, y, labelPaint)
            labelPaint.textAlign = Paint.Align.CENTER
        }
    }

    // ------------------------------------------------------------------ 堆积条（卡方）

    private fun drawStacked(canvas: Canvas, s: ChartSpec) {
        val p = s.proportions
        if (p.size < 4) {
            drawCenteredText(canvas, "无数据", width / 2f, height / 2f)
            return
        }
        val plot = RectF(padLeft(), padTop(), width - padRight(), height - padBottom())
        fun sy(v: Double): Float = plot.bottom - v.toFloat() * plot.height()
        labelPaint.textSize = textSize
        for (i in 0..2) {
            val v = i / 2.0
            val py = sy(v)
            canvas.drawLine(plot.left, py, plot.right, py, gridPaint())
            labelPaint.color = colors.label
            canvas.drawText("${i * 50}%", plot.left - 6 * density, py + textSize / 3, labelPaint)
        }
        val barWidth = min(plot.width() * 0.22f, 40 * density)
        fun bar(cx: Float, a: Double, b: Double) {
            val r1 = RectF(cx - barWidth / 2, sy(a), cx + barWidth / 2, plot.bottom)
            val r2 = RectF(cx - barWidth / 2, sy(a + b), cx + barWidth / 2, sy(a))
            fillPaint.apply { color = colors.seriesAt(0); alpha = 255 }
            canvas.drawRect(r1, fillPaint)
            fillPaint.apply { color = colors.seriesAt(1); alpha = 255 }
            canvas.drawRect(r2, fillPaint)
            if (colors.eInk) {
                linePaint.apply { color = colors.stroke; strokeWidth = 1f * density }
                canvas.drawRect(r1, linePaint)
                canvas.drawRect(r2, linePaint)
            }
        }
        val cx1 = plot.left + plot.width() * 0.3f
        val cx2 = plot.left + plot.width() * 0.7f
        bar(cx1, p[0], p[1])
        bar(cx2, p[2], p[3])
        drawLabel(canvas, "组1", cx1, plot.bottom + 7 * density)
        drawLabel(canvas, "组2", cx2, plot.bottom + 7 * density)
    }

    // ------------------------------------------------------------------ 雷达图

    private fun drawRadar(canvas: Canvas, s: ChartSpec) {
        if (s.values.size < 3) {
            drawCenteredText(
                canvas,
                "雷达图需要至少 3 个数据点",
                width / 2f,
                height / 2f - 9 * density,
            )
            drawCenteredText(
                canvas,
                "请添加更多数据",
                width / 2f,
                height / 2f + 9 * density,
            )
            return
        }
        val n = s.values.size
        val cx = width / 2f
        val cy = height / 2f + 6 * density
        val radius = min(width, height) * 0.32f
        val maxV = max(1e-12, s.values.maxOrNull() ?: 0.0)
        val grid = linePaint.apply {
            color = if (colors.eInk) colors.stroke else colors.grid
            strokeWidth = 1f * density
        }
        for (level in 1..5) {
            val r = radius * level / 5f
            val path = Path()
            for (i in 0 until n) {
                val a = -Math.PI / 2 + 2 * Math.PI * i / n
                val px = cx + cos(a).toFloat() * r
                val py = cy + sin(a).toFloat() * r
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            canvas.drawPath(path, grid)
        }
        for (i in 0 until n) {
            val a = -Math.PI / 2 + 2 * Math.PI * i / n
            val px = cx + cos(a).toFloat() * radius
            val py = cy + sin(a).toFloat() * radius
            canvas.drawLine(cx, cy, px, py, grid)
        }
        val data = Path()
        for (i in 0 until n) {
            val a = -Math.PI / 2 + 2 * Math.PI * i / n
            val r = radius * (s.values[i] / maxV).toFloat()
            val px = cx + cos(a).toFloat() * r
            val py = cy + sin(a).toFloat() * r
            if (i == 0) data.moveTo(px, py) else data.lineTo(px, py)
        }
        data.close()
        fillPaint.apply { color = colors.seriesAt(0); alpha = 0x4D }
        canvas.drawPath(data, fillPaint)
        linePaint.apply { color = colors.seriesAt(0); strokeWidth = 2f * density }
        canvas.drawPath(data, linePaint)
        labelPaint.apply { color = colors.label; textSize = this@ChartView.textSize }
        for (i in 0 until n) {
            val a = -Math.PI / 2 + 2 * Math.PI * i / n
            val px = cx + cos(a).toFloat() * (radius + 14 * density)
            val py = cy + sin(a).toFloat() * (radius + 14 * density)
            s.labels.getOrNull(i)?.let {
                labelPaint.textAlign = when {
                    cos(a) > 0.3 -> Paint.Align.LEFT
                    cos(a) < -0.3 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                canvas.drawText(it, px, py, labelPaint)
                labelPaint.textAlign = Paint.Align.CENTER
            }
        }
    }

    // ------------------------------------------------------------------ 公共

    private fun drawGrid(canvas: Canvas, plot: RectF, minY: Double, maxY: Double, sy: (Double) -> Float) {
        labelPaint.textSize = textSize
        for (i in 0..4) {
            val value = minY + (maxY - minY) * i / 4
            val py = sy(value)
            canvas.drawLine(plot.left, py, plot.right, py, gridPaint())
            labelPaint.color = colors.label
            canvas.drawText(fmt(value), plot.left - 6 * density, py + textSize / 3, labelPaint)
        }
    }

    private val reusableGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 0.6f * density
        style = Paint.Style.STROKE
    }

    private fun gridPaint(): Paint = reusableGridPaint.apply { color = colors.grid }

    private fun drawLabel(canvas: Canvas, text: String, cx: Float, top: Float) {
        labelPaint.textSize = textSize
        labelPaint.color = colors.label
        labelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(text.take(10), cx, top + textSize, labelPaint)
    }

    private fun drawCenteredText(canvas: Canvas, text: String, cx: Float, cy: Float) {
        labelPaint.apply {
            color = colors.label
            textSize = this@ChartView.textSize * 1.2f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(text, cx, cy, labelPaint)
        labelPaint.textSize = textSize
    }

    private fun padLeft(): Float = 46 * density
    private fun padRight(): Float = 14 * density
    private fun padTop(): Float = 12 * density
    private fun padBottom(): Float = 34 * density

    private fun fmt(v: Double): String {
        if (v == 0.0) return "0"
        val s = String.format(java.util.Locale.ROOT, "%.2f", v)
        return s.trimEnd('0').trimEnd('.')
    }

    /** 坐标轴刻度标签：大数/小数都保持可读，整数不带冗余小数。 */
    private fun valueLabel(v: Double): String {
        if (v == 0.0) return "0"
        val abs = kotlin.math.abs(v)
        if (abs >= 1000 || abs < 0.01) {
            return String.format(java.util.Locale.ROOT, "%.2g", v)
        }
        val s = String.format(java.util.Locale.ROOT, "%.2f", v)
        return s.trimEnd('0').trimEnd('.')
    }

    private fun tickIndices(binCount: Int, maxTicks: Int): Set<Int> {
        if (binCount <= 0) return emptySet()
        val count = max(2, maxTicks)
        if (binCount + 1 <= count) return (0..binCount).toSet()
        return (0 until count).map { k ->
            Math.round(k.toDouble() * binCount / (count - 1)).toInt()
        }.toSet()
    }
}
