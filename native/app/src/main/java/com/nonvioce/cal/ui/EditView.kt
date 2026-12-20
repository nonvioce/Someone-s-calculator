package com.nonvioce.cal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.ExprDocCodec
import com.nonvioce.cal.parity.ExprLayout
import com.nonvioce.cal.parity.HitKind
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.MathLayoutResult
import com.nonvioce.cal.parity.NodeTag
import com.nonvioce.cal.parity.SlotRange
import com.nonvioce.cal.parity.applyHit

/**
 * 结构化表达式编辑视图（`lib/expr_editor.dart` 的 Android 版）。
 *
 *  · 模型：[ExprDoc]（槽路径 + 光标），与 Dart 版逐条对齐；
 *  · 排版：[ExprLayout]，纯 Kotlin、可单测；
 *  · 交互：点击命中槽/节点、拖动选区、光标闪烁、自动滚动到光标。
 *
 * 视图本身不持有键盘：CalculatorActivity 的键面直接调用这里的编辑动作。
 */
class EditView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    val doc = ExprDoc()

    var onChanged: (() -> Unit)? = null

    var mathColors: MathColors = MathPalette.eInk()
        set(value) {
            field = value
            invalidateLayout()
        }

    var fontSizePx: Float = 22f * resources.displayMetrics.scaledDensity
        set(value) {
            field = value
            invalidateLayout()
        }

    private val measurer = AndroidGlyphMeasurer()
    private var layoutResult: MathLayoutResult? = null
    private var contentOffsetX = 0f

    private var blinkOn = true
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var dragAnchor: NodeTag? = null
    private val touchSlop = resources.displayMetrics.density * 6f

    private val blinkRunnable = object : Runnable {
        override fun run() {
            blinkOn = !blinkOn
            layoutResult = null
            invalidate()
            postDelayed(this, BLINK_MS)
        }
    }

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ 外部动作

    val isEmpty: Boolean get() = doc.root.children.isEmpty()

    val symjaText: String
        get() {
            val text = doc.toSymja()
            return if (text == "Null") "" else text
        }

    val incompleteBoundsError: String? get() = doc.incompleteBoundsError

    fun saveState(): String = ExprDocCodec.encode(doc)

    fun restoreState(raw: String) {
        ExprDocCodec.decodeInto(doc, raw)
        restartBlink()
        invalidateLayout()
        updateContentDescription()
        onChanged?.invoke()
    }

    fun insertChar(ch: String, display: String? = null) {
        if (ch.length == 1 && display == null) doc.insertChar(ch) else doc.insert(Lit(ch, display))
        afterEdit()
    }

    /** E 键：科学计数法。 */
    fun insertScientific() {
        doc.insertScientificMarker()
        afterEdit()
    }

    fun insertLiteral(text: String, display: String? = null) {
        doc.insert(Lit(text, display))
        afterEdit()
    }

    fun backspace() {
        doc.backspace()
        afterEdit()
    }

    fun moveCursor(direction: Int) {
        doc.moveCursor(direction)
        afterEdit()
    }

    fun makeFraction() {
        doc.makeFraction()
        afterEdit()
    }

    fun makePower() {
        doc.makePower()
        afterEdit()
    }

    fun makeGroup() {
        doc.makeGroup()
        afterEdit()
    }

    fun makeBrace() {
        doc.makeBrace()
        afterEdit()
    }

    /** 矩阵键：插入 2×2 模板，光标停在第一个元素。 */
    fun makeMatrix2x2() {
        doc.makeMatrix2x2()
        afterEdit()
    }

    fun makeFunction(name: String, prefill: List<String> = emptyList()) {
        doc.makeFunction(name, prefill)
        afterEdit()
    }

    fun makeBigOp(kind: String, variable: String = "x", lower: String = "", upper: String = "") {
        doc.makeBigOp(kind, variable, lower, upper)
        afterEdit()
    }

    fun nextArgument(): Boolean {
        val handled = doc.nextArgument()
        if (handled) afterEdit()
        return handled
    }

    fun clearAll() {
        doc.clear()
        afterEdit()
    }

    // ------------------------------------------------------------------ 排版

    private fun buildLayout(): MathLayoutResult {
        val layout = ExprLayout(doc, measurer, fontSizePx, mathColors)
        layout.showCaret = blinkOn
        return layout.flatten(layout.layout())
    }

    private fun invalidateLayout() {
        layoutResult = null
        requestLayout()
        invalidate()
    }

    private fun afterEdit() {
        restartBlink()
        invalidateLayout()
        updateContentDescription()
        onChanged?.invoke()
        post { revealCaret() }
    }

    private fun updateContentDescription() {
        val text = com.nonvioce.cal.parity.displayMultiplication(symjaText)
        contentDescription = if (text.isEmpty()) {
            context.getString(com.nonvioce.cal.R.string.hint_input)
        } else {
            text
        }
    }

    private fun restartBlink() {
        blinkOn = true
        removeCallbacks(blinkRunnable)
        postDelayed(blinkRunnable, BLINK_MS)
    }

    private fun revealCaret() {
        val result = layoutResult ?: buildLayout().also { layoutResult = it }
        val caret = result.caret ?: return
        val rect = Rect(
            (contentOffsetX + caret.x).toInt(),
            (paddingTop + caret.y).toInt(),
            (contentOffsetX + caret.right).toInt(),
            (paddingTop + caret.bottom).toInt(),
        )
        requestRectangleOnScreen(rect, false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val result = buildLayout()
        layoutResult = result
        val contentWidth = (result.root.metrics.width + paddingLeft + paddingRight).toInt()
        val contentHeight = (result.root.metrics.height + paddingTop + paddingBottom).toInt()
        setMeasuredDimension(
            resolveSize(maxOf(contentWidth, suggestedMinimumWidth), widthMeasureSpec),
            resolveSize(maxOf(contentHeight, suggestedMinimumHeight), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val result = layoutResult ?: buildLayout().also { layoutResult = it }
        val availableWidth = width - paddingLeft - paddingRight
        contentOffsetX = if (result.root.metrics.width <= availableWidth) {
            (width - paddingRight - result.root.metrics.width)
        } else {
            paddingLeft.toFloat()
        }
        MathCanvasRenderer.draw(canvas, result.root, contentOffsetX, paddingTop.toFloat())
    }

    // ------------------------------------------------------------------ 触摸

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val result = layoutResult ?: buildLayout().also { layoutResult = it }
        val x = event.x - contentOffsetX
        val y = event.y - paddingTop

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus()
                downX = event.x
                downY = event.y
                dragging = false
                dragAnchor = null
                handleTap(result, x, y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val anchor = dragAnchor ?: return true
                if (!dragging) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx * dx + dy * dy < touchSlop * touchSlop) return true
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    doc.selectNodeAt(anchor.parent, anchor.index)
                }
                val hit = result.hitAt(x, y)
                val tag = hit?.tag as? NodeTag
                if (hit != null && hit.kind == HitKind.NODE && tag != null &&
                    tag.parent.sameSlotAs(anchor.parent)
                ) {
                    val from = minOf(anchor.index, tag.index)
                    val to = maxOf(anchor.index, tag.index) + 1
                    doc.selection = SlotRange(anchor.parent, from, to)
                    onChanged?.invoke()
                    invalidateLayout()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                dragAnchor = null
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragAnchor = null
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleTap(result: MathLayoutResult, x: Float, y: Float) {
        val hit = result.hitAt(x, y) ?: return
        dragAnchor = applyHit(doc, hit, x)
        restartBlink()
        invalidateLayout()
        onChanged?.invoke()
    }

    // ------------------------------------------------------------------ 生命周期

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartBlink()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blinkRunnable)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val BLINK_MS = 520L
    }
}
