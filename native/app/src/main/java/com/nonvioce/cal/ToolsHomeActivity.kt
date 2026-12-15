package com.nonvioce.cal

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.tools.ToolCatalog
import com.nonvioce.cal.tools.ToolCatalogEntry

/**
 * 工具导航页（批次 9c，对照 Flutter `lib/tools_page.dart` + `kTools`）。
 *
 *  · 顶部搜索框（名称 + 关键词/拼音首字母，大小写不敏感）；
 *  · 两列网格卡片（图标 + 名称），数据源 [ToolCatalog] 17 项对齐 Dart `kTools`；
 *  · 点卡片进入对应工具表单页 [ToolsActivity]（按名称传参）；
 *  · 顶栏只有返回图标，无标题文字；MD3 语义色，E-Ink 白底黑字 + 1dp 黑描边。
 */
class ToolsHomeActivity : AppCompatActivity() {

    private var eInk = false
    private var appTheme = AppTheme.DEFAULT
    private lateinit var root: LinearLayout
    private lateinit var search: EditText
    private lateinit var clearButton: ImageButton
    private lateinit var gridHost: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        eInk = appTheme == AppTheme.EINK
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        applyInsets()
        renderGrid("")
    }

    override fun onResume() {
        super.onResume()
        if (AppSettings.theme(this) != appTheme) recreate()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            setBackgroundColor(pageBg())
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationIconTint(fg())
            navigationContentDescription = "返回计算器"
            setNavigationOnClickListener { finish() }
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44),
            ),
        )

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(fieldBg(), corner = 12)
            setPadding(dp(12), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48),
            ).apply {
                setMargins(dp(16), dp(6), dp(16), dp(6))
            }
        }
        val searchIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_tool_search)
            imageTintList = ColorStateList.valueOf(secondaryFg())
            contentDescription = null
        }
        searchRow.addView(searchIcon, LinearLayout.LayoutParams(dp(20), dp(20)))

        search = EditText(this).apply {
            hint = "搜索工具（支持拼音首字母）"
            setSingleLine(true)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT
            background = null
            setTextColor(fg())
            setHintTextColor(secondaryFg())
            setPadding(dp(10), 0, dp(4), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString().orEmpty()
                    clearButton.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                    renderGrid(q)
                }
            })
        }
        searchRow.addView(
            search,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT).apply { weight = 1f },
        )

        clearButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_nav_close)
            imageTintList = ColorStateList.valueOf(secondaryFg())
            contentDescription = "清除搜索"
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            setOnClickListener {
                search.setText("")
                search.requestFocus()
            }
        }
        searchRow.addView(clearButton, LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(searchRow)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f },
        )
        gridHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(20))
        }
        scroll.addView(
            gridHost,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun renderGrid(query: String) {
        gridHost.removeAllViews()
        val items = ToolCatalog.search(query)
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "没有匹配的工具"
                textSize = 15f
                setTextColor(secondaryFg())
                gravity = Gravity.CENTER
                setPadding(0, dp(32), 0, dp(32))
            }
            gridHost.addView(
                empty,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            return
        }
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val rowParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { if (i > 0) topMargin = dp(12) }
            for (col in 0 until 2) {
                val entry = items.getOrNull(i + col)
                if (entry == null) {
                    row.addView(
                        View(this),
                        LinearLayout.LayoutParams(0, 1).apply { weight = 1f },
                    )
                    continue
                }
                val card = makeCard(entry)
                row.addView(
                    card,
                    LinearLayout.LayoutParams(0, dp(108)).apply {
                        weight = 1f
                        if (col > 0) marginStart = dp(12)
                    },
                )
            }
            gridHost.addView(row, rowParams)
            i += 2
        }
    }

    private fun makeCard(entry: ToolCatalogEntry): MaterialCardView {
        val card = MaterialCardView(this).apply {
            cardElevation = 0f
            radius = dp(12).toFloat()
            setCardBackgroundColor(cardBg())
            if (eInk) {
                strokeWidth = dp(1)
                strokeColor = Color.BLACK
            }
            isClickable = true
            isFocusable = true
            contentDescription = entry.name
            setOnClickListener { openTool(entry) }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val icon = ImageView(this).apply {
            setImageResource(iconRes(entry.iconKey))
            imageTintList = ColorStateList.valueOf(iconTint())
            contentDescription = null
        }
        content.addView(icon, LinearLayout.LayoutParams(dp(26), dp(26)))
        content.addView(
            View(this),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f },
        )
        val name = TextView(this).apply {
            text = entry.name
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(fg())
            maxLines = 2
        }
        content.addView(name)
        card.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return card
    }

    private fun openTool(entry: ToolCatalogEntry) {
        startActivity(
            Intent(this, ToolsActivity::class.java)
                .putExtra(ToolsActivity.EXTRA_TOOL_NAME, entry.name),
        )
    }

    private fun iconRes(key: String): Int = when (key) {
        "functions" -> R.drawable.ic_tool_functions
        "casino" -> R.drawable.ic_tool_casino
        "pie_chart" -> R.drawable.ic_tool_pie_chart
        "layers" -> R.drawable.ic_tool_layers
        "rule" -> R.drawable.ic_tool_rule
        "show_chart" -> R.drawable.ic_tool_show_chart
        "balance" -> R.drawable.ic_tool_balance
        "bar_chart" -> R.drawable.ic_tool_bar_chart
        "area_chart" -> R.drawable.ic_tool_area_chart
        "groups" -> R.drawable.ic_tool_groups
        "palette" -> R.drawable.ic_tool_palette
        "swap_horiz" -> R.drawable.ic_tool_swap_horiz
        "circle" -> R.drawable.ic_tool_circle
        "view_in_ar" -> R.drawable.ic_tool_view_in_ar
        "search" -> R.drawable.ic_tool_search
        "timeline" -> R.drawable.ic_tool_timeline
        "gesture" -> R.drawable.ic_tool_gesture
        else -> R.drawable.ic_nav_tools
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        WindowAppearance.applySystemBars(this, AppThemes.prefersLightSystemBars(appTheme))
    }

    // ------------------------------------------------------------------ 配色（MD3 语义角色）

    private fun attrColor(attr: Int, fallback: Int): Int = runCatching {
        MaterialColors.getColor(window.decorView, attr, fallback)
    }.getOrDefault(fallback)

    private fun pageBg(): Int = if (eInk) Color.WHITE else attrColor(
        com.google.android.material.R.attr.colorSurface, 0xFFFEF7FF.toInt(),
    )

    private fun cardBg(): Int = if (eInk) Color.WHITE else attrColor(
        com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFFE7E0EC.toInt(),
    )

    private fun fieldBg(): Int = if (eInk) Color.WHITE else attrColor(
        com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFFECE6F0.toInt(),
    )

    private fun fg(): Int = if (eInk) Color.BLACK else attrColor(
        com.google.android.material.R.attr.colorOnSurface, 0xFF1D1B20.toInt(),
    )

    private fun secondaryFg(): Int = if (eInk) Color.BLACK else attrColor(
        com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF49454F.toInt(),
    )

    private fun iconTint(): Int = if (eInk) Color.BLACK else attrColor(
        com.google.android.material.R.attr.colorPrimary, 0xFF6750A4.toInt(),
    )

    private fun roundedBackground(fill: Int, corner: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = dp(corner).toFloat()
            if (eInk) setStroke(dp(1), Color.BLACK)
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)
            .toInt()
}
