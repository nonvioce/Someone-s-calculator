package com.nonvioce.cal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.nonvioce.cal.parity.MathBox
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.TexLayout
import com.nonvioce.cal.parity.TexParser

/**
 * 结果区视图：优先画 Symja 给的 TeX，解析失败退回纯文本。
 *
 * 硬约束（老板口径）：**不缩字号**。内容宽了就由外层 HorizontalScrollView 滚，
 * 高了就纵向滚；这里只负责按自然尺寸排版。
 */
class TexView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var mathColors: MathColors = MathPalette.baseline()
        set(value) {
            field = value
            rebuild()
        }

    var fontSizePx: Float = 22f * resources.displayMetrics.scaledDensity
        set(value) {
            field = value
            rebuild()
        }

    var errorTextColor: Int = 0xFFB00020.toInt()
        set(value) {
            field = value
            invalidate()
        }

    private val measurer = AndroidGlyphMeasurer()
    private val plainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
    }

    private var tex: String? = null
    private var plain = ""
    private var isError = false

    private var box: MathBox? = null
    private var contentWidth = 0f
    private var contentHeight = 0f
    private var plainAscent = 0f
    private var plainLines: List<String> = emptyList()
    private var plainLineHeight = 0f

    /** 当前是否成功用 TeX 排版（给测试/调试用）。 */
    val renderedAsMath: Boolean get() = box != null

    fun setResult(tex: String?, plainText: String, isError: Boolean) {
        this.tex = tex
        this.plain = plainText
        this.isError = isError
        contentDescription = plainText
        rebuild()
    }

    fun clearResult() {
        tex = null
        plain = ""
        isError = false
        contentDescription = null
        rebuild()
    }

    private fun rebuild() {
        val source = tex
        if (!isError && !source.isNullOrBlank()) {
            try {
                val seq = TexParser(source).parse()
                val layout = TexLayout(measurer, fontSizePx, mathColors)
                val b = layout.layout(seq)
                if (b.metrics.width > 0f || b.metrics.height > 0f) {
                    box = b
                    contentWidth = b.metrics.width
                    contentHeight = b.metrics.height
                    invalidate()
                    requestLayout()
                    return
                }
            } catch (t: Throwable) {
                // 矩阵/分段等不支持的 TeX：退回纯文本，绝不画一半。
            }
        }

        box = null
        plainPaint.textSize = fontSizePx
        val fm = plainPaint.fontMetrics
        plainAscent = -fm.ascent
        plainLineHeight = fm.descent - fm.ascent
        // 多解结果按行折开（Symja 解列表用 \n 分行）；逐行测量，避免整段当成一行画糊。
        plainLines = plain.split('\n')
        contentWidth = plainLines.maxOfOrNull { plainPaint.measureText(it) } ?: 0f
        contentHeight = plainLineHeight * plainLines.size
        invalidate()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (contentWidth + paddingLeft + paddingRight).toInt()
        val h = (contentHeight + paddingTop + paddingBottom).toInt()
        setMeasuredDimension(
            resolveSize(maxOf(w, suggestedMinimumWidth), widthMeasureSpec),
            resolveSize(maxOf(h, suggestedMinimumHeight), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (plain.isEmpty() && box == null) return

        val availableWidth = width - paddingLeft - paddingRight
        val x = if (contentWidth <= availableWidth) {
            (width - paddingRight - contentWidth)
        } else {
            paddingLeft.toFloat()
        }
        val y = if (contentHeight < height - paddingTop - paddingBottom) {
            (height - paddingBottom - contentHeight) / 2f
        } else {
            paddingTop.toFloat()
        }

        val b = box
        if (b != null) {
            MathCanvasRenderer.draw(canvas, b, x, y)
            return
        }

        plainPaint.color = if (isError) errorTextColor else mathColors.onSurface
        for ((i, line) in plainLines.withIndex()) {
            canvas.drawText(line, x, y + plainAscent + i * plainLineHeight, plainPaint)
        }
    }
}
