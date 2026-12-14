package com.nonvioce.cal

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.ui.ChartColors
import com.nonvioce.cal.ui.ChartKind
import com.nonvioce.cal.ui.ChartSpec
import com.nonvioce.cal.ui.ChartView
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeBinomial
import com.nonvioce.cal.tools.computeChiSquare
import com.nonvioce.cal.tools.computeHistogram
import com.nonvioce.cal.tools.computeHypergeometric
import com.nonvioce.cal.tools.computeMixedVariance
import com.nonvioce.cal.tools.computeRegression
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.formatNumber
import com.nonvioce.cal.tools.parseInteger
import com.nonvioce.cal.tools.parseNumber
import com.nonvioce.cal.tools.parseNumberList

/**
 * 批次 2：7 个统计/分布工具的原生页面。
 *
 * 入口在 CalculatorActivity 的菜单（「工具」）。输入沿用 EditText 文本输入，
 * 结果区逐条列表 + Canvas 自绘图表（[ChartView]）。计算全部调用 [ToolCores]
 * 的纯 Kotlin 函数 —— 与 Dart 侧 core 同一套数值口径。
 */
class ToolsActivity : AppCompatActivity() {

    private var eInk = false
    private lateinit var root: LinearLayout
    private lateinit var toolSpinner: Spinner
    private lateinit var typeSpinner: Spinner
    private lateinit var fieldsHost: LinearLayout
    private lateinit var resultsHost: LinearLayout
    private lateinit var chartView: ChartView
    private val fields = mutableListOf<EditText>()

    private var currentTool = 0
    private var currentType = 0

    private data class FieldSpec(val label: String, val hint: String)

    private data class ToolUiResult(
        val rows: List<Pair<String, String>>,
        val chart: ChartSpec?,
    )

    private data class ToolSpec(
        val name: String,
        val fields: List<FieldSpec>,
        val compute: (List<String>, Int) -> ToolUiResult,
    )

    private val chartTypes = listOf("bar", "line", "pie", "radar")
    private val chartTypeNames = listOf("条形图", "折线图", "饼图", "雷达图")

