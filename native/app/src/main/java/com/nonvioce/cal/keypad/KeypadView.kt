package com.nonvioce.cal.keypad

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import kotlin.math.roundToInt

/**
 * 键面：分页标签（基本 / 科学）+ 8 行 × 5 列网格。
 *
 * 结构学 HiPER：左侧 4 列数据/函数区，右侧第 5 列编辑与运算符列；
 * 分页切换学 qalculate TabPanel / Calculator-You ViewPager2（这里是等价的两页切换）；
 * 键帽圆角 6dp、间距 6dp（qalculate KeyDefaults.Shape + Md3Space.space75），
 * 触控目标 ≥48dp（MD3 最小值）。
 *
 * 配色（非 E-Ink）按 MD3 语义角色：
 *   NUMBER   → surfaceContainerLow / onSurface
 *   OPERATOR → secondaryContainer / onSecondaryContainer
 *   FUNCTION → surfaceContainerHigh / onSurface
 *   ACCENT   → primary / onPrimary
 * 按下态用 MD3 state layer（前景色 12% 的 ripple）。
 *
 * E-Ink：白底黑字 + 1dp 黑边；只有强调键（✓、激活的 ⇧）黑底白字。
 * 与 main 的既定规则一致：描边只负责框出边界，全键盘同一种描边，不承担功能区分。
 */
class KeypadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private var pages: List<KeypadPage> = emptyList()
    private var state: KeypadState? = null
    private var eInk = false
    private var onKey: (CalcKey) -> Unit = {}

    private val tabRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val grid = LinearLayout(context).apply { orientation = VERTICAL }

    /** ⌫ 长按连删：按下立刻删一次，持续按住后按固定间隔重复。 */
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    init {
        orientation = VERTICAL
        addView(
            tabRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(KeypadSpec.TAB_HEIGHT_DP),
            ),
        )
        addView(
            grid,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = dp(KeypadSpec.KEY_GAP_DP)
            },
        )
    }

    fun setPages(
        pages: List<KeypadPage>,
        eInk: Boolean,
        startPage: Int = 0,
        onKey: (CalcKey) -> Unit,
    ) {
        this.pages = pages
        this.state = KeypadState(pages, startPage)
        this.eInk = eInk
        this.onKey = onKey
        buildTabs()
        buildGrid()
    }

    /** 兼容单页调用：不分页时隐藏标签条。 */
    fun setKeys(keys: List<List<CalcKey>>, eInk: Boolean, onKey: (CalcKey) -> Unit) {
        setPages(listOf(KeypadPage("main", "", keys)), eInk, 0, onKey)
    }

    // ------------------------------------------------------------------ 分页标签

    private fun buildTabs() {
        tabRow.removeAllViews()
        val showTabs = pages.size > 1
        tabRow.visibility = if (showTabs) View.VISIBLE else View.GONE
        if (!showTabs) return
        val current = state?.pageIndex ?: 0
        pages.forEachIndexed { index, page ->
            val selected = index == current
            val tab = makeButtonBase().apply {
                text = page.title
                contentDescription = page.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                if (eInk) {
                    backgroundTintList = ColorStateList.valueOf(Color.WHITE)
                    setTextColor(Color.BLACK)
                    setStrokeWidth(dp(1))
                    setStrokeColor(ColorStateList.valueOf(Color.BLACK))
                    setRippleColor(ColorStateList.valueOf(Color.argb(0x33, 0, 0, 0)))
                } else if (selected) {
                    backgroundTintList = ColorStateList.valueOf(
                        attrColor("colorPrimaryContainer", R_FALLBACK_PRIMARY_CONTAINER),
                    )
                    setTextColor(attrColor("colorOnPrimaryContainer", R_FALLBACK_ON_PRIMARY_CONTAINER))
                    setRippleColor(stateLayer(attrColor("colorOnPrimaryContainer", R_FALLBACK_ON_PRIMARY_CONTAINER)))
                } else {
                    backgroundTintList = ColorStateList.valueOf(
                        attrColor("colorSurface", R_FALLBACK_SURFACE),
                    )
                    setTextColor(attrColor("colorOnSurfaceVariant", R_FALLBACK_ON_SURFACE_VARIANT))
                    setRippleColor(stateLayer(attrColor("colorOnSurfaceVariant", R_FALLBACK_ON_SURFACE_VARIANT)))
                }
                setOnClickListener {
                    state?.selectPage(index)
                    buildTabs()
                    buildGrid()
                }
            }
            tabRow.addView(
                tab,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (index > 0) marginStart = dp(KeypadSpec.KEY_GAP_DP)
                },
            )
        }
    }

    // ------------------------------------------------------------------ 键网格

    private fun buildGrid() {
        stopRepeat()
        grid.removeAllViews()
        val st = state ?: return
        st.page.rows.forEachIndexed { r, row ->
            val rowView = LinearLayout(context).apply { orientation = HORIZONTAL }
            grid.addView(
                rowView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ).apply {
                    if (r > 0) topMargin = dp(KeypadSpec.KEY_GAP_DP)
                },
            )
            row.forEachIndexed { c, raw ->
                val activeShift = raw.action == KeyAction.SHIFT && st.shiftOn
                val shown = if (st.shiftOn && raw.shifted != null) raw.shifted else raw
                val role = if (activeShift) KeyRole.ACCENT else shown.role
                val button = makeKeyButton(shown, role, activeShift)
                if (raw.action == KeyAction.BACKSPACE) {
                    button.setOnTouchListener { v, event -> handleBackspaceTouch(event, raw, v) }
                    button.setOnClickListener(null)
                } else {
                    button.setOnClickListener { handleClick(raw) }
                }
                rowView.addView(
                    button,
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f,
                    ).apply {
                        if (c > 0) marginStart = dp(KeypadSpec.KEY_GAP_DP)
                    },
                )
            }
        }
    }

    private fun handleClick(raw: CalcKey) {
        if (raw.action == KeyAction.SHIFT) {
            state?.toggleShift()
            buildGrid()
            return
        }
        dispatch(raw)
    }

    /** 套用 ⇧ 层后派发；⇧ 只生效一次。 */
    private fun dispatch(raw: CalcKey) {
        val st = state ?: return
        val effective = st.effective(raw)
        if (st.shiftOn) {
            st.consumeShift()
            buildGrid()
        }
        onKey(effective)
    }

    /**
     * ⌫ 长按连删：按下立刻删一次；持续按住 400ms 后每 55ms 重复。
     * 与 HiPER 一致 —— 按住不放可以一路删到清空，不必狂点。
     */
    private fun handleBackspaceTouch(event: MotionEvent, raw: CalcKey, anchor: View): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 先挂连删任务再 dispatch：⇧ 激活时 dispatch 会 buildGrid() 拆掉按钮，
                // buildGrid() 里的 stopRepeat() 才能把任务取消，避免按钮失联后无限连删。
                startRepeat(raw, anchor)
                dispatch(raw)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stopRepeat()
        }
        return true
    }

    private fun startRepeat(raw: CalcKey, anchor: View) {
        stopRepeat()
        val runnable = object : Runnable {
            override fun run() {
                if (!anchor.isAttachedToWindow) {
                    stopRepeat()
                    return
                }
                dispatch(raw)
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

    // ------------------------------------------------------------------ 键帽

    private fun makeButtonBase(): MaterialButton {
        val themedContext = ContextThemeWrapper(context, com.nonvioce.cal.R.style.ThemeOverlay_Cal_Keypad)
        return MaterialButton(
            themedContext,
            null,
            com.google.android.material.R.attr.materialButtonStyle,
        ).apply {
            setAllCaps(false)
            gravity = Gravity.CENTER
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(KeypadSpec.KEY_MIN_TOUCH_DP)
            minimumHeight = dp(KeypadSpec.KEY_MIN_TOUCH_DP)
            setPadding(0, 0, 0, 0)
            setCornerRadius(dp(KeypadSpec.KEY_CORNER_DP))
            elevation = 0f
            stateListAnimator = null
            includeFontPadding = false
        }
    }

    private fun makeKeyButton(key: CalcKey, role: KeyRole, activeShift: Boolean): MaterialButton {
        val accent = role == KeyRole.ACCENT
        val bg: Int
        val fg: Int
        if (eInk) {
            bg = if (accent) Color.BLACK else Color.WHITE
            fg = if (accent) Color.WHITE else Color.BLACK
        } else {
            bg = roleColor(role)
            fg = roleTextColor(role)
        }
        return makeButtonBase().apply {
            text = key.label
            backgroundTintList = ColorStateList.valueOf(bg)
            setTextColor(fg)
            contentDescription = key.label
            isSelected = activeShift
            if (eInk) {
                setRippleColor(ColorStateList.valueOf(Color.argb(0x33, 0, 0, 0)))
            } else {
                setRippleColor(stateLayer(fg))
            }
            typeface = when {
                key.mathVar -> Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                key.label.length > 2 -> Typeface.SANS_SERIF
                else -> Typeface.MONOSPACE
            }
            setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    key.mathVar -> 22f
                    key.label.length > 2 -> 13f
                    key.label.length == 2 -> 15f
                    else -> 19f
                },
            )
            if (eInk) {
                setStrokeWidth(dp(1))
                setStrokeColor(ColorStateList.valueOf(Color.BLACK))
            }
        }
    }

    /** MD3 state layer：前景色 12% 透明度的按下态/涟漪。 */
    private fun stateLayer(fg: Int): ColorStateList =
        ColorStateList.valueOf((0x1F shl 24) or (fg and 0x00FFFFFF))

    private fun roleColor(role: KeyRole): Int = when (role) {
        KeyRole.NUMBER -> attrColor("colorSurfaceContainerLow", R_FALLBACK_SURFACE_VARIANT)
        KeyRole.OPERATOR -> attrColor("colorSecondaryContainer", R_FALLBACK_SECONDARY_CONTAINER)
        KeyRole.FUNCTION -> attrColor("colorSurfaceContainerHigh", R_FALLBACK_SURFACE_VARIANT)
        KeyRole.ACCENT -> attrColor("colorPrimary", R_FALLBACK_PRIMARY)
    }

    private fun roleTextColor(role: KeyRole): Int = when (role) {
        KeyRole.NUMBER, KeyRole.FUNCTION -> attrColor("colorOnSurface", R_FALLBACK_ON_SURFACE)
        KeyRole.OPERATOR -> attrColor("colorOnSecondaryContainer", R_FALLBACK_ON_SECONDARY_CONTAINER)
        KeyRole.ACCENT -> attrColor("colorOnPrimary", R_FALLBACK_ON_PRIMARY)
    }

    /**
     * 按 attr 名解析语义色。
     *
     * 为什么要绕一层 `getIdentifier`：`colorSurfaceContainerLow/High` 是较新的 MD3 角色，
     * 不同 Material Components 版本是否提供不确定。名字不存在时回落到一个**确定存在**的角色，
     * 保证任何版本都能构建、运行，而不是编译期就绑死。
     */
    private fun attrColor(name: String, fallbackAttr: Int): Int {
        val id = resources.getIdentifier(name, "attr", context.packageName)
        val attr = if (id != 0) id else fallbackAttr
        return MaterialColors.getColor(this, attr, Color.TRANSPARENT)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val LONG_PRESS_DELAY_MS = 400L
        const val REPEAT_INTERVAL_MS = 55L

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
        val R_FALLBACK_PRIMARY = com.google.android.material.R.attr.colorPrimary
        val R_FALLBACK_ON_PRIMARY = com.google.android.material.R.attr.colorOnPrimary
        val R_FALLBACK_PRIMARY_CONTAINER =
            com.google.android.material.R.attr.colorPrimaryContainer
        val R_FALLBACK_ON_PRIMARY_CONTAINER =
            com.google.android.material.R.attr.colorOnPrimaryContainer
    }
}
