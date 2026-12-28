package com.nonvioce.cal.keypad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.R
import com.nonvioce.cal.plugin.ThemePalette
import kotlin.math.roundToInt

/**
 * 自绘键面（批次 10：仿照 qalculate-android 的键位设计，自写 View 实现）。
 *
 *  · 每页由若干 [KeypadSection] 纵向堆叠；每个 section 一个 rows×cols 网格；
 *  · 列宽按可用宽度均分，行高按可用高度均分（批次 11b：不再用固定比例）；
 *  · 跨列/跨行键按 span 占多格；键帽 6dp 圆角、间距 3dp；
 *  · 分页标签条仿 TabPanel/Switch：未展开时显示当前页胶囊，点击展开整行分页，选中后收起；
 *  · 选择键（变量/前缀/单位/复数）长按弹候选列表；普通键支持参考的长按第二功能；
 *  · 配色按 MD3 语义角色：NUMBER→surfaceContainerHigh、OPERATOR→surfaceContainerHighest、
 *    SYSTEM→secondaryContainer（新角色不存在时回落到稳定的 MD3 颜色）；
 *  · 插件主题（如 E-Ink）：白底黑字 + palette.outlineWidthDp 描边，按下态用前景色 12% state layer。
 */
class KeypadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private data class KeyHit(val rect: RectF, val key: CalcKey)
    private data class TabHit(val rect: RectF, val index: Int)

    private var pages: List<KeypadPage> = emptyList()
    private var state: KeypadState? = null
    private var palette: ThemePalette? = null
    private var onKey: (CalcKey) -> Unit = {}

    private var tabsExpanded = false
    private var layoutWidth = -1
    private val keyHits = mutableListOf<KeyHit>()
    private val tabHits = mutableListOf<TabHit>()

    /** 选择键当前选中的候选下标，按 key.id 记忆。 */
    private val selectedChoices = mutableMapOf<String, Int>()

    private var activeHit: KeyHit? = null
    private var activeKey: CalcKey? = null
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downTabIndex: Int? = null
    private var longPressFired = false
    private var pendingLongKey: CalcKey? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    // 批次 30：主题色/Typeface 缓存，避免 onDraw 每帧 getIdentifier + Typeface.create 分配。
    private val attrIdCache = HashMap<String, Int>()
    private val attrColorCache = HashMap<String, Int>()
    private val keyColorCache = HashMap<KeyRole, Pair<Int, Int>>()

    private val longPressRunnable = Runnable {
        val key = pendingLongKey ?: return@Runnable
        longPressFired = true
        when {
            // 选择键（变量键）长按循环到下一个候选：x → y → z → x。
            key.choices.isNotEmpty() -> {
                val current = selectedChoices[key.id] ?: 0
                val next = CalcKeypad.nextCycleIndex(current, key.choices.size)
                selectedChoices[key.id] = next
                dispatchChoice(key, key.choices[next])
            }
            key.longPress != null -> {
                key.longPress?.let { dispatchChoice(key, it) }
            }
        }
        pendingLongKey = null
        invalidate()
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.keypad_content_description)
    }

    // ------------------------------------------------------------------ 无障碍虚拟节点

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.view.ViewGroup"
        for (i in keyHits.indices) {
            info.addChild(this, i + 1)
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = accessibilityProvider

    private val accessibilityProvider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID) {
                val info = AccessibilityNodeInfo.obtain(this@KeypadView)
                onInitializeAccessibilityNodeInfo(info)
                info.setSource(this@KeypadView)
                return info
            }
            val hit = keyHits.getOrNull(virtualViewId - 1) ?: return null
            val key = hit.key
            val selectedChoice = key.choices.getOrNull(selectedChoices[key.id] ?: 0)
            val label = selectedChoice?.label ?: key.label
            val info = AccessibilityNodeInfo.obtain()
            info.setSource(this@KeypadView, virtualViewId)
            info.packageName = context.packageName
            info.className = "android.widget.Button"
            info.isEnabled = true
            info.isClickable = true
            info.isFocusable = true
            info.isVisibleToUser = true
            info.text = label
            val desc = buildString {
                append(label)
                key.longPress?.label?.takeIf { it.isNotBlank() }?.let {
                    append("，长按 ").append(it)
                }
                if (key.choices.isNotEmpty()) append("，长按切换候选")
            }
            info.contentDescription = desc
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            info.setBoundsInScreen(
                Rect(
                    loc[0] + hit.rect.left.roundToInt(),
                    loc[1] + hit.rect.top.roundToInt(),
                    loc[0] + hit.rect.right.roundToInt(),
                    loc[1] + hit.rect.bottom.roundToInt(),
                ),
            )
            info.setParent(this@KeypadView)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            return info
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID) {
                return this@KeypadView.performAccessibilityAction(action, arguments)
            }
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                val hit = keyHits.getOrNull(virtualViewId - 1) ?: return false
                dispatchTap(hit.key)
                return true
            }
            return false
        }
    }

    /** [palette] 非空时按插件主题配色（surface/onSurface/primary/onPrimary/outline）；null 为内置 MD3 取色。 */
    fun setPages(
        pages: List<KeypadPage>,
        palette: ThemePalette?,
        startPage: Int = 0,
        onKey: (CalcKey) -> Unit,
    ) {
        this.pages = pages
        this.state = KeypadState(pages, startPage)
        this.palette = palette
        this.onKey = onKey
        tabsExpanded = false
        layoutWidth = -1
        cancelTouch()
        selectedChoices.clear()
        attrIdCache.clear()
        attrColorCache.clear()
        keyColorCache.clear()
        requestLayout()
        invalidate()
    }

    /** 兼容单页调用：不分页时隐藏标签条。 */
    fun setKeys(keys: List<List<CalcKey>>, palette: ThemePalette?, onKey: (CalcKey) -> Unit) {
        val rows = keys.size
        val cols = keys.maxOfOrNull { it.size } ?: 0
        if (rows == 0 || cols == 0) {
            setPages(emptyList(), palette, 0, onKey)
            return
        }
        val slots = mutableListOf<KeySlot>()
        keys.forEachIndexed { r, row ->
            row.forEachIndexed { c, key ->
                slots += KeySlot(KeyPosition(r, c), key)
            }
        }
        val section = KeypadSection(rows, cols, slots)
        setPages(listOf(KeypadPage("main", "", listOf(section))), palette, 0, onKey)
    }

    // ------------------------------------------------------------------ 测量 / 布局

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val pad = dp(KeypadSpec.OUTER_PADDING_DP)
        val gap = dp(KeypadSpec.KEY_GAP_DP)
        val minTouch = dp(KeypadSpec.KEY_MIN_TOUCH_DP)
        val multiPage = pages.size > 1
        val tabH = if (multiPage) tabBarHeightPx() else 0
        val topStart = tabH + if (multiPage) gap else 0
        val totalRows = state?.page?.sections?.sumOf { it.rows } ?: 0
        // 批次 29：按 48dp 最小触控目标算所需高度；空间不足时让外层 ScrollView 滚动，
        // 空间充足（fillViewport / 权重布局）时撑满给定高度仍由 rebuildLayout 均分。
        val required = KeypadLayout.requiredHeightPx(topStart, totalRows, gap, minTouch, pad)
        val desiredHeight = if (heightMode == MeasureSpec.UNSPECIFIED) {
            maxOf(required, width + pad * 2)
        } else {
            maxOf(heightSize, required)
        }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), desiredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutWidth = -1
    }

    private fun tabBarHeightPx(): Int =
        maxOf(dp(KeypadSpec.TAB_HEIGHT_DP), dp(KeypadSpec.KEY_MIN_TOUCH_DP))

    private fun rebuildLayout(width: Int) {
        layoutWidth = width
        keyHits.clear()
        tabHits.clear()
        val page = state?.page ?: return
        val pad = dp(KeypadSpec.OUTER_PADDING_DP)
        val gap = dp(KeypadSpec.KEY_GAP_DP)
        val multiPage = pages.size > 1
        val tabH = if (multiPage) tabBarHeightPx() else 0

        // 单页键面不显示分页标签条/胶囊（批次 11b：无分页）。
        if (multiPage) {
            val tabTop = dp(2).toFloat()
            val tabBottom = (tabH - dp(2)).toFloat()
            val available = (width - pad * 2).coerceAtLeast(1)
            if (tabsExpanded) {
                val tabGap = dp(KeypadSpec.KEY_GAP_DP)
                val tabW = (available - tabGap * (pages.size - 1)) / pages.size.toFloat()
                pages.forEachIndexed { index, _ ->
                    val left = pad + index * (tabW + tabGap)
                    tabHits += TabHit(RectF(left, tabTop, left + tabW, tabBottom), index)
                }
            } else {
                val title = pages.getOrNull(state?.pageIndex ?: 0)?.title.orEmpty()
                textPaint.textSize = sp(15f)
                val desired = textPaint.measureText("$title  ▾") + dp(28)
                val tabW = desired.coerceAtMost(available.toFloat()).coerceAtLeast(dp(96).toFloat())
                tabHits += TabHit(
                    RectF(pad.toFloat(), tabTop, pad + tabW, tabBottom),
                    state?.pageIndex ?: 0,
                )
            }
        }

        if (page.sections.isEmpty()) return
        val availableW = (width - pad * 2).coerceAtLeast(1)
        val totalRows = page.sections.sumOf { it.rows }
        if (totalRows <= 0) return

        // 键行按可用高度均分（不写死固定高度），且每行不低于 48dp 触控目标。
        val topStart = tabH + if (multiPage) gap else 0
        val availableH = (height - topStart - pad * 2).coerceAtLeast(1)
        val rowGap = gap
        val rowH = KeypadLayout.rowHeightPx(
            availableH,
            totalRows,
            rowGap,
            dp(KeypadSpec.KEY_MIN_TOUCH_DP),
        )

        var globalRow = 0
        page.sections.forEach { section ->
            val colGap = gap.toFloat()
            val cellW = (availableW - colGap * (section.cols - 1)) / section.cols
            if (cellW <= 0f) return
            section.slots.forEach { slot ->
                val p = slot.position
                val left = pad + p.col * (cellW + colGap)
                val top = topStart + (globalRow + p.row) * (rowH + rowGap.toFloat())
                val w = cellW * p.colSpan + colGap * (p.colSpan - 1)
                val h = rowH * p.rowSpan + rowGap.toFloat() * (p.rowSpan - 1)
                keyHits += KeyHit(RectF(left, top, left + w, top + h), slot.key)
            }
            globalRow += section.rows
        }
    }

    // ------------------------------------------------------------------ 绘制

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = state ?: return
        if (layoutWidth != width) rebuildLayout(width)
        drawTabs(canvas, st)
        drawKeys(canvas)
    }

    private fun drawTabs(canvas: Canvas, st: KeypadState) {
        if (tabHits.isEmpty()) return
        val corner = dp(KeypadSpec.KEY_CORNER_DP).toFloat() * 4f
        for (hit in tabHits) {
            val selected = hit.index == st.pageIndex
            val bg: Int
            val fg: Int
            val p = palette
            if (p != null) {
                if (selected) {
                    bg = p.primary
                    fg = p.onPrimary
                } else {
                    bg = p.surface
                    fg = p.onSurface
                }
            } else if (selected) {
                bg = attrColor("colorPrimaryContainer", R_FALLBACK_PRIMARY_CONTAINER)
                fg = attrColor("colorOnPrimaryContainer", R_FALLBACK_ON_PRIMARY_CONTAINER)
            } else {
                bg = attrColor("colorSurface", R_FALLBACK_SURFACE)
                fg = attrColor("colorOnSurfaceVariant", R_FALLBACK_ON_SURFACE_VARIANT)
            }
            fillPaint.color = bg
            canvas.drawRoundRect(hit.rect, corner, corner, fillPaint)
            if (p != null && !selected && p.outlineWidthDp > 0) {
                strokePaint.color = p.outline
                strokePaint.strokeWidth = dp(p.outlineWidthDp).toFloat()
                canvas.drawRoundRect(hit.rect, corner, corner, strokePaint)
            }
            val title = pages.getOrNull(hit.index)?.title.orEmpty()
            val label = if (!tabsExpanded && st.pageIndex == hit.index) "$title  ▾" else title
            textPaint.color = fg
            textPaint.textSize = sp(15f)
            textPaint.typeface = TYPEFACE_BOLD
            val fm = textPaint.fontMetrics
            val baseline = hit.rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, hit.rect.centerX(), baseline, textPaint)
        }
    }

    private fun drawKeys(canvas: Canvas) {
        val corner = dp(KeypadSpec.KEY_CORNER_DP).toFloat()
        for (hit in keyHits) {
            val key = hit.key
            val rect = hit.rect
            val pressed = activeKey === key
            val p = palette
            val (bg, fg) = keyColors(key.role)

            fillPaint.color = bg
            canvas.drawRoundRect(rect, corner, corner, fillPaint)

            if (pressed) {
                fillPaint.color = stateLayer(fg)
                canvas.drawRoundRect(rect, corner, corner, fillPaint)
            }

            if (p != null && p.outlineWidthDp > 0) {
                strokePaint.color = p.outline
                strokePaint.strokeWidth = dp(p.outlineWidthDp).toFloat()
                canvas.drawRoundRect(rect, corner, corner, strokePaint)
            }

            val selectedChoice = key.choices.getOrNull(selectedChoices[key.id] ?: 0)
            val label = selectedChoice?.label ?: key.label

            textPaint.typeface = if (key.mathVar) TYPEFACE_SERIF_ITALIC else TYPEFACE_SANS
            val baseSp = when {
                key.mathVar -> 20f
                label.length <= 2 -> 18f
                label.length == 3 -> 15f
                else -> 12f
            }
            var textSize = sp(baseSp)
            textPaint.textSize = textSize
            val maxWidth = (rect.width() - dp(8)).coerceAtLeast(1f)
            while (textSize > sp(8f) && textPaint.measureText(label) > maxWidth) {
                textSize -= 1f
                textPaint.textSize = textSize
            }
            textPaint.color = fg
            val fm = textPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, rect.centerX(), baseline, textPaint)

            // 长按第二功能提示（参考：右上角小号半透明标签）。
            key.longPress?.let { lp ->
                if (lp.label.isNotBlank()) {
                    secondaryPaint.color = withAlpha(fg, 0.6f)
                    secondaryPaint.textSize = sp(8f)
                    secondaryPaint.typeface = TYPEFACE_SANS
                    val x = rect.right - dp(3)
                    val y = rect.top + dp(11).toFloat()
                    canvas.drawText(lp.label, x, y, secondaryPaint)
                }
            }

            // 选择键：上下小箭头，提示可长按切换候选。
            if (key.choices.isNotEmpty()) {
                chevronPaint.color = withAlpha(fg, 0.55f)
                chevronPaint.textSize = sp(7f)
                chevronPaint.typeface = TYPEFACE_SANS
                canvas.drawText("▴", rect.centerX(), rect.top + dp(9).toFloat(), chevronPaint)
                canvas.drawText("▾", rect.centerX(), rect.bottom - dp(3).toFloat(), chevronPaint)
            }
        }
    }

    /** MD3 语义角色取色；较新的 surfaceContainer* 角色不存在时回落到稳定角色。 */
    private fun keyColors(role: KeyRole): Pair<Int, Int> {
        palette?.let { return it.surface to it.onSurface }
        keyColorCache[role]?.let { return it }
        val resolved = when (role) {
            KeyRole.NUMBER -> {
                val named = findNamedAttr("colorSurfaceContainerHigh")
                if (named != 0) {
                    attrColor("colorSurfaceContainerHigh", R_FALLBACK_SURFACE_VARIANT) to
                        attrColor("colorOnSurface", R_FALLBACK_ON_SURFACE)
                } else {
                    attrColor("colorSurfaceVariant", R_FALLBACK_SURFACE_VARIANT) to
                        attrColor("colorOnSurface", R_FALLBACK_ON_SURFACE)
                }
            }
            KeyRole.OPERATOR -> {
                val named = findNamedAttr("colorSurfaceContainerHighest")
                if (named != 0) {
                    attrColor("colorSurfaceContainerHighest", R_FALLBACK_SECONDARY_CONTAINER) to
                        attrColor("colorOnSurface", R_FALLBACK_ON_SURFACE)
                } else {
                    attrColor("colorSecondaryContainer", R_FALLBACK_SECONDARY_CONTAINER) to
                        attrColor("colorOnSecondaryContainer", R_FALLBACK_ON_SECONDARY_CONTAINER)
                }
            }
            KeyRole.FUNCTION -> {
                attrColor("colorSecondaryContainer", R_FALLBACK_SECONDARY_CONTAINER) to
                    attrColor("colorOnSecondaryContainer", R_FALLBACK_ON_SECONDARY_CONTAINER)
            }
            KeyRole.ACCENT -> {
                attrColor("colorPrimaryContainer", R_FALLBACK_PRIMARY_CONTAINER) to
                    attrColor("colorOnPrimaryContainer", R_FALLBACK_ON_PRIMARY_CONTAINER)
            }
        }
        keyColorCache[role] = resolved
        return resolved
    }

    /** MD3 state layer：前景色 12% 透明度的按下态。 */
    private fun stateLayer(fg: Int): Int =
        (STATE_LAYER_ALPHA shl 24) or (fg and 0x00FFFFFF)

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = ((Color.alpha(color) * alpha).roundToInt()).coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    // ------------------------------------------------------------------ 触摸

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(event.actionIndex)
                handleDown(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 多指：取消当前手势，避免丢键或残留连删/长按。
                cancelTouch()
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                val hit = activeHit
                if (index >= 0 && hit != null && !hit.rect.contains(event.getX(index), event.getY(index))) {
                    repeatHandler.removeCallbacks(longPressRunnable)
                    stopRepeat()
                    pendingLongKey = null
                    activeHit = null
                    activeKey = null
                    releaseParentIntercept()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) {
                    handleUp(event.getX(index), event.getY(index))
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    cancelTouch()
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    private fun handleDown(x: Float, y: Float) {
        longPressFired = false
        pendingLongKey = null
        downTabIndex = null
        activeHit = null
        activeKey = null

        val tab = tabHits.firstOrNull { it.rect.contains(x, y) }
        if (tab != null) {
            downTabIndex = tab.index
            return
        }
        if (tabsExpanded) {
            tabsExpanded = false
            layoutWidth = -1
            invalidate()
            return
        }
        val hit = keyHits.lastOrNull { it.rect.contains(x, y) } ?: return
        activeHit = hit
        activeKey = hit.key
        val key = hit.key
        if (key.action == KeyAction.BACKSPACE) {
            dispatch(key)
            startRepeat(key)
        } else if (key.choices.isNotEmpty() || key.longPress != null) {
            // 批次 83：键面在 ScrollView（keypadHost）里；长按期间按住父容器不拦截触摸，
            // 否则手指轻微竖直漂移（> touchSlop）会让 ScrollView 抢走手势、长按被 CANCEL，
            // 表现就是「长按 √ 出不来 ⁿ√」。UP / CANCEL / 移出键帽时恢复。
            holdParentIntercept()
            pendingLongKey = key
            repeatHandler.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
        }
        invalidate()
    }

    private fun holdParentIntercept() {
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun releaseParentIntercept() {
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun handleUp(x: Float, y: Float) {
        releaseParentIntercept()
        repeatHandler.removeCallbacks(longPressRunnable)
        pendingLongKey = null
        val tabIndex = downTabIndex
        downTabIndex = null
        if (tabIndex != null) {
            val tab = tabHits.firstOrNull { it.index == tabIndex && it.rect.contains(x, y) }
            if (tab != null) {
                if (tabsExpanded) {
                    state?.selectPage(tab.index)
                    tabsExpanded = false
                } else {
                    tabsExpanded = pages.size > 1
                }
                layoutWidth = -1
                invalidate()
            }
            return
        }
        stopRepeat()
        val hit = activeHit
        val key = activeKey
        activeHit = null
        activeKey = null
        if (hit != null && key != null && hit.rect.contains(x, y) && !longPressFired) {
            if (key.action != KeyAction.BACKSPACE) dispatchTap(key)
            performClick()
        }
        invalidate()
    }

    private fun cancelTouch() {
        releaseParentIntercept()
        repeatHandler.removeCallbacks(longPressRunnable)
        stopRepeat()
        pendingLongKey = null
        downTabIndex = null
        activeHit = null
        activeKey = null
        activePointerId = MotionEvent.INVALID_POINTER_ID
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dispatchTap(key: CalcKey) {
        if (key.choices.isNotEmpty()) {
            val index = selectedChoices[key.id] ?: 0
            val choice = key.choices[index.coerceIn(0, key.choices.lastIndex)]
            dispatchChoice(key, choice)
        } else {
            dispatch(key)
        }
    }

    private fun dispatch(key: CalcKey) {
        onKey(key)
    }

    private fun dispatchChoice(key: CalcKey, choice: KeyChoice) {
        onKey(
            CalcKey(
                label = choice.label,
                action = choice.action,
                payload = choice.payload,
                prefill = choice.prefill,
                role = key.role,
            ),
        )
    }

    /** ⌫ 长按连删：按下立刻删一次；持续按住 400ms 后每 55ms 重复。 */
    private fun startRepeat(key: CalcKey) {
        stopRepeat()
        val runnable = object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) {
                    stopRepeat()
                    return
                }
                dispatch(key)
                if (repeatRunnable === this) {
                    repeatHandler.postDelayed(this, REPEAT_INTERVAL_MS)
                }
            }
        }
        repeatRunnable = runnable
        repeatHandler.postDelayed(runnable, LONG_PRESS_DELAY_MS)
    }

    private fun stopRepeat() {
        repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
        repeatRunnable = null
    }

    // ------------------------------------------------------------------ 工具

    private fun findNamedAttr(name: String): Int =
        attrIdCache.getOrPut(name) {
            resources.getIdentifier(name, "attr", context.packageName)
        }

    private fun attrColor(name: String, fallbackAttr: Int): Int =
        attrColorCache.getOrPut(name) {
            val id = findNamedAttr(name)
            val attr = if (id != 0) id else fallbackAttr
            MaterialColors.getColor(this, attr, Color.TRANSPARENT)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            value,
            resources.displayMetrics,
        )

    override fun onDetachedFromWindow() {
        repeatHandler.removeCallbacks(longPressRunnable)
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private companion object {
        val TYPEFACE_BOLD: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val TYPEFACE_SANS: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val TYPEFACE_SERIF_ITALIC: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        const val LONG_PRESS_DELAY_MS = 400L
        const val REPEAT_INTERVAL_MS = 55L
        const val STATE_LAYER_ALPHA = 0x1F

        // 这些 attr 在 MDC 1.x 的 M3 主题里稳定存在。
        val R_FALLBACK_SURFACE_VARIANT =
            com.google.android.material.R.attr.colorSurfaceVariant
        val R_FALLBACK_ON_SURFACE =
            com.google.android.material.R.attr.colorOnSurface
        val R_FALLBACK_ON_SURFACE_VARIANT =
            com.google.android.material.R.attr.colorOnSurfaceVariant
        val R_FALLBACK_SURFACE =
            com.google.android.material.R.attr.colorSurface
        val R_FALLBACK_SECONDARY_CONTAINER =
            com.google.android.material.R.attr.colorSecondaryContainer
        val R_FALLBACK_ON_SECONDARY_CONTAINER =
            com.google.android.material.R.attr.colorOnSecondaryContainer
        val R_FALLBACK_PRIMARY_CONTAINER =
            com.google.android.material.R.attr.colorPrimaryContainer
        val R_FALLBACK_ON_PRIMARY_CONTAINER =
            com.google.android.material.R.attr.colorOnPrimaryContainer
    }
}