    private val tools: List<ToolSpec> = listOf(
        ToolSpec(
            "直方图统计",
            listOf(
                FieldSpec("左端点 a", "如 0"),
                FieldSpec("组距 d", "如 1"),
                FieldSpec("各组频率（空格分隔）", "和为 1，如 0.2 0.5 0.3"),
                FieldSpec("百分位数（可选）", "如 3/4 或 0.75，留空不算"),
            ),
        ) { f, _ ->
            val a = parseNumber(f[0], "左端点 a")
            val d = parseNumber(f[1], "组距 d")
            val freq = parseNumberList(f[2], "各组频率")
            val pct = if (f[3].isBlank()) null else parseNumber(f[3], "百分位数")
            val r = computeHistogram(a, d, freq, pct)
            val rows = mutableListOf(
                "均值" to formatNumber(r.mean),
                "方差" to formatNumber(r.variance),
                "中位数" to formatNumber(r.median),
            )
            r.percentile?.let { rows.add("${f[3].trim()} 百分位数" to formatNumber(it)) }
            ToolUiResult(
                rows,
                ChartSpec(
                    kind = ChartKind.HISTOGRAM,
                    labels = r.edges.map { formatNumber(it) },
                    edges = r.edges,
                    heights = r.heights,
                ),
            )
        },
        ToolSpec(
            "线性回归",
            listOf(
                FieldSpec("x值", "用空格分隔多个值"),
                FieldSpec("y值", "用空格分隔多个值"),
            ),
        ) { f, _ ->
            val x = parseNumberList(f[0], "x值")
            val y = parseNumberList(f[1], "y值")
            val r = computeRegression(x, y)
            ToolUiResult(
                listOf(
                    "x 均值 x̄" to formatNumber(r.xMean),
                    "y 均值 ȳ" to formatNumber(r.yMean),
                    "Σ(x−x̄)²" to formatNumber(r.sxx),
                    "Σ(y−ȳ)²" to formatNumber(r.syy),
                    "Σ(x−x̄)(y−ȳ)" to formatNumber(r.sxy),
                    "相关系数 r" to formatNumber(r.r),
                    "斜率 b" to formatNumber(r.slope),
                    "截距 a" to formatNumber(r.intercept),
                    "残差平方和" to formatNumber(r.sse),
                    "决定系数 R²" to formatNumber(r.r2),
                ),
                ChartSpec(
                    kind = ChartKind.SCATTER,
                    points = r.points.map { it.x to it.y },
                    line = listOf(r.minX to r.lineStartY, r.maxX to r.lineEndY),
                ),
            )
        },
        ToolSpec(
            "卡方检验",
            listOf(
                FieldSpec("a", "第一行左"),
                FieldSpec("b", "第一行右"),
                FieldSpec("c", "第二行左"),
                FieldSpec("d", "第二行右"),
            ),
        ) { f, _ ->
            val r = computeChiSquare(
                parseNumber(f[0], "a"),
                parseNumber(f[1], "b"),
                parseNumber(f[2], "c"),
                parseNumber(f[3], "d"),
            )
            ToolUiResult(
                listOf("K²" to formatNumber(r.k2)),
                ChartSpec(
                    kind = ChartKind.STACKED,
                    proportions = r.proportions,
                ),
            )
        },
        ToolSpec(
            "混合方差",
            listOf(
                FieldSpec("各层样本量 nᵢ", "用空格分隔多个值"),
                FieldSpec("各层均值 mᵢ", "用空格分隔多个值"),
                FieldSpec("各层方差 vᵢ", "用空格分隔多个值"),
            ),
        ) { f, _ ->
            if (f[0].isBlank()) {
                throw ToolInputException("请至少填写一组数据（各层样本量、均值、方差都要填）")
            }
            val r = computeMixedVariance(
                parseNumberList(f[0], "各层样本量 nᵢ"),
                parseNumberList(f[1], "各层均值 mᵢ"),
                parseNumberList(f[2], "各层方差 vᵢ"),
            )
            ToolUiResult(
                listOf(
                    "总均值 μ" to formatNumber(r.mean),
                    "混合方差" to formatNumber(r.variance),
                ),
                null,
            )
        },
        ToolSpec(
            "统计图表绘制",
            listOf(
                FieldSpec("标签（空格分隔）", "如 A B C"),
                FieldSpec("数值（空格分隔）", "如 10 20 30"),
            ),
        ) { f, typeIndex ->
            val labelsRaw = splitTokens(f[0])
            val valueTokens = splitTokens(f[1])
            val type = chartTypes[typeIndex]
            val r = computeStatisticalCharts(
                type,
                List(valueTokens.size) { i ->
                    listOf(labelsRaw.getOrNull(i) ?: "", valueTokens[i])
                },
            )
            val kind = when (type) {
                "line" -> ChartKind.LINE
                "pie" -> ChartKind.PIE
                "radar" -> ChartKind.RADAR
                else -> ChartKind.BAR
            }
            ToolUiResult(
                r.values.indices.map { i ->
                    r.labels[i] to formatNumber(r.values[i])
                },
                ChartSpec(
                    kind = kind,
                    labels = r.labels,
                    values = r.values,
                ),
            )
        },
        ToolSpec(
            "二项分布",
            listOf(
                FieldSpec("n (试验次数)", "整数，如 4"),
                FieldSpec("p (成功概率)", "分数或小数，如 1/3"),
            ),
        ) { f, _ ->
            val r = computeBinomial(
                parseInteger(f[0], "n (试验次数)"),
                parseNumber(f[1], "p (成功概率)"),
            )
            binomialLikeResult(r)
        },
        ToolSpec(
            "超几何分布",
            listOf(
                FieldSpec("总数 N", "整数，如 10"),
                FieldSpec("满足条件数 M", "整数，如 4"),
                FieldSpec("抽取数 n", "整数，如 3"),
            ),
        ) { f, _ ->
            val r = computeHypergeometric(
                parseInteger(f[0], "总数 N"),
                parseInteger(f[1], "满足条件数 M"),
                parseInteger(f[2], "抽取数 n"),
            )
            binomialLikeResult(r)
        },
    )

    private fun binomialLikeResult(r: com.nonvioce.cal.tools.DiscreteDistributionResult): ToolUiResult {
        val rows = mutableListOf(
            "期望 EX" to formatNumber(r.mean),
            "方差 DX" to formatNumber(r.variance),
        )
        for (i in r.probabilities.indices) {
            rows.add("P(X = ${r.start + i})" to formatNumber(r.probabilities[i]))
        }
        return ToolUiResult(
            rows,
            ChartSpec(
                kind = ChartKind.BAR,
                labels = r.probabilities.indices.map { "${r.start + it}" },
                values = r.probabilities,
            ),
        )
    }

