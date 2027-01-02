package com.nonvioce.cal.complexplugin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * 复平面自绘视图（纯 Canvas，不依赖宿主已删的绘图类，也不跨模块引用 math-tools）。
 *
 * 画 Re/Im 轴、网格刻度、围道曲线与奇点标记；配色兼容宿主主题与 E-Ink 灰阶主题。
 */
class ComplexPlaneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var eInk: Boolean = false
    private var data: PlotOutcome? = null
    private val density = resources.displayMetrics.density
    private val theme: ComplexTheme by lazy { ComplexTheme(context, eInk) }

    private fun dp(v: Float): Float = v * density

    fun setPlot(plot: PlotOutcome) {
        data = plot
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val desiredH = dp(420f).toInt()
        val h = resolveSize(desiredH, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bg = if (eInk) Color.WHITE else attrColor(
            context,
            android.R.attr.colorBackground,
            0xFFFFFBFE.toInt(),
        )
        canvas.drawColor(bg)

        val pad = dp(30f)
        val availW = width - 2 * pad
        val availH = height - 2 * pad
        val size = minOf(availW, availH)
        if (size <= 0f) return
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val right = left + size
        val bottom = top + size

        val axisColor = theme.onSurface
        val gridColor = if (eInk) 0xFFC8C8C8.toInt() else theme.outline
        val labelColor = theme.onSurfaceVariant
        val contourColor = theme.primary
        val poleColor = if (eInk) Color.BLACK else 0xFFC62828.toInt()
        val zeroColor = if (eInk) Color.BLACK else 0xFF1565C0.toInt()

        val plot = data
        if (plot == null) {
            val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = labelColor
                textSize = dp(14f)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("点击「绘制围道与奇点」", width / 2f, height / 2f, hint)
            return
        }

        val b = plot.bounds
        val span = if (b.span > 0.0) b.span else 2.0
        fun sx(x: Double): Float = left + ((x - b.xMin) / span * size).toFloat()
        fun sy(y: Double): Float = bottom - ((y - b.yMin) / span * size).toFloat()

        // 背景与边框
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
        canvas.drawRect(left, top, right, bottom, borderPaint)

        // 网格与刻度
        val step = niceStep(span / 6.0)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            style = Paint.Style.STROKE
            strokeWidth = dp(0.7f)
        }
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = dp(10f)
        }
        val decimals = if (step >= 1.0) 0 else ceil(-log10(step)).toInt().coerceIn(0, 4)
        fun tickText(v: Double): String {
            val vv = if (abs(v) < step * 1e-6) 0.0 else v
            return String.format(Locale.US, "%.${decimals}f", vv)
        }
        val xi0 = ceil(b.xMin / step).toInt()
        val xi1 = floor(b.xMax / step).toInt()
        for (i in xi0..xi1) {
            val v = i * step
            val px = sx(v)
            canvas.drawLine(px, top, px, bottom, gridPaint)
            if (i != 0) {
                tickPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(tickText(v), px, bottom + dp(13f), tickPaint)
            }
        }
        val yi0 = ceil(b.yMin / step).toInt()
        val yi1 = floor(b.yMax / step).toInt()
        for (i in yi0..yi1) {
            val v = i * step
            val py = sy(v)
            canvas.drawLine(left, py, right, py, gridPaint)
            if (i != 0) {
                tickPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(tickText(v), left - dp(4f), py + dp(3.5f), tickPaint)
            }
        }

        // 坐标轴（Re / Im）
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            strokeWidth = dp(1.6f)
        }
        if (b.xMin <= 0.0 && b.xMax >= 0.0) {
            val x0 = sx(0.0)
            canvas.drawLine(x0, top, x0, bottom, axisPaint)
            tickPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("0", x0 - dp(6f), bottom + dp(13f), tickPaint)
        }
        if (b.yMin <= 0.0 && b.yMax >= 0.0) {
            val y0 = sy(0.0)
            canvas.drawLine(left, y0, right, y0, axisPaint)
        }
        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            textSize = dp(12f)
            isFakeBoldText = true
        }
        axisLabelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Re", right - dp(4f), bottom - dp(6f), axisLabelPaint)
        axisLabelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("Im", left + dp(4f), top + dp(14f), axisLabelPaint)

        // 围道
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        val pts = plot.contour.points
        if (pts.size >= 2) {
            val path = Path()
            path.moveTo(sx(pts[0].x), sy(pts[0].y))
            for (i in 1 until pts.size) {
                path.lineTo(sx(pts[i].x), sy(pts[i].y))
            }
            if (plot.contour.closed) path.close()
            val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = contourColor
                style = Paint.Style.STROKE
                strokeWidth = dp(2.4f)
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawPath(path, contourPaint)
            // 起点小方块，方向参考
            val startPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = contourColor
                style = Paint.Style.FILL
            }
            val sx0 = sx(pts[0].x)
            val sy0 = sy(pts[0].y)
            canvas.drawRect(sx0 - dp(3f), sy0 - dp(3f), sx0 + dp(3f), sy0 + dp(3f), startPaint)
        }
        canvas.restore()

        // 奇点标记
        val markerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2f)
        }
        val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val markerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = dp(10.5f)
        }
        for (s in plot.singularities) {
            val px = sx(s.re)
            val py = sy(s.im)
            val r = dp(5.5f)
            when {
                s.isZero -> {
                    markerFill.color = bg
                    canvas.drawCircle(px, py, r, markerFill)
                    markerStroke.color = zeroColor
                    canvas.drawCircle(px, py, r, markerStroke)
                }
                s.kind.contains("可去") -> {
                    markerStroke.color = poleColor
                    canvas.drawCircle(px, py, r, markerStroke)
                    markerFill.color = poleColor
                    canvas.drawCircle(px, py, dp(1.8f), markerFill)
                }
                s.kind.contains("本性") -> {
                    markerFill.color = poleColor
                    canvas.drawRect(px - r, py - r, px + r, py + r, markerFill)
                }
                else -> {
                    markerFill.color = poleColor
                    canvas.drawCircle(px, py, r, markerFill)
                    markerStroke.color = bg
                    markerStroke.strokeWidth = dp(1.2f)
                    canvas.drawLine(px - r * 0.45f, py, px + r * 0.45f, py, markerStroke)
                    canvas.drawLine(px, py - r * 0.45f, px, py + r * 0.45f, markerStroke)
                    markerStroke.strokeWidth = dp(2f)
                }
            }
            val label = "${s.point} ${shortKind(s)}"
            val textW = markerText.measureText(label)
            var tx = px + dp(7f)
            if (tx + textW > right - dp(2f)) tx = px - dp(7f) - textW
            tx = maxOf(left + dp(2f), tx)
            val ty = (py - dp(6f)).coerceIn(top + dp(12f), bottom - dp(2f))
            canvas.drawText(label, tx, ty, markerText)
        }

        // 图例
        val legendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = dp(10.5f)
        }
        canvas.drawText("● 极点   ○ 零点   ◌ 可去   ■ 本性", left + dp(6f), top + dp(14f), legendPaint)
    }

    private fun shortKind(s: SingularityInfo): String = when {
        s.isZero -> "零点"
        s.kind.contains("可去") -> "可去"
        s.kind.contains("本性") -> "本性"
        s.kind.contains("1 阶") -> "简单极点"
        else -> s.kind
    }

    private fun niceStep(raw: Double): Double {
        if (!raw.isFinite() || raw <= 0.0) return 1.0
        val exp = floor(log10(raw))
        val base = 10.0.pow(exp)
        val frac = raw / base
        val nice = when {
            frac <= 1.0 -> 1.0
            frac <= 2.0 -> 2.0
            frac <= 5.0 -> 5.0
            else -> 10.0
        }
        return nice * base
    }
}
