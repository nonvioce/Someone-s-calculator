package com.nonvioce.cal.complexplugin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

/**
 * 复平面自绘视图（纯 Canvas，不依赖宿主已删的绘图类，也不跨模块引用 math-tools）。
 *
 * 等比例 Re/Im 坐标、自适应网格刻度、围道曲线与奇点标记；支持按钮与双指缩放、单指拖动、点击选中。
 * 配色兼容宿主主题与 E-Ink 灰阶主题（深色背景自动使用高对比亮色标记）。
 */
class ComplexPlaneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var eInk: Boolean = false
    var onSingularitySelected: ((SingularityInfo?) -> Unit)? = null

    private var data: PlotOutcome? = null
    private var selected: SingularityInfo? = null
    private var viewCenterX = 0.0
    private var viewCenterY = 0.0
    private var viewSpan = 2.0

    private val density = resources.displayMetrics.density
    private val theme: ComplexTheme by lazy { ComplexTheme(context, eInk) }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var lastLeft = 0f
    private var lastTop = 0f
    private var lastSize = 0f
    private var lastBottom = 0f

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var multiTouch = false
    private var prevPinchDist = 0f

    private fun dp(v: Float): Float = v * density

    fun setPlot(plot: PlotOutcome) {
        data = plot
        selected = null
        resetViewportFrom(plot)
        invalidate()
    }

    private fun resetViewportFrom(plot: PlotOutcome) {
        val b = plot.bounds
        viewCenterX = (b.xMin + b.xMax) / 2.0
        viewCenterY = (b.yMin + b.yMax) / 2.0
        viewSpan = if (b.span.isFinite() && b.span > 0.0) b.span else 2.0
    }

    private fun sanitizeViewport() {
        val plot = data ?: return
        if (!viewCenterX.isFinite() || !viewCenterY.isFinite() ||
            !viewSpan.isFinite() || viewSpan <= 0.0 || viewSpan > 1e200
        ) {
            resetViewportFrom(plot)
        }
    }

    /** 按钮缩放（以视窗中心为焦点）。 */
    fun zoomBy(factor: Double) {
        if (data == null || !factor.isFinite() || factor <= 0.0) return
        if (lastSize > 0f) {
            zoomAtPixel(factor, lastLeft + lastSize / 2f, lastTop + lastSize / 2f)
        } else {
            viewSpan = (viewSpan / factor).coerceIn(1e-12, 1e200)
            sanitizeViewport()
            invalidate()
        }
    }

    fun resetView() {
        val plot = data ?: return
        val b = plot.bounds
        selected = null
        resetViewportFrom(plot)
        invalidate()
    }

    private fun zoomAtPixel(factor: Double, fx: Float, fy: Float) {
        if (lastSize <= 0f || !factor.isFinite() || factor <= 0.0) return
        val newSpan = (viewSpan / factor).coerceIn(1e-12, 1e200)
        if (newSpan == viewSpan) return
        val nx = ((fx - lastLeft) / lastSize - 0.5f).toDouble()
        val ny = (0.5f - (fy - lastTop) / lastSize).toDouble()
        val dataX = viewCenterX + nx * viewSpan
        val dataY = viewCenterY + ny * viewSpan
        viewSpan = newSpan
        viewCenterX = dataX - nx * viewSpan
        viewCenterY = dataY - ny * viewSpan
        sanitizeViewport()
        invalidate()
    }

    private fun panByPixels(dx: Double, dy: Double) {
        if (lastSize <= 0f) return
        viewCenterX -= dx / lastSize * viewSpan
        viewCenterY += dy / lastSize * viewSpan
        sanitizeViewport()
        invalidate()
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = (event.getX(0) - event.getX(1)).toDouble()
        val dy = (event.getY(0) - event.getY(1)).toDouble()
        return hypot(dx, dy).toFloat()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (data == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                moved = false
                multiTouch = false
                prevPinchDist = 0f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                moved = true
                prevPinchDist = pointerDistance(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val d = pointerDistance(event)
                    if (prevPinchDist > 0f && d > 0f && lastSize > 0f) {
                        val midX = (event.getX(0) + event.getX(1)) / 2f
                        val midY = (event.getY(0) + event.getY(1)) / 2f
                        zoomAtPixel((d / prevPinchDist).toDouble(), midX, midY)
                    }
                    prevPinchDist = d
                    multiTouch = true
                    moved = true
                } else if (!multiTouch) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                        moved = true
                    }
                    if (moved) panByPixels(dx.toDouble(), dy.toDouble())
                    lastX = event.x
                    lastY = event.y
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                prevPinchDist = 0f
                val idx = if (event.actionIndex == 0) 1 else 0
                if (idx < event.pointerCount) {
                    lastX = event.getX(idx)
                    lastY = event.getY(idx)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !multiTouch) {
                    selectNearest(event.x, event.y)
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                prevPinchDist = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun selectNearest(touchX: Float, touchY: Float) {
        val plot = data ?: return
        if (lastSize <= 0f) return
        var best: SingularityInfo? = null
        var bestDist = dp(22f).toDouble()
        val xMin = viewCenterX - viewSpan / 2.0
        val yMin = viewCenterY - viewSpan / 2.0
        for (s in plot.singularities) {
            val px = lastLeft + ((s.re - xMin) / viewSpan * lastSize).toFloat()
            val py = lastBottom - ((s.im - yMin) / viewSpan * lastSize).toFloat()
            val d = hypot((touchX - px).toDouble(), (touchY - py).toDouble())
            if (d <= bestDist) {
                bestDist = d
                best = s
            }
        }
        selected = best
        onSingularitySelected?.invoke(best)
        invalidate()
    }

    private fun luminance(color: Int): Double {
        val r = Color.red(color) / 255.0
        val g = Color.green(color) / 255.0
        val b = Color.blue(color) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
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
        lastLeft = left
        lastTop = top
        lastSize = size
        lastBottom = bottom

        val darkBg = !eInk && luminance(bg) < 0.45
        val axisColor = theme.onSurface
        val gridColor = if (eInk) 0xFFC8C8C8.toInt() else theme.outline
        val labelColor = theme.onSurfaceVariant
        val contourColor = theme.primary
        val poleColor = if (eInk) Color.BLACK else if (darkBg) 0xFFFF8A80.toInt() else 0xFFC62828.toInt()
        val zeroColor = if (eInk) Color.BLACK else if (darkBg) 0xFF82B1FF.toInt() else 0xFF1565C0.toInt()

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

        sanitizeViewport()
        val halfSpan = viewSpan / 2.0
        val viewMinX = viewCenterX - halfSpan
        val viewMaxX = viewCenterX + halfSpan
        val viewMinY = viewCenterY - halfSpan
        val viewMaxY = viewCenterY + halfSpan
        fun sx(x: Double): Float = left + ((x - viewMinX) / viewSpan * size).toFloat()
        fun sy(y: Double): Float = bottom - ((y - viewMinY) / viewSpan * size).toFloat()

        // 背景与边框
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
        canvas.drawRect(left, top, right, bottom, borderPaint)

        // 网格与刻度
        val step = niceStep(viewSpan / 6.0)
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
            return if (abs(vv) >= 1e5 || (vv != 0.0 && abs(vv) < 1e-3)) {
                String.format(Locale.US, "%.2e", vv)
            } else {
                String.format(Locale.US, "%.${decimals}f", vv)
            }
        }
        var kx = ceil(viewMinX / step)
        val kxEnd = floor(viewMaxX / step)
        var guardX = 0
        while (kx <= kxEnd && guardX < 40) {
            val v = kx * step
            val px = sx(v)
            canvas.drawLine(px, top, px, bottom, gridPaint)
            if (abs(v) > step * 1e-6) {
                tickPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(tickText(v), px, bottom + dp(13f), tickPaint)
            }
            kx += 1.0
            guardX++
        }
        var ky = ceil(viewMinY / step)
        val kyEnd = floor(viewMaxY / step)
        var guardY = 0
        while (ky <= kyEnd && guardY < 40) {
            val v = ky * step
            val py = sy(v)
            canvas.drawLine(left, py, right, py, gridPaint)
            if (abs(v) > step * 1e-6) {
                tickPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(tickText(v), left - dp(4f), py + dp(3.5f), tickPaint)
            }
            ky += 1.0
            guardY++
        }

        // 坐标轴（Re / Im）
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            strokeWidth = dp(1.6f)
        }
        if (viewMinX <= 0.0 && viewMaxX >= 0.0) {
            val x0 = sx(0.0)
            canvas.drawLine(x0, top, x0, bottom, axisPaint)
            tickPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("0", x0 - dp(6f), bottom + dp(13f), tickPaint)
        }
        if (viewMinY <= 0.0 && viewMaxY >= 0.0) {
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
            if (px < left - r || px > right + r || py < top - r || py > bottom + r) continue
            if (selected != null && selected == s) {
                val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = contourColor
                    style = Paint.Style.STROKE
                    strokeWidth = dp(2.2f)
                }
                canvas.drawCircle(px, py, r + dp(4f), selPaint)
            }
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
