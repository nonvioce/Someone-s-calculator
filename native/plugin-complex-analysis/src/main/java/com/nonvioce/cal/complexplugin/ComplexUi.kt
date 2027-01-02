package com.nonvioce.cal.complexplugin

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

internal fun attrColor(context: Context, attr: Int, fallback: Int): Int {
    val tv = TypedValue()
    return if (context.theme.resolveAttribute(attr, tv, true)) {
        if (tv.resourceId != 0) context.getColor(tv.resourceId) else tv.data
    } else {
        fallback
    }
}

/** 取色：E-Ink 走白底黑字高对比，普通主题走宿主 MD3 语义色。 */
internal class ComplexTheme(private val context: Context, val eInk: Boolean) {
    val onSurface: Int = if (eInk) Color.BLACK else attrColor(
        context,
        com.google.android.material.R.attr.colorOnSurface,
        0xFF1D1B20.toInt(),
    )
    val onSurfaceVariant: Int = if (eInk) 0xFF333333.toInt() else attrColor(
        context,
        com.google.android.material.R.attr.colorOnSurfaceVariant,
        0xFF49454F.toInt(),
    )
    val primary: Int = if (eInk) Color.BLACK else attrColor(
        context,
        com.google.android.material.R.attr.colorPrimary,
        0xFF6750A4.toInt(),
    )
    val onPrimary: Int = if (eInk) Color.WHITE else attrColor(
        context,
        com.google.android.material.R.attr.colorOnPrimary,
        Color.WHITE,
    )
    val surface: Int = if (eInk) Color.WHITE else attrColor(
        context,
        com.google.android.material.R.attr.colorSurfaceVariant,
        0xFFE7E0EC.toInt(),
    )
    val outline: Int = if (eInk) Color.BLACK else attrColor(
        context,
        com.google.android.material.R.attr.colorOutline,
        0xFF79747E.toInt(),
    )
    val error: Int = if (eInk) Color.BLACK else attrColor(
        context,
        com.google.android.material.R.attr.colorError,
        0xFFB3261E.toInt(),
    )
}

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** 通用工具页骨架：标题 + 副标题 + 纵向内容区。 */
internal open class ComplexPageScaffold(
    val hostContext: Context,
    title: String,
    subtitle: String,
    eInk: Boolean,
) : ScrollView(hostContext) {
    val eInk: Boolean = eInk
    val theme = ComplexTheme(hostContext, eInk)
    val content = LinearLayout(hostContext)

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(hostContext.dp(20), hostContext.dp(12), hostContext.dp(20), hostContext.dp(28))
        addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addTitle(title)
        addHint(subtitle)
    }

    fun addTitle(text: String) {
        content.addView(
            TextView(hostContext).apply {
                this.text = text
                textSize = 18f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(theme.onSurface)
            },
        )
    }

    fun addHint(text: String) {
        content.addView(
            TextView(hostContext).apply {
                this.text = text
                textSize = 13f
                setTextColor(theme.onSurfaceVariant)
                setPadding(0, hostContext.dp(4), 0, hostContext.dp(10))
            },
        )
    }

    fun addSectionTitle(text: String) {
        content.addView(
            TextView(hostContext).apply {
                this.text = text
                textSize = 14f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(theme.onSurface)
                setPadding(0, hostContext.dp(10), 0, hostContext.dp(4))
            },
        )
    }

    fun labelFor(text: String): TextView = TextView(hostContext).apply {
        this.text = text
        textSize = 13f
        setTextColor(theme.onSurfaceVariant)
        setPadding(0, hostContext.dp(6), 0, hostContext.dp(2))
    }

    fun editText(hint: String, initial: String): EditText = EditText(hostContext).apply {
        this.hint = hint
        setText(initial)
        textSize = 15f
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextColor(theme.onSurface)
        setHintTextColor(theme.onSurfaceVariant)
    }

    fun field(label: String, hint: String, initial: String): EditText {
        content.addView(labelFor(label))
        return editText(hint, initial).also { content.addView(it) }
    }

    fun actionButton(text: String, onClick: () -> Unit): Button = Button(hostContext).apply {
        this.text = text
        textSize = 14f
        isAllCaps = false
        setTextColor(if (eInk) Color.WHITE else theme.onPrimary)
        backgroundTintList = ColorStateList.valueOf(theme.primary)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = hostContext.dp(10) }
    }

    fun presetRow(presets: List<Pair<String, () -> Unit>>): HorizontalScrollView {
        val row = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, hostContext.dp(4), 0, hostContext.dp(4))
        }
        for ((name, action) in presets) {
            val button = Button(hostContext).apply {
                text = name
                textSize = 12f
                isAllCaps = false
                setTextColor(theme.onSurface)
                backgroundTintList = ColorStateList.valueOf(theme.surface)
                setOnClickListener { action() }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = hostContext.dp(8) }
            }
            row.addView(button)
        }
        return HorizontalScrollView(hostContext).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** 公式显示统一走宿主 createFormulaView；宿主不可用/失败时退回 TextView。 */
    fun formulaView(plain: String, fontSizeSp: Float = 18f): View {
        val host = ComplexEval.host
        if (host != null) {
            try {
                return host.createFormulaView(hostContext, plain, plain, fontSizeSp)
            } catch (_: Throwable) {
                // 落到纯文本
            }
        }
        return TextView(hostContext).apply {
            text = plain
            textSize = fontSizeSp
            setTextColor(theme.onSurface)
            setPadding(0, hostContext.dp(4), 0, hostContext.dp(4))
        }
    }

    fun addFormula(plain: String, fontSizeSp: Float = 18f) {
        content.addView(formulaView(plain, fontSizeSp))
    }

    fun addBodyText(text: String, color: Int = theme.onSurface) {
        content.addView(
            TextView(hostContext).apply {
                this.text = text
                textSize = 14f
                setTextColor(color)
                setPadding(0, hostContext.dp(3), 0, hostContext.dp(3))
            },
        )
    }

    fun addError(text: String) {
        addBodyText("错误：$text", theme.error)
    }

    fun clearContainer(container: LinearLayout) {
        container.removeAllViews()
    }
}

