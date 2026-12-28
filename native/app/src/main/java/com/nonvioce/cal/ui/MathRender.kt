package com.nonvioce.cal.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.nonvioce.cal.parity.GlyphMeasurer
import com.nonvioce.cal.parity.Ink
import com.nonvioce.cal.parity.MathBox
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.MathMetrics
import com.nonvioce.cal.parity.PathCmd
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 把纯排版树画到 Canvas 上。
 *
 * 排版层（parity/MathLayout.kt）只产出 [MathBox] + [Ink]；这里负责字形与笔画。
 * 文字度量必须和绘制用同一个 Paint 配置，否则上下标会错位。
 */
class AndroidGlyphMeasurer : GlyphMeasurer {

    private data class Key(
        val text: String,
        val size: Float,
        val italic: Boolean,
        val serif: Boolean,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cache = HashMap<Key, MathMetrics>()

    override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics {
        val key = Key(text, size, italic, serif)
        cache[key]?.let { return it }
        if (cache.size > 4096) cache.clear()

        paint.textSize = size
        paint.typeface = typeface(italic, serif)
        val width = paint.measureText(text)
        val fm = paint.fontMetrics
        var ascent = -fm.ascent
        var descent = fm.descent
        val total = ascent + descent
        // 与 Dart 版 height:1.0 对齐：把行压成一个 em，纵向堆叠才服帖。
        if (total > 0f) {
            val k = size / total
            ascent *= k
            descent *= k
        }
        val m = MathMetrics(width, ascent, descent)
        cache[key] = m
        return m
    }

    private fun typeface(italic: Boolean, serif: Boolean): Typeface {
        val family = if (serif) Typeface.SERIF else Typeface.SANS_SERIF
        val style = if (italic) Typeface.ITALIC else Typeface.NORMAL
        return Typeface.create(family, style)
    }
}

object MathCanvasRenderer {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val typefaces = HashMap<Pair<Boolean, Boolean>, Typeface>()

    private fun typeface(italic: Boolean, serif: Boolean): Typeface =
        typefaces.getOrPut(italic to serif) {
            Typeface.create(
                if (serif) Typeface.SERIF else Typeface.SANS_SERIF,
                if (italic) Typeface.ITALIC else Typeface.NORMAL,
            )
        }

    fun draw(canvas: Canvas, box: MathBox, x: Float, y: Float) {
        drawInk(canvas, box.ink, x, y)
        for (p in box.children) {
            draw(canvas, p.box, x + p.dx, y + p.dy)
        }
    }

    private fun drawInk(canvas: Canvas, ink: Ink?, x: Float, y: Float) {
        when (ink) {
            null -> Unit
            is Ink.Text -> {
                paint.reset()
                paint.isAntiAlias = true
                paint.color = ink.color
                paint.textSize = ink.size
                paint.textAlign = Paint.Align.LEFT
                paint.typeface = typeface(ink.italic, ink.serif)
                canvas.drawText(ink.text, x, y + ink.baseline, paint)
            }
            is Ink.FillRect -> {
                paint.reset()
                paint.isAntiAlias = true
                paint.style = Paint.Style.FILL
                paint.color = ink.color
                canvas.drawRect(x + ink.x, y + ink.y, x + ink.x + ink.w, y + ink.y + ink.h, paint)
            }
            is Ink.StrokeRect -> {
                paint.reset()
                paint.isAntiAlias = true
                paint.style = Paint.Style.STROKE
                paint.color = ink.color
                paint.strokeWidth = ink.strokeWidth
                if (ink.radius > 0f) {
                    canvas.drawRoundRect(
                        x + ink.x, y + ink.y, x + ink.x + ink.w, y + ink.y + ink.h,
                        ink.radius, ink.radius, paint,
                    )
                } else {
                    canvas.drawRect(x + ink.x, y + ink.y, x + ink.x + ink.w, y + ink.y + ink.h, paint)
                }
            }
            is Ink.StrokePath -> {
                paint.reset()
                paint.isAntiAlias = true
                paint.style = Paint.Style.STROKE
                paint.color = ink.color
                paint.strokeWidth = ink.strokeWidth
                paint.strokeCap = Paint.Cap.BUTT
                paint.strokeJoin = Paint.Join.MITER
                path.rewind()
                for (cmd in ink.commands) {
                    when (cmd) {
                        is PathCmd.Move -> path.moveTo(x + cmd.x, y + cmd.y)
                        is PathCmd.Line -> path.lineTo(x + cmd.x, y + cmd.y)
                        is PathCmd.Quad -> path.quadTo(
                            x + cmd.cx, y + cmd.cy,
                            x + cmd.x, y + cmd.y,
                        )
                    }
                }
                canvas.drawPath(path, paint)
            }
        }
    }
}

/** 颜色工具：E-Ink 灰阶与主题色的半透明叠色。 */
object MathPalette {

    fun blend(fg: Int, bg: Int, alpha: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val f = (fg shr shift) and 0xFF
            val b = (bg shr shift) and 0xFF
            return (f * a + b * (1f - a)).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun themed(onSurface: Int, primary: Int, outline: Int, surface: Int): MathColors =
        MathColors(
            onSurface = onSurface,
            primary = primary,
            outlineVariant = outline,
            selection = blend(primary, surface, 0.22f),
            focusedBackground = blend(primary, surface, 0.06f),
        )

    /**
     * 插件主题配色（批次 86）：文字/强调色/浅线条取自 [ThemePalette]，选中与聚焦底色按强调色
     * 在表面色上 13% / 5% 叠色（白底黑字时即 #DDDDDD / #F2F2F2）。
     */
    fun fromTheme(palette: ThemePalette): MathColors = MathColors(
        onSurface = palette.onSurface,
        primary = palette.primary,
        outlineVariant = palette.hint,
        selection = blend(palette.primary, palette.surface, 0.13f),
        focusedBackground = blend(palette.primary, palette.surface, 0.05f),
    )

    /** 未注入主题配色前（自绘视图默认值）的 MD3 baseline 兜底。 */
    fun baseline(): MathColors = themed(
        onSurface = 0xFF1D1B20.toInt(),
        primary = 0xFF6750A4.toInt(),
        outline = 0xFFCAC4D0.toInt(),
        surface = 0xFFFEF7FF.toInt(),
    )
}
