package com.nonvioce.cal.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.R

/**
 * 顶栏图标条（批次 9c，对照 Flutter `lib/nav_rail.dart`）。
 *
 *  · 收起时只有一个菜单图标按钮；
 *  · 点击后向右展开一排图标：工具 / 控制台 / MCP / 设置 / 关于（顺序同 `lib/main.dart`）；
 *  · 只给图标不给可见汉字，名称只写进 contentDescription（无障碍）。
 *  · 只占顶栏一条（44dp），展开不挤键盘；窄屏横向滚动兜底，不溢出。
 *  · 右侧固定两个动作：精确/近似切换（纯图标 "=" / "≈" + 状态色 + 无障碍描述）与函数面板。
 *  · 展开态菜单按钮用 MD3 secondaryContainer；E-Ink 白底黑图标、1dp 黑描边。
 */
class NavRailView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private var eInk = false
    private var expanded = false
    private var approximate = false

    private val menuButton = ImageButton(context)
    private val itemsScroll = HorizontalScrollView(context)
    private val itemsRow = LinearLayout(context)
    private val approxButton = ImageButton(context)
    private val functionsButton = ImageButton(context)

    private var onToggle: (Boolean) -> Unit = {}
    private var onApproxToggle: () -> Unit = {}
    private var onFunctions: () -> Unit = {}

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        setBackgroundColor(Color.TRANSPARENT)

        menuButton.apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                expanded = !expanded
                renderState()
                onToggle(expanded)
            }
        }
        addView(menuButton, LinearLayout.LayoutParams(dp(NavRailMetrics.MENU_BUTTON_DP), ViewGroup.LayoutParams.MATCH_PARENT))

        itemsScroll.apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        itemsRow.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        itemsScroll.addView(
            itemsRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            itemsScroll,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )

        approxButton.apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { onApproxToggle() }
        }
        addView(approxButton, LinearLayout.LayoutParams(dp(NavRailMetrics.ACTION_BUTTON_DP), ViewGroup.LayoutParams.MATCH_PARENT))

        functionsButton.apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setImageResource(R.drawable.ic_action_functions)
            contentDescription = "函数面板"
            background = rippleBackground(Color.TRANSPARENT, Color.TRANSPARENT)
            setOnClickListener { onFunctions() }
        }
        addView(functionsButton, LinearLayout.LayoutParams(dp(NavRailMetrics.ACTION_BUTTON_DP), ViewGroup.LayoutParams.MATCH_PARENT))

        renderState()
    }

    fun setCallbacks(
        onToggle: (Boolean) -> Unit,
        onTools: () -> Unit,
        onConsole: () -> Unit,
        onMcp: () -> Unit,
        onSettings: () -> Unit,
        onAbout: () -> Unit,
        onApproxToggle: () -> Unit,
        onFunctions: () -> Unit,
    ) {
        this.onToggle = onToggle
        this.onApproxToggle = onApproxToggle
        this.onFunctions = onFunctions
        itemsRow.removeAllViews()
        addItem(R.drawable.ic_nav_tools, "工具") { runAndCollapse(onTools) }
        addItem(R.drawable.ic_nav_console, "控制台") { runAndCollapse(onConsole) }
        addItem(R.drawable.ic_nav_mcp, "MCP 服务器") { runAndCollapse(onMcp) }
        addItem(R.drawable.ic_nav_settings, "设置") { runAndCollapse(onSettings) }
        addItem(R.drawable.ic_nav_about, "关于") { runAndCollapse(onAbout) }
        renderState()
    }


    private fun addItem(iconRes: Int, description: String, onClick: () -> Unit) {
        val button = ImageButton(context).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(NavRailMetrics.ITEM_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            setImageResource(iconRes)
            contentDescription = description
            background = rippleBackground(Color.TRANSPARENT, Color.TRANSPARENT)
            setOnClickListener { onClick() }
            tag = description
        }
        itemsRow.addView(button, LinearLayout.LayoutParams(dp(NavRailMetrics.ITEM_BUTTON_DP), ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun runAndCollapse(action: () -> Unit) {
        expanded = false
        renderState()
        onToggle(false)
        action()
    }

    fun setEInk(value: Boolean) {
        if (eInk == value) return
        eInk = value
        renderState()
    }

    fun setApproximate(value: Boolean) {
        if (approximate == value) return
        approximate = value
        renderState()
    }

    fun isExpanded(): Boolean = expanded

    fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        renderState()
    }

    private fun renderState() {
        val surface = if (eInk) Color.WHITE else attrColor(
            com.google.android.material.R.attr.colorSurface, 0xFFFEF7FF.toInt(),
        )
        val iconNormal = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF49454F.toInt(),
        )
        val indicatorBg = if (eInk) Color.WHITE else attrColor(
            com.google.android.material.R.attr.colorSecondaryContainer, 0xFFE8DEF8.toInt(),
        )
        val onIndicator = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFF1D192B.toInt(),
        )

        setBackgroundColor(surface)

        menuButton.setImageResource(if (expanded) R.drawable.ic_nav_close else R.drawable.ic_nav_menu)
        menuButton.contentDescription = if (expanded) "收起菜单" else "展开菜单"
        menuButton.imageTintList = android.content.res.ColorStateList.valueOf(
            if (expanded) onIndicator else iconNormal,
        )
        menuButton.background = rippleBackground(
            if (expanded) indicatorBg else Color.TRANSPARENT,
            if (expanded && eInk) Color.BLACK else Color.TRANSPARENT,
        )

        // 保持滚动容器占位（weight=1），收起时只藏里面的图标行，右侧两个动作仍钉在最右。
        itemsScroll.visibility = View.VISIBLE
        itemsRow.visibility = if (expanded) View.VISIBLE else View.GONE
        for (i in 0 until itemsRow.childCount) {
            val child = itemsRow.getChildAt(i) as ImageButton
            child.imageTintList = android.content.res.ColorStateList.valueOf(iconNormal)
        }

        approxButton.setImageResource(
            if (approximate) R.drawable.ic_action_approx else R.drawable.ic_action_exact,
        )
        approxButton.contentDescription =
            if (approximate) "当前近似，点击切换到精确" else "当前精确，点击切换到近似"
        approxButton.imageTintList = android.content.res.ColorStateList.valueOf(
            if (approximate) onIndicator else iconNormal,
        )
        approxButton.background = rippleBackground(
            if (approximate) indicatorBg else Color.TRANSPARENT,
            if (approximate && eInk) Color.BLACK else Color.TRANSPARENT,
        )

        functionsButton.imageTintList = android.content.res.ColorStateList.valueOf(iconNormal)
    }

    /** 批次 32：图标按钮加 Material ripple 反馈（E-Ink 用 20% 黑按态，普通主题 12% 黑）。 */
    private fun rippleBackground(fill: Int, stroke: Int): android.graphics.drawable.Drawable {
        val rippleColor = if (eInk) 0x33000000 else 0x1F000000
        return android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(rippleColor),
            roundedBackground(fill, stroke),
            null,
        )
    }

    private fun roundedBackground(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun attrColor(attr: Int, fallback: Int): Int =
        runCatching { MaterialColors.getColor(this, attr, fallback) }.getOrDefault(fallback)

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)
            .toInt()
}