    private fun splitTokens(raw: String): List<String> =
        raw.trim().split(Regex("[\\s,，]+")).filter { it.isNotEmpty() }

    // ------------------------------------------------------------------ 生命周期

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        eInk = getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getBoolean("eInk", false)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorOf(
                com.google.android.material.R.attr.colorSurface,
                com.google.android.material.R.attr.colorBackground,
                if (eInk) Color.WHITE else 0xFFFEF7FF.toInt(),
            ))
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = "统计工具"
            setTitleTextColor(colorOnSurface())
            setBackgroundColor(colorSurface())
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationOnClickListener { finish() }
        }
        root.addView(toolbar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, actionBarSize(),
        ))

        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0,
        ).apply { weight = 1f })
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        scroll.addView(content, ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        toolSpinner = makeSpinner(tools.map { it.name })
        content.addView(toolSpinner)

        typeSpinner = makeSpinner(chartTypeNames)
        typeSpinner.visibility = android.view.View.GONE
        content.addView(typeSpinner)

        fieldsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(fieldsHost)

        val runButton = MaterialButton(this).apply {
            text = "计算"
            setTextColor(colorOf(
                com.google.android.material.R.attr.colorOnPrimary,
                com.google.android.material.R.attr.colorBackground,
                Color.WHITE,
            ))
            backgroundTintList = ColorStateList.valueOf(colorOf(
                com.google.android.material.R.attr.colorPrimary,
                com.google.android.material.R.attr.colorAccent,
                0xFF6750A4.toInt(),
            ))
            cornerRadius = dp(12)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            minHeight = dp(48)
            minWidth = 0
            setOnClickListener { run() }
        }
        content.addView(runButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) })

        resultsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(resultsHost)

        chartView = ChartView(this)
        content.addView(chartView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(280),
        ).apply { topMargin = dp(12) })

        toolSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            if (position != currentTool) {
                currentTool = position
                rebuildFields()
            }
            typeSpinner.visibility =
                if (currentTool == 4) {
                    android.view.View.VISIBLE
                } else {
                    android.view.View.GONE
                }
        }
        typeSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            currentType = position
        }

        applyInsets()
        rebuildFields()
    }

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    // ------------------------------------------------------------------ 动态表单

    private fun rebuildFields() {
        fieldsHost.removeAllViews()
        fields.clear()
        resultsHost.removeAllViews()
        chartView.visibility = android.view.View.GONE
        chartView.setChart(null, chartColors())

        val spec = tools[currentTool]
        for ((index, field) in spec.fields.withIndex()) {
            val label = TextView(this).apply {
                text = field.label
                textSize = 13f
                setTextColor(colorOnSurfaceVariant())
                setPadding(0, dp(10), 0, dp(2))
            }
            fieldsHost.addView(label)
            val edit = EditText(this).apply {
                hint = field.hint
                textSize = 15f
                inputType = InputType.TYPE_CLASS_TEXT
                setTextColor(colorOnSurface())
                setHintTextColor(colorOnSurfaceVariant())
                backgroundTintList = ColorStateList.valueOf(colorOf(
                    com.google.android.material.R.attr.colorPrimary,
                    com.google.android.material.R.attr.colorAccent,
                    0xFF6750A4.toInt(),
                ))
                setSingleLine(true)
                tag = "field_$index"
            }
            fieldsHost.addView(edit, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            fields.add(edit)
        }
        if (currentTool == 4) typeSpinner.visibility = android.view.View.VISIBLE
    }

    private fun run() {
        resultsHost.removeAllViews()
        val values = fields.map { it.text.toString() }
        try {
            val result = tools[currentTool].compute(values, currentType)
            for ((label, value) in result.rows) {
                val row = TextView(this).apply {
                    text = "$label = $value"
                    textSize = 15f
                    typeface = Typeface.MONOSPACE
                    setTextColor(colorOnSurface())
                    setPadding(0, dp(4), 0, dp(4))
                }
                resultsHost.addView(row)
            }
            chartView.visibility =
                if (result.chart == null) android.view.View.GONE else android.view.View.VISIBLE
            chartView.setChart(result.chart, chartColors())
        } catch (e: ToolInputException) {
            showError(e.message ?: "输入不合法")
        } catch (e: Exception) {
            showError(e.message ?: "计算出错")
        }
    }

    private fun showError(message: String) {
        val tv = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(colorOf(
                com.google.android.material.R.attr.colorError,
                com.google.android.material.R.attr.colorPrimary,
                0xFFB3261E.toInt(),
            ))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(colorOf(
                com.google.android.material.R.attr.colorErrorContainer,
                com.google.android.material.R.attr.colorSurfaceVariant,
                if (eInk) Color.WHITE else 0xFFF9DEDC.toInt(),
            ))
        }
        resultsHost.addView(tv, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) })
        chartView.visibility = android.view.View.GONE
        chartView.setChart(null, chartColors())
    }

    private fun makeSpinner(items: List<String>): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@ToolsActivity, android.R.layout.simple_spinner_item, items)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        setPadding(0, dp(4), 0, dp(4))
    }

    private class SimpleSelectionListener(
        private val onSelected: (Int) -> Unit,
    ) : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(
            parent: android.widget.AdapterView<*>?,
            view: android.view.View?,
            position: Int,
            id: Long,
        ) = onSelected(position)

        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
    }

    // ------------------------------------------------------------------ 配色（MD3 语义角色）

    private fun colorOf(attr: Int, fallbackAttr: Int, default: Int): Int {
        val fallback = runCatching {
            MaterialColors.getColor(window.decorView, fallbackAttr, default)
        }.getOrDefault(default)
        return runCatching {
            MaterialColors.getColor(window.decorView, attr, fallback)
        }.getOrDefault(fallback)
    }

    private fun colorSurface(): Int =
        if (eInk) Color.WHITE else colorOf(
            com.google.android.material.R.attr.colorSurface,
            com.google.android.material.R.attr.colorBackground,
            0xFFFEF7FF.toInt(),
        )

    private fun colorOnSurface(): Int =
        if (eInk) Color.BLACK else colorOf(
            com.google.android.material.R.attr.colorOnSurface,
            com.google.android.material.R.attr.colorForeground,
            0xFF1D1B20.toInt(),
        )

    private fun colorOnSurfaceVariant(): Int =
        if (eInk) 0xFF333333.toInt() else colorOf(
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            com.google.android.material.R.attr.colorOnSurface,
            0xFF49454F.toInt(),
        )

    private fun chartColors(): ChartColors {
        if (eInk) {
            return ChartColors(
                series = listOf(Color.BLACK, 0xFF555555.toInt(), 0xFF999999.toInt()),
                grid = 0xFFBDBDBD.toInt(),
                label = Color.BLACK,
                stroke = Color.BLACK,
                background = Color.WHITE,
                textOnSeries = listOf(Color.WHITE, Color.WHITE, Color.BLACK),
                eInk = true,
            )
        }
        val primary = colorOf(
            com.google.android.material.R.attr.colorPrimary,
            com.google.android.material.R.attr.colorAccent,
            0xFF6750A4.toInt(),
        )
        val tertiary = colorOf(
            com.google.android.material.R.attr.colorTertiary,
            com.google.android.material.R.attr.colorSecondary,
            0xFF7D5260.toInt(),
        )
        val secondary = colorOf(
            com.google.android.material.R.attr.colorSecondary,
            com.google.android.material.R.attr.colorPrimary,
            0xFF625B71.toInt(),
        )
        val onPrimary = colorOf(
            com.google.android.material.R.attr.colorOnPrimary,
            com.google.android.material.R.attr.colorBackground,
            Color.WHITE,
        )
        val onSecondary = colorOf(
            com.google.android.material.R.attr.colorOnSecondary,
            com.google.android.material.R.attr.colorBackground,
            Color.WHITE,
        )
        val onTertiary = colorOf(
            com.google.android.material.R.attr.colorOnTertiary,
            com.google.android.material.R.attr.colorBackground,
            Color.WHITE,
        )
        return ChartColors(
            series = listOf(primary, tertiary, secondary),
            grid = colorOf(
                com.google.android.material.R.attr.colorOutlineVariant,
                com.google.android.material.R.attr.colorOutline,
                0xFFCAC4D0.toInt(),
            ),
            label = colorOnSurfaceVariant(),
            stroke = primary,
            background = colorSurface(),
            textOnSeries = listOf(onPrimary, onTertiary, onSecondary),
            eInk = false,
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