/** 四种围道的输入组件：Spinner + 各类型字段组。 */
internal class ContourEditor(
    private val scaffold: ComplexPageScaffold,
    initial: Contour,
    private val onKindChanged: () -> Unit = {},
) {
    private val ctx = scaffold.hostContext
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
    }
    private val spinner: Spinner
    private val groups = mutableListOf<LinearLayout>()

    val circleZ0: EditText
    val circleR: EditText
    val segA: EditText
    val segB: EditText
    val rectZ0: EditText
    val rectW: EditText
    val rectH: EditText
    val customZt: EditText
    val customA: EditText
    val customB: EditText

    init {
        scaffold.content.addView(scaffold.labelFor("围道类型"))
        spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(
                ctx,
                android.R.layout.simple_spinner_item,
                listOf("圆形", "线段", "矩形", "自定义参数化"),
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    showGroup(position)
                    onKindChanged()
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
        }
        scaffold.content.addView(spinner)

        fun group(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        fun fieldIn(g: LinearLayout, label: String, hint: String, initial: String): EditText {
            g.addView(scaffold.labelFor(label))
            val e = scaffold.editText(hint, initial)
            g.addView(e)
            return e
        }

        val gCircle = group()
        circleZ0 = fieldIn(gCircle, "圆心 z0（复数）", "如 0 或 i", "0")
        circleR = fieldIn(gCircle, "半径 R（正实数）", "如 1/2 或 2", "1/2")
        groups.add(gCircle)

        val gSeg = group()
        segA = fieldIn(gSeg, "起点 A（复数）", "如 0", "0")
        segB = fieldIn(gSeg, "终点 B（复数）", "如 1+i", "1+i")
        groups.add(gSeg)

        val gRect = group()
        rectZ0 = fieldIn(gRect, "左下角 z0（复数）", "如 -1-i", "-1-i")
        rectW = fieldIn(gRect, "宽 w（实数）", "如 2", "2")
        rectH = fieldIn(gRect, "高 h（实数）", "如 2", "2")
        groups.add(gRect)

        val gCustom = group()
        customZt = fieldIn(gCustom, "参数方程 z(t)", "含 t 与 i，如 exp(i*t)", "exp(i*t)")
        customA = fieldIn(gCustom, "t 从 a", "如 0", "0")
        customB = fieldIn(gCustom, "t 到 b", "如 2*pi", "2*pi")
        groups.add(gCustom)

        for (g in groups) {
            scaffold.content.addView(g)
        }
        // root 仅作为容器句柄；实际控件已直接挂到页面 content。
        setContour(initial)
    }

    private fun showGroup(index: Int) {
        for (i in groups.indices) {
            groups[i].visibility = if (i == index) View.VISIBLE else View.GONE
        }
    }

    fun selectedKind(): Int = spinner.selectedItemPosition.coerceAtLeast(0)

    fun setContour(contour: Contour) {
        when (contour) {
            is Contour.Circle -> {
                spinner.setSelection(0)
                circleZ0.setText(contour.z0)
                circleR.setText(contour.r)
            }
            is Contour.Segment -> {
                spinner.setSelection(1)
                segA.setText(contour.a)
                segB.setText(contour.b)
            }
            is Contour.Rectangle -> {
                spinner.setSelection(2)
                rectZ0.setText(contour.z0)
                rectW.setText(contour.w)
                rectH.setText(contour.h)
            }
            is Contour.Custom -> {
                spinner.setSelection(3)
                customZt.setText(contour.zt)
                customA.setText(contour.a)
                customB.setText(contour.b)
            }
        }
        showGroup(selectedKind())
    }

    fun readContour(): Contour = when (selectedKind()) {
        0 -> Contour.Circle(
            cleanComplexExpr(circleZ0.text.toString(), "圆心 z0"),
            cleanComplexExpr(circleR.text.toString(), "半径 R"),
        )
        1 -> Contour.Segment(
            cleanComplexExpr(segA.text.toString(), "起点 A"),
            cleanComplexExpr(segB.text.toString(), "终点 B"),
        )
        2 -> Contour.Rectangle(
            cleanComplexExpr(rectZ0.text.toString(), "左下角 z0"),
            cleanComplexExpr(rectW.text.toString(), "宽 w"),
            cleanComplexExpr(rectH.text.toString(), "高 h"),
        )
        else -> Contour.Custom(
            cleanComplexExpr(customZt.text.toString(), "参数方程 z(t)"),
            cleanComplexExpr(customA.text.toString(), "t 的起点 a"),
            cleanComplexExpr(customB.text.toString(), "t 的终点 b"),
        )
    }
}

internal fun hostEInk(): Boolean = runCatching { ComplexEval.host?.isEInk() == true }.getOrDefault(false)

internal fun hostApproxDigits(): Int =
    runCatching { ComplexEval.host?.approxDigits() ?: 10 }.getOrDefault(10).coerceIn(0, 15)
