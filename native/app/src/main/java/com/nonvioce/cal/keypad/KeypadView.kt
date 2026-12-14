package com.nonvioce.cal.keypad

import android.content.Context
import android.content.res.ColorStateList
import android.view.ContextThemeWrapper
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import kotlin.math.roundToInt

/**
 * 键面：8 行 × 5 列，行/键等权重，6dp 间距（Md3Space.space75）。
 *
 * 配色（非 E-Ink）按 MD3 语义角色：
 *   NUMBER   → surfaceContainerLow / onSurface
 *   OPERATOR → secondaryContainer / onSecondaryContainer
 *   FUNCTION → surfaceContainerHigh / onSurface
 *   ACCENT   → primary / onPrimary
 * 角色名用运行时 attr 解析，属性不存在时回落到 colorSurfaceVariant（不同 MDC 版本都能跑），
 * 不在代码里写死十六进制品牌色。
 *
 * E-Ink：白底黑字 + 1dp 黑边；只有强调键（✓、激活的 ⇧）黑底白字。
 * 与 main 的既定规则一致：描边只负责框出边界，全键盘同一种描边，不承担功能区分。
 */
class KeypadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private var keys: List<List<CalcKey>> = emptyList()
    private var eInk = false
    private var onKey: (CalcKey) -> Unit = {}
    private var shiftOn = false

    /** ⌫ 长按连删：按下立刻删一次，持续按住后按固定间隔重复。 */
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    init {
        orientation = VERTICAL
    }

    fun setKeys(keys: List<List<CalcKey>>, eInk: Boolean, onKey: (CalcKey) -> Unit) {
        this.keys = keys
        this.eInk = eInk
        this.onKey = onKey
        this.shiftOn = false
        build()
    }

    private fun build() {
        stopRepeat()
        removeAllViews()
        keys.forEachIndexed { r, row ->
            val rowView = LinearLayout(context).apply { orientation = HORIZONTAL }
            addView(
                rowView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ).apply {
                    if (r > 0) topMargin = dp(6)
                },
            )
            row.forEachIndexed { c, raw ->
                val shown = if (shiftOn && raw.shifted != null) raw.shifted else raw
                val activeShift = raw.action == KeyAction.SHIFT && shiftOn
                val role = if (activeShift) KeyRole.ACCENT else shown.role
                val button = makeButton(shown, role)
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
                        if (c > 0) marginStart = dp(6)
                    },
                )
            }
        }
    }

    private fun handleClick(raw: CalcKey) = dispatch(raw)

    /** 套用 ⇧ 层后派发；⇧ 只生效一次。 */
    private fun dispatch(raw: CalcKey) {
        if (raw.action == KeyAction.SHIFT) {
            shiftOn = !shiftOn
            build()
            return
        }
        val effective = if (shiftOn && raw.shifted != null) raw.shifted else raw
        if (shiftOn) {
            shiftOn = false
            build()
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
                // 先挂连删任务再 dispatch：⇧ 激活时 dispatch 会 build() 拆掉按钮，
                // build() 里的 stopRepeat() 才能把任务取消，避免按钮失联后无限连删。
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

    private fun makeButton(key: CalcKey, role: KeyRole): MaterialButton {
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

        val themedContext = ContextThemeWrapper(context, com.nonvioce.cal.R.style.ThemeOverlay_Cal_Keypad)
        val button = MaterialButton(
            themedContext,
            null,
            com.google.android.material.R.attr.materialButtonStyle,
        ).apply {
            text = key.label
            setAllCaps(false)
            gravity = Gravity.CENTER
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            setCornerRadius(dp(12))
            elevation = 0f
            stateListAnimator = null
            backgroundTintList = ColorStateList.valueOf(bg)
            setTextColor(fg)
            contentDescription = key.label
            if (key.action == KeyAction.SHIFT) isSelected = shiftOn
            typeface = when {
                key.mathVar -> Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                key.label.length > 2 -> Typeface.SANS_SERIF
                else -> Typeface.MONOSPACE
            }
            setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    key.mathVar -> 22f
                    key.label.length > 2 -> 14f
                    else -> 16f
                },
            )
            if (eInk) {
                setStrokeWidth(dp(1))
                setStrokeColor(ColorStateList.valueOf(Color.BLACK))
            }
        }
        return button
    }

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
        val R_FALLBACK_SECONDARY_CONTAINER =
            com.google.android.material.R.attr.colorSecondaryContainer
        val R_FALLBACK_ON_SECONDARY_CONTAINER =
            com.google.android.material.R.attr.colorOnSecondaryContainer
        val R_FALLBACK_PRIMARY = com.google.android.material.R.attr.colorPrimary
        val R_FALLBACK_ON_PRIMARY = com.google.android.material.R.attr.colorOnPrimary
    }
}
