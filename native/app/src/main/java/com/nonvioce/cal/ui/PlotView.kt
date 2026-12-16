package com.nonvioce.cal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.nonvioce.cal.tools.PlotPoint
import com.nonvioce.cal.tools.plotMargins
import com.nonvioce.cal.tools.segmentsHaveFinitePoints
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** 一条曲线：折线段由 PlotCore 切好（NaN/±Inf 已经抬笔断开）。 */
data class PlotCurveData(
    val label: String,
    val colorIndex: Int,
    val segments: List<List<PlotPoint>>,
)

data class PlotSpec(
    val curves: List<PlotCurveData>,
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
    val equalAspect: Boolean = false,
)

data class PlotWindow(val x0: Double, val x1: Double, val y0: Double, val y1: Double)

/**
 * 由有限点自动定界（与 Flutter CurvePlot._recomputeBounds 同口径）：
 * 非等比例时纵轴上下留 5% 余量；等比例时两轴同跨度同中心（各边 5% 余量）。
 */
fun autoPlotWindow(
    segments: List<List<PlotPoint>>,
    equalAspect: Boolean,
): PlotWindow {
    var minX = 0.0
    var maxX = 0.0
    var minY = 0.0
    var maxY = 0.0
    var found = false
    for (seg in segments) {
        for (p in seg) {
            if (!p.isFinite) continue
            if (!found) {
                minX = p.x
                maxX = p.x
                minY = p.y
                maxY = p.y
                found = true
            } else {
                minX = min(minX, p.x)
                maxX = max(maxX, p.x)
                minY = min(minY, p.y)
                maxY = max(maxY, p.y)
            }
        }
    }
    if (!found) return PlotWindow(-1.0, 1.0, -1.0, 1.0)
    if (maxX - minX < 1e-12) {
        minX -= 1.0
        maxX += 1.0
    }
    if (maxY - minY < 1e-12) {
        minY -= 1.0
        maxY += 1.0
    }
    if (equalAspect) {
        var span = max(maxX - minX, maxY - minY)
        if (!span.isFinite() || span <= 0.0) span = 1.0
        val pad = span * 0.05
        val x0 = minX - pad
        val x1 = maxX + pad
        val y0 = minY - pad
        val y1 = maxY + pad
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        val half = max(x1 - x0, y1 - y0) / 2
        return PlotWindow(cx - half, cx + half, cy - half, cy + half)
    }
    val pad = (maxY - minY) * 0.05
    return PlotWindow(minX, maxX, minY - pad, maxY + pad)
}

/**
 * 批次 4：函数/参数方程曲线自绘视图。
 *
 * Canvas 直画坐标轴、网格、刻度、曲线，配色走 MD3 语义角色（E-Ink 下灰阶 +
 * 黑轴线），不引任何图表库。手势只做基础拖动平移；双指缩放留到后续批次。
 */
class PlotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var spec: PlotSpec? = null
    private var colors = ChartColors(
        series = listOf(Color.BLACK, Color.DKGRAY, Color.GRAY),
        grid = Color.LTGRAY,
        label = Color.DKGRAY,
        stroke = Color.BLACK,
        background = Color.WHITE,
        textOnSeries = listOf(Color.WHITE, Color.WHITE, Color.BLACK),
        eInk = true,
    )

    private var viewX0 = -1.0
    private var viewX1 = 1.0
    private var viewY0 = -1.0
    private var viewY1 = 1.0

    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val density = resources.displayMetrics.density
    private val textSize = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics,
    )

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusePath = Path()

    fun setPlot(spec: PlotSpec?, colors: ChartColors) {
        this.spec = spec
        this.colors = colors
        if (spec != null) {
            val xSpan = spec.xMax - spec.xMin
            val ySpan = spec.yMax - spec.yMin
            if (xSpan.isFinite() && xSpan > 0) {
                viewX0 = spec.xMin
                viewX1 = spec.xMax
            } else {
                viewX0 = -1.0
                viewX1 = 1.0
            }
            if (ySpan.isFinite() && ySpan > 0) {
                viewY0 = spec.yMin
                viewY1 = spec.yMax
            } else {
                viewY0 = -1.0
                viewY1 = 1.0
            }
            val hasFinite = spec.curves.any { segmentsHaveFinitePoints(it.segments) }
            if (!hasFinite) {
                contentDescription = "函数图像：没有可绘制的有限点"
            } else {
                contentDescription = "函数图像：${spec.curves.size} 条曲线，" +
                    "x ∈ [${fmtBound(spec.xMin)}, ${fmtBound(spec.xMax)}]，" +
                    "y ∈ [${fmtBound(spec.yMin)}, ${fmtBound(spec.yMax)}]"
            }
        } else {
            contentDescription = null
        }
        invalidate()
    }

    private fun plotRect(): RectF {
        val margins = plotMargins(width, height, textSize, density)
        var rect = RectF(margins.left, margins.top, margins.right, margins.bottom)
        if (spec?.equalAspect == true && rect.width() > 0 && rect.height() > 0) {
            val side = min(rect.width(), rect.height())
            rect = RectF(
                rect.centerX() - side / 2,
                rect.centerY() - side / 2,
                rect.centerX() + side / 2,
                rect.centerY() + side / 2,
            )
        }
        return rect
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = spec ?: return
        backgroundPaint.color = colors.background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        val hasFinite = s.curves.any { segmentsHaveFinitePoints(it.segments) }
        if (!hasFinite) {
            labelPaint.textSize = textSize
            labelPaint.color = colors.label
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("没有可绘制的有限点", width / 2f, height / 2f, labelPaint)
            return
        }
        val plot = plotRect()
        if (plot.width() <= 0 || plot.height() <= 0) return

        val x0 = viewX0
        val x1 = viewX1
        val y0 = viewY0
        val y1 = viewY1
        val spanX = x1 - x0
        val spanY = y1 - y0
        if (!spanX.isFinite() || spanX <= 0 || !spanY.isFinite() || spanY <= 0) return

        fun sx(x: Double): Float =
            plot.left + ((x - x0) / spanX * plot.width()).toFloat()

        fun sy(y: Double): Float =
            plot.bottom - ((y - y0) / spanY * plot.height()).toFloat()

        // 网格 + 刻度
        gridPaint.color = colors.grid
        labelPaint.textSize = textSize
        labelPaint.color = colors.label
        val xStep = niceStep(spanX)
        val yStep = niceStep(spanY)

        labelPaint.textAlign = Paint.Align.CENTER
        for (x in ticks(x0, x1, xStep)) {
            val px = sx(x)
            if (px < plot.left || px > plot.right) continue
            canvas.drawLine(px, plot.top, px, plot.bottom, gridPaint)
            canvas.drawText(fmt(x), px, plot.bottom + textSize + 4f * density, labelPaint)
        }

        labelPaint.textAlign = Paint.Align.RIGHT
        for (y in ticks(y0, y1, yStep)) {
            val py = sy(y)
            if (py < plot.top || py > plot.bottom) continue
            canvas.drawLine(plot.left, py, plot.right, py, gridPaint)
            canvas.drawText(fmt(y), plot.left - 4f * density, py - 2f * density, labelPaint)
        }

        // 坐标轴
        axisPaint.color = colors.stroke
        axisPaint.strokeWidth = (if (colors.eInk) 1.2f else 1f) * density
        if (y0 <= 0.0 && y1 >= 0.0) {
            val py = sy(0.0)
            if (py >= plot.top && py <= plot.bottom) {
                canvas.drawLine(plot.left, py, plot.right, py, axisPaint)
            }
        }
        if (x0 <= 0.0 && x1 >= 0.0) {
            val px = sx(0.0)
            if (px >= plot.left && px <= plot.right) {
                canvas.drawLine(px, plot.top, px, plot.bottom, axisPaint)
            }
        }

        // 曲线：每段独立 Path；再兜底切一次非有限点，确保抬笔断开。
        canvas.save()
        canvas.clipRect(plot)
        for (curve in s.curves) {
            curvePaint.color = colors.seriesAt(curve.colorIndex)
            curvePaint.strokeWidth = (if (colors.eInk) 2f else 1.8f) * density
            for (segment in curve.segments) {
                if (segment.isEmpty()) continue
                reusePath.rewind()
                var started = false
                for (p in segment) {
                    if (!p.isFinite) {
                        if (started) canvas.drawPath(reusePath, curvePaint)
                        reusePath.rewind()
                        started = false
                        continue
                    }
                    if (!started) {
                        reusePath.moveTo(sx(p.x), sy(p.y))
                        started = true
                    } else {
                        reusePath.lineTo(sx(p.x), sy(p.y))
                    }
                }
                if (started) canvas.drawPath(reusePath, curvePaint)
            }
        }
        canvas.restore()

        // 图例
        if (s.curves.size > 1) {
            labelPaint.textAlign = Paint.Align.LEFT
            var y = plot.top + 14f * density
            for ((index, curve) in s.curves.withIndex()) {
                curvePaint.color = colors.seriesAt(curve.colorIndex)
                canvas.drawLine(
                    plot.right - 104f * density, y - 3f * density,
                    plot.right - 90f * density, y - 3f * density,
                    curvePaint,
                )
                canvas.drawText(curve.label, plot.right - 86f * density, y, labelPaint)
                y += 14f * density
                if (index >= 5) break
            }
        }
    }

    // ------------------------------------------------------------------ 手势：拖动平移

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (spec == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // 双指缩放留给后续批次：这里只消费事件，不做缩放。
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // 抬起一根手指后重置基准点，避免下一帧按旧坐标跳变。
                val idx = event.actionIndex
                val newIdx = if (idx == 0) 1 else 0
                if (newIdx < event.pointerCount) {
                    lastTouchX = event.getX(newIdx)
                    lastTouchY = event.getY(newIdx)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1) {
                    val plot = plotRect()
                    if (plot.width() > 0 && plot.height() > 0) {
                        val dxPx = event.x - lastTouchX
                        val dyPx = event.y - lastTouchY
                        val shiftX = -(dxPx / plot.width()) * (viewX1 - viewX0)
                        val shiftY = (dyPx / plot.height()) * (viewY1 - viewY0)
                        if (shiftX.isFinite() && shiftY.isFinite()) {
                            viewX0 += shiftX
                            viewX1 += shiftX
                            viewY0 += shiftY
                            viewY1 += shiftY
                            invalidate()
                        }
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // ------------------------------------------------------------------ 刻度工具

    private fun niceStep(span: Double): Double {
        if (!span.isFinite() || span <= 0.0) return 1.0
        val raw = span / 6.0
        if (!raw.isFinite() || raw <= 0.0) return 1.0
        val lg = log10(raw)
        if (!lg.isFinite()) return 1.0
        val mag = 10.0.pow(floor(lg))
        if (!mag.isFinite() || mag <= 0.0) return 1.0
        for (m in doubleArrayOf(1.0, 2.0, 5.0, 10.0)) {
            if (raw <= m * mag) {
                val step = m * mag
                return if (step.isFinite() && step > 0.0) step else 1.0
            }
        }
        val step = 10.0 * mag
        return if (step.isFinite() && step > 0.0) step else 1.0
    }

    private fun ticks(lo: Double, hi: Double, step: Double): List<Double> {
        if (!lo.isFinite() || !hi.isFinite() || !step.isFinite() || step <= 0.0) {
            return emptyList()
        }
        val span = hi - lo
        if (!span.isFinite() || span <= 0.0) return emptyList()
        val first = ceil(lo / step) * step
        if (!first.isFinite()) return emptyList()
        val out = ArrayList<Double>()
        for (i in 0 until 64) {
            val v = first + i * step
            if (!v.isFinite() || v > hi) break
            out.add(v)
        }
        return out
    }

    private fun fmt(v: Double): String {
        if (v == 0.0) return "0"
        val a = abs(v)
        if (a >= 1e5 || a < 1e-3) return String.format(Locale.US, "%.1e", v)
        var s = String.format(Locale.US, "%.3f", v)
        if (s.contains('.')) {
            s = s.trimEnd('0').trimEnd('.')
        }
        return if (s == "-0") "0" else s
    }
}

private fun fmtBound(value: Double): String =
    String.format(Locale.US, "%.2f", value)
