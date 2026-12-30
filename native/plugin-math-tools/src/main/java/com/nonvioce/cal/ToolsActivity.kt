package com.nonvioce.cal.mathplugin

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Parcelable
import android.view.View
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.util.TypedValue
import android.view.inputmethod.EditorInfo
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.nonvioce.cal.tools.CoalescingTaskRunner
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.ToolHints
import com.nonvioce.cal.tools.ToolRow
import com.nonvioce.cal.tools.ToolChartData
import com.nonvioce.cal.tools.computeBinomialRows
import com.nonvioce.cal.tools.computeChiSquareRows
import com.nonvioce.cal.tools.computeHistogramRows
import com.nonvioce.cal.tools.computeHypergeometricRows
import com.nonvioce.cal.tools.computeMixedVarianceRows
import com.nonvioce.cal.tools.computeRegressionRows
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.ExactApproxFormatter
import com.nonvioce.cal.tools.FUNCTION_PLOT_LABEL
import com.nonvioce.cal.tools.PARAMETRIC_PLOT_LABEL
import com.nonvioce.cal.tools.PARAMETRIC_PRESETS
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeCircleEquationRows
import com.nonvioce.cal.tools.computeConvolutionRowsFlat
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeCycleColoringRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import com.nonvioce.cal.tools.computeSymmetryRows
import com.nonvioce.cal.tools.computeVectorNormalRows
import com.nonvioce.cal.tools.functionPlotFailureRows
import com.nonvioce.cal.tools.GiacMath
import com.nonvioce.cal.tools.parametricEquationText
import com.nonvioce.cal.tools.parseNumber
import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.requireAnyPlotted
import com.google.android.material.slider.RangeSlider

/** 批次 85：数字键盘仍允许的数学字符（√、π 可用键面符号输入，提交前归一化）。 */
private const val MATH_INPUT_CHARS =
    "0123456789./+-()^√π×÷−* ,abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ%=_"

/** 数字键盘 + 自定义字符集：inputType 仍是 number 类（小数/负号），但放行分数/括号/√/π 等输入。 */
private class MathDigitsKeyListener : DigitsKeyListener() {
    override fun getInputType(): Int =
        InputType.TYPE_CLASS_NUMBER or
            InputType.TYPE_NUMBER_FLAG_DECIMAL or
            InputType.TYPE_NUMBER_FLAG_SIGNED

    override fun getAcceptedChars(): CharArray = MATH_INPUT_CHARS.toCharArray()
}

/**
 * 批次 2：7 个统计/分布工具的原生页面。
 *
 * 入口在 CalculatorActivity 的菜单（「工具」）。输入沿用 EditText 文本输入，
 * 结果区逐条列表 + Canvas 自绘图表（[ChartView]）。计算全部调用 [ToolCores]
 * 的纯 Kotlin 函数 —— 与 Dart 侧 core 同一套数值口径。
 */
class MathToolsPageView(
    private val hostContext: Context,
    private val requestedToolName: String?,
) : LinearLayout(hostContext) {

    private var eInk = false
    /** 批次 79：近似位数跟宿主设置（默认 10）；旧宿主/单测回退 10。 */
    private var approxDigits = 10
    private lateinit var root: LinearLayout
    private lateinit var typeSpinner: Spinner
    private lateinit var curveSpinner: Spinner
    private lateinit var fieldsHost: LinearLayout
    private lateinit var resultsHost: LinearLayout
    private lateinit var chartLabel: TextView
    private val chartRowViews = mutableListOf<LinearLayout>()
    private lateinit var chartView: ChartView
    private lateinit var plotView: PlotView
    private val fields = mutableListOf<EditText>()
    private val taskRunner = CoalescingTaskRunner("tools-worker")
    private lateinit var contentRoot: LinearLayout
    private lateinit var runButton: MaterialButton
    private var busy = false


    // 卷积分布列：X/Y 两组逐行「取值 / 概率」输入（可增删）。
    private data class ConvRowUi(
        val rowView: LinearLayout,
        val valueEdit: EditText,
        val probEdit: EditText,
    )
    private val convXRows = mutableListOf<ConvRowUi>()
    private val convYRows = mutableListOf<ConvRowUi>()
    private lateinit var convXHost: LinearLayout
    private lateinit var convYHost: LinearLayout

    // 函数图像绘制：1–5 个函数表达式 + 横/纵轴范围滑条。
    private val plotFnRows = mutableListOf<LinearLayout>()
    private var plotXMin = -10.0
    private var plotXMax = 10.0
    private var plotYMin = -10.0
    private var plotYMax = 10.0
    private var plotXRangeText: TextView? = null
    private var plotYRangeText: TextView? = null
    private var restoredChartRows = 0
    private var restoredConvX: List<String>? = null
    private var restoredConvY: List<String>? = null
    private var restoredPlotFnRows = 0
    private var restoredPlotRanges = false

    private var currentTool = 0
    private var currentType = 0
    private var requestSeq = 0

    /** 折线图曲线类型（对齐 Dart：默认光滑曲线）。 */
    private var lineCurved = true

    /** 线性回归散点图是否显示回归直线（批次 25：可取消/恢复；默认显示，对齐 Dart 始终显示）。 */
    private var regressionShowLine = true
    private lateinit var regressionLineSwitch: MaterialSwitch

    /** [sameRow] = true 表示与上一个字段并排（同一行），用于成对/矩阵/三点坐标输入。 */
    private data class FieldSpec(
        val label: String,
        val hint: String = "",
        val sameRow: Boolean = false,
    )

    private data class ToolUiResult(
        val rows: List<ToolRow>,
        val chart: ChartSpec?,
        val plot: PlotSpec? = null,
        /** 图表卡片标题（Dart `ToolChart` 的 label）。 */
        val chartLabel: String? = null,
    )

    private data class ToolSpec(
        val name: String,
        val fields: List<FieldSpec>,
        val modeFields: List<List<FieldSpec>>?,
        val compute: (List<String>, Int) -> ToolUiResult,
    ) {
        constructor(
            name: String,
            fields: List<FieldSpec>,
            compute: (List<String>, Int) -> ToolUiResult,
        ) : this(name, fields, null, compute)
    }

    private val chartTypes = listOf("bar", "line", "pie", "radar")
    private val chartTypeNames = listOf("条形图", "折线图", "饼图", "雷达图")
    private val symmetryModes = listOf("点关于直线对称", "直线关于点对称", "直线关于直线对称")

    /** 对称变换三种模式的输入缓存：切模式不丢已填内容（对齐 Dart 表单按模式保留）。 */
    private val symmetryCache = arrayOfNulls<List<String>>(symmetryModes.size)
    private val symmetryModeFields = listOf(
        listOf(
            FieldSpec("点 x", "如 1/2"),
            FieldSpec("点 y", "如 1/2", sameRow = true),
            FieldSpec("直线 A", "如 1"),
            FieldSpec("直线 B", "如 1", sameRow = true),
            FieldSpec("直线 C", "如 1", sameRow = true),
        ),
        listOf(
            FieldSpec("直线 A", "如 1"),
            FieldSpec("直线 B", "如 1", sameRow = true),
            FieldSpec("直线 C", "如 1", sameRow = true),
            FieldSpec("点 x", "如 1/2"),
            FieldSpec("点 y", "如 1/2", sameRow = true),
        ),
        listOf(
            FieldSpec("原直线 A", "如 1"),
            FieldSpec("原直线 B", "如 1", sameRow = true),
            FieldSpec("原直线 C", "如 1", sameRow = true),
            FieldSpec("对称轴 A", "如 1"),
            FieldSpec("对称轴 B", "如 1", sameRow = true),
            FieldSpec("对称轴 C", "如 1", sameRow = true),
        ),
    )

    private val plotDefaults = mapOf(
        "二分法求根" to listOf("x^3 - x - 2", "1", "2", "0.0001", "100"),
        "参数方程绘图" to listOf("cos(t)", "sin(t)", "0", "6.3", "0.1"),
    )

    private val autoRunToolNames = setOf(
        "统计图表",
        "二分法求根",
        "函数图像绘制",
        "参数方程绘图",
    )

    private fun autoRuns(index: Int): Boolean =
        tools.getOrNull(index)?.name in autoRunToolNames

    private val tools: List<ToolSpec> = listOf(
        ToolSpec(
            "直方图统计",
            listOf(
                FieldSpec("左端点 a", "如 0"),
                FieldSpec("组距 d", "如 1"),
                FieldSpec("各组频率（空格分隔）", "和为 1"),
                FieldSpec("百分位数（可选）", "如 3/4"),
            ),
        ) { f, _ ->
            // 批次 66：页面精确/近似行与图表高度/边界统一由 Giac 计算。
            val page = computeHistogramRows(f, approxDigits)
            val fTokens = splitTokens(f[2])
            val aRaw = f[0].trim()
            val dRaw = f[1].trim()
            val fExpr = "{" + fTokens.joinToString(", ") + "}"
            val chartData = ToolChartData.histogramChartData(
                aRaw, dRaw, fExpr, emptyList(), emptyList(),
            )
            val edgeLabels = page.edgeLabels.takeIf { it.size == chartData.edges.size }
                ?: emptyList()
            ToolUiResult(
                page.rows,
                ChartSpec(
                    kind = ChartKind.HISTOGRAM,
                    labels = edgeLabels,
                    edges = chartData.edges,
                    heights = chartData.heights,
                ),
                chartLabel = "直方图",
            )
        },
        ToolSpec(
            "线性回归",
            listOf(
                FieldSpec("x值", "空格分隔"),
                FieldSpec("y值", "空格分隔"),
            ),
        ) { f, _ ->
            // Dart 先数个数再解析，错误文案不能先被 parseNumberList 的空栏文案抢走。
            val xTokens = splitTokens(f[0])
            val yTokens = splitTokens(f[1])
            if (xTokens.isEmpty() || yTokens.isEmpty()) {
                throw ToolInputException("请输入 x 和 y 的数据")
            }
            if (xTokens.size != yTokens.size) {
                throw ToolInputException(
                    "x 和 y 的个数必须一致（现在是 ${xTokens.size} 和 ${yTokens.size}）",
                )
            }
            // 统计量走 Giac 表达式；散点/回归线端点数值统一经 evalf(expr, digits) 近似。
            val rows = computeRegressionRows(f, approxDigits)
            val xList = "{" + xTokens.joinToString(", ") + "}"
            val yList = "{" + yTokens.joinToString(", ") + "}"
            // 批次 93：不再用 runCatching 静默吞掉图表异常（原先分数输入会静默丢图且无任何提示）。
            val chart = ToolChartData.regressionChartData(xList, yList, approxDigits)?.let { data ->
                ChartSpec(
                    kind = ChartKind.SCATTER,
                    points = data.points,
                    line = data.line,
                    showRegressionLine = regressionShowLine,
                )
            }
            ToolUiResult(
                rows,
                chart,
                chartLabel = "散点与回归直线",
            )
        },
        ToolSpec(
            "卡方检验",
            listOf(
                FieldSpec("a", "左上"),
                FieldSpec("b", "右上", sameRow = true),
                FieldSpec("c", "左下"),
                FieldSpec("d", "右下", sameRow = true),
            ),
        ) { f, _ ->
            // 对齐 Dart `_need`：空着或填了多个值都直接报中文错。
            for ((index, label) in listOf("a", "b", "c", "d").withIndex()) {
                val count = splitTokens(f[index]).size
                if (count == 0) throw ToolInputException("请填写「$label」")
                if (count > 1) throw ToolInputException("「$label」只能填一个数")
            }
            val rows = computeChiSquareRows(f, approxDigits)
            // 各组比例经 Giac evalf 取数。
            val chart = runCatching {
                val proportions = ToolChartData.chiSquareProportions(
                    f[0].trim(), f[1].trim(), f[2].trim(), f[3].trim(),
                ) ?: return@runCatching null
                ChartSpec(
                    kind = ChartKind.STACKED,
                    proportions = proportions,
                )
            }.getOrNull()
            ToolUiResult(rows, chart, chartLabel = "各组比例")
        },
        ToolSpec(
            "混合方差",
            listOf(
                FieldSpec("各层样本量 nᵢ", "空格分隔"),
                FieldSpec("各层均值 mᵢ", "空格分隔"),
                FieldSpec("各层方差 vᵢ", "空格分隔"),
            ),
        ) { f, _ ->
            val nTokens = splitTokens(f[0])
            val mTokens = splitTokens(f[1])
            val vTokens = splitTokens(f[2])
            if (nTokens.isEmpty()) {
                throw ToolInputException("请至少填写一组数据（各层样本量、均值、方差都要填）")
            }
            if (nTokens.size != mTokens.size || nTokens.size != vTokens.size) {
                throw ToolInputException(
                    "三组数据的个数必须一致（现在是 ${nTokens.size}、${mTokens.size}、${vTokens.size}）",
                )
            }
            val rows = computeMixedVarianceRows(f, approxDigits)
            ToolUiResult(rows, null)
        },
        ToolSpec(
            // 输入是逐行的「标签 / 数值」，由 buildChartRows 现场建（对齐 Dart 的增删行）。
            "统计图表",
            emptyList(),
        ) { f, typeIndex ->
            if (f.size % 2 != 0) throw ToolInputException("数据行不完整，请重试")
            val rows = f.chunked(2).map { pair ->
                listOf(pair.getOrElse(0) { "" }, pair.getOrElse(1) { "" })
            }
            val type = chartTypes[typeIndex]
            val r = computeStatisticalCharts(type, rows)
            val kind = when (type) {
                "line" -> ChartKind.LINE
                "pie" -> ChartKind.PIE
                "radar" -> ChartKind.RADAR
                else -> ChartKind.BAR
            }
            // Dart 这一页只有图表（没有文字结果行）。
            ToolUiResult(
                emptyList(),
                ChartSpec(
                    kind = kind,
                    labels = r.labels,
                    values = r.values,
                    curved = type == "line" && lineCurved,
                ),
                chartLabel = chartTypeNames[typeIndex],
            )
        },
        ToolSpec(
            "二项分布",
            listOf(
                FieldSpec("n (试验次数)", "如 4"),
                FieldSpec("p (成功概率)", "如 1/3"),
            ),
        ) { f, _ ->
            val nText = f[0].trim()
            val n = nText.toIntOrNull()
            if (n == null || n < 0) {
                throw ToolInputException("试验次数 n 必须是非负整数，现在是「$nText」")
            }
            if (n > 100000) {
                throw ToolInputException("试验次数 n 过大（上限 100000）")
            }
            if (f[1].isBlank()) throw ToolInputException("请填写成功概率 p")
            val pRaw = f[1].trim()
            // 批次 93：与统计图表同口径——引擎错误（超时/内核卡死）原样透传，只有语法错误才报范围提示。
            val pVal = try {
                parseNumber(pRaw, "成功概率 p")
            } catch (e: ToolInputException) {
                throw if (e.message?.startsWith("「成功概率 p」") == true) {
                    ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
                } else {
                    e
                }
            }
            if (pVal < 0.0 || pVal > 1.0) {
                throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
            }
            val result = computeBinomialRows(f, approxDigits)
            val chart = if (result.total <= result.shown &&
                result.chartProbabilities.size == result.shown
            ) {
                ChartSpec(
                    kind = ChartKind.BAR,
                    labels = List(result.shown) { "${result.start + it}" },
                    values = result.chartProbabilities,
                )
            } else {
                null
            }
            ToolUiResult(result.rows, chart, chartLabel = "概率分布")
        },
        ToolSpec(
            "超几何分布",
            listOf(
                FieldSpec("总数 N", "如 10"),
                FieldSpec("满足条件数 M", "如 4"),
                FieldSpec("抽取数 n", "如 3"),
            ),
        ) { f, _ ->
            val totalText = f[0].trim()
            val goodText = f[1].trim()
            val drawText = f[2].trim()
            val total = totalText.toIntOrNull()
            val good = goodText.toIntOrNull()
            val draw = drawText.toIntOrNull()
            if (total == null || good == null || draw == null) {
                throw ToolInputException("总数 N、满足条件数 M、抽取数 n 都必须是整数")
            }
            if (total <= 1) {
                throw ToolInputException("总数 N 必须大于 1（方差公式要除以 N-1）")
            }
            if (total > 100000) throw ToolInputException("总数 N 过大（上限 100000）")
            if (good < 0 || good > total) {
                throw ToolInputException("满足条件数 M 必须在 0 到 N 之间（现在是 $good，N = $total）")
            }
            if (draw < 0 || draw > total) {
                throw ToolInputException("抽取数 n 必须在 0 到 N 之间（现在是 $draw，N = $total）")
            }
            val result = computeHypergeometricRows(f, approxDigits)
            val chart = if (result.total <= result.shown &&
                result.chartProbabilities.size == result.shown
            ) {
                ChartSpec(
                    kind = ChartKind.BAR,
                    labels = List(result.shown) { "${result.start + it}" },
                    values = result.chartProbabilities,
                )
            } else {
                null
            }
            ToolUiResult(result.rows, chart, chartLabel = "概率分布")
        },
        ToolSpec(
            "二分法求根",
            listOf(
                FieldSpec("函数 f(x)", "如 x^3-x-2"),
                FieldSpec("区间左端点 a", "如 1"),
                FieldSpec("区间右端点 b", "如 2"),
                FieldSpec("精度 tolerance", "如 0.0001"),
                FieldSpec("最大迭代次数", "如 100"),
            ),
        ) { f, _ ->
            ToolUiResult(computeBisectionRows(f), null)
        },
        ToolSpec(
            "三点法向量",
            listOf(
                FieldSpec("点 A 的 x", "如 2/3"),
                FieldSpec("点 A 的 y", "如 2/3", sameRow = true),
                FieldSpec("点 A 的 z", "如 2/3", sameRow = true),
                FieldSpec("点 B 的 x", "如 2/3"),
                FieldSpec("点 B 的 y", "如 2/3", sameRow = true),
                FieldSpec("点 B 的 z", "如 2/3", sameRow = true),
                FieldSpec("点 C 的 x", "如 2/3"),
                FieldSpec("点 C 的 y", "如 2/3", sameRow = true),
                FieldSpec("点 C 的 z", "如 2/3", sameRow = true),
            ),
        ) { f, _ ->
            ToolUiResult(computeVectorNormalRows(f), null)
        },
        ToolSpec(
            "卷积分布列",
            emptyList(),
        ) { _, _ ->
            throw ToolInputException("卷积分布列使用逐行输入")
        },
        ToolSpec(
            "圆的方程",
            listOf(
                FieldSpec("点1 x", "如 1/2"),
                FieldSpec("点1 y", "如 1/2", sameRow = true),
                FieldSpec("点2 x", "如 1/2"),
                FieldSpec("点2 y", "如 1/2", sameRow = true),
                FieldSpec("点3 x", "如 1/2"),
                FieldSpec("点3 y", "如 1/2", sameRow = true),
            ),
        ) { f, _ ->
            ToolUiResult(computeCircleEquationRows(f, approxDigits), null)
        },
        ToolSpec(
            "对称变换",
            symmetryModeFields[0],
            symmetryModeFields,
            { f, mode ->
                ToolUiResult(computeSymmetryRows(f, mode, approxDigits), null)
            },
        ),
        ToolSpec(
            "n 边形染色",
            listOf(
                FieldSpec("n (边数)", "整数≥3"),
                FieldSpec("k (颜色数)", "正整数"),
            ),
        ) { f, _ ->
            ToolUiResult(computeCycleColoringRows(f, approxDigits), null)
        },
        ToolSpec(
            "分组分配",
            listOf(
                FieldSpec("n (人数)", "正整数"),
                FieldSpec("k (组数)", "正整数"),
            ),
        ) { f, _ ->
            ToolUiResult(computeGroupAllocationRows(f, approxDigits), null)
        },
        ToolSpec(
            "错位相减法",
            listOf(
                FieldSpec("a (系数)", "如 1/2"),
                FieldSpec("b (常数)", "如 1/2"),
                FieldSpec("q (公比)", "如 1/2"),
                FieldSpec("m (指数偏移)", "如 1"),
            ),
        ) { f, _ ->
            ToolUiResult(computeCuoWeiRows(f, approxDigits), null)
        },
        ToolSpec(
            "函数图像绘制",
            emptyList(),
        ) { _, _ ->
            throw ToolInputException("函数图像绘制使用异步采样")
        },
        ToolSpec(
            "参数方程绘图",
            listOf(
                FieldSpec("x = f(t)", "如 cos(t)"),
                FieldSpec("y = g(t)", "如 sin(t)"),
                FieldSpec("t 最小值", "如 0"),
                FieldSpec("t 最大值", "如 6.3"),
                FieldSpec("步长", "如 0.1"),
            ),
        ) { _, _ ->
            throw ToolInputException("参数方程绘图使用异步采样")
        },
    )

    private fun splitTokens(raw: String): List<String> =
        raw.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }

    private fun rowsOf(vararg pairs: Pair<String, String>): List<ToolRow> =
        pairs.map { ToolRow(it.first, it.second) }

    /**
     * 精确值 + 近似值两行；数值相同只留一行（对应 Dart `exactAndApprox`，精确行带 TeX）。
     * 分布表的 `withApprox` 拼接与所有页面级表达式在 `tools/ToolPages.kt`。
     */
    private fun exactRows(label: String, expr: String): List<ToolRow> =
        ExactApproxFormatter.richRowsFor(label, expr, approxDigits)

    // ------------------------------------------------------------------ 生命周期

    init {
        orientation = LinearLayout.VERTICAL
        // 批次 92：首次建 UI 不自动计算；等框架的 onRestoreInstanceState（若有存档）重建后再算一次，
        // 避免「先按默认输入算一遍、再按存档算一遍」的双重求值。
        initPage(null, runAuto = false)
    }

    /** 首次自动计算（无存档时由 onAttachedToWindow 触发；有存档时由 onRestoreInstanceState 接管）。 */
    private val autoRunTask = Runnable { if (!stateRestored && autoRuns(currentTool)) run() }
    private var stateRestored = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 批次 93：detach 时 taskRunner 已 close（线程退出），重新 attach 必须重开，
        // 否则「计算」会永久卡在「计算中…」；同时复位状态标记，让自动计算能再次触发。
        taskRunner.reopen()
        post(autoRunTask)
    }

    private fun initPage(savedInstanceState: Bundle? = null, runAuto: Boolean = true) {
        // 批次 79（API 2）：跟随宿主设置（近似位数默认 10、E-Ink 主题）；旧宿主保底。
        approxDigits = (PluginEval.host?.approxDigits() ?: 10).coerceIn(0, 15)
        eInk = PluginEval.host?.isEInk() ?: false
        root = this
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(colorSurface())

        // 批次 14：工具只从 ToolsHomeActivity 的卡片进入（Intent EXTRA_TOOL_NAME），
        // 本页不再提供「切换工具」下拉；顶栏直接显示当前工具名。
        currentTool = requestedToolName?.let { name ->
            tools.indexOfFirst { it.name == name }.takeIf { it >= 0 }
        } ?: 0
        currentTool = currentTool.coerceIn(0, tools.lastIndex)

        val scroll = ScrollView(hostContext).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0,
        ).apply { weight = 1f })
        val content = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        contentRoot = content
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        typeSpinner = makeSpinner(chartTypeNames)
        typeSpinner.visibility = android.view.View.GONE
        content.addView(typeSpinner)

        // 折线图的曲线类型（对应 Dart 的「直线 / 光滑曲线」ChoiceChip）。
        curveSpinner = makeSpinner(listOf("直线", "光滑曲线"))
        curveSpinner.setSelection(1)
        curveSpinner.visibility = android.view.View.GONE
        content.addView(curveSpinner)

        fieldsHost = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
        content.addView(fieldsHost)

        regressionLineSwitch = MaterialSwitch(hostContext).apply {
            text = "显示回归直线"
            textSize = 15f
            setTextColor(colorOnSurface())
            isChecked = regressionShowLine
            setOnCheckedChangeListener { _, checked ->
                if (checked != regressionShowLine) {
                    regressionShowLine = checked
                    if (tools.getOrNull(currentTool)?.name == "线性回归") run()
                }
            }
        }
        regressionLineSwitch.visibility = android.view.View.GONE
        content.addView(
            regressionLineSwitch,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) },
        )

        runButton = actionButton("计算") { run() }.apply {
            cornerRadius = dp(12)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        content.addView(runButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) })

        resultsHost = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
        content.addView(resultsHost)

        chartLabel = TextView(hostContext).apply {
            textSize = 13f
            setTextColor(colorOnSurfaceVariant())
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        content.addView(chartLabel)

        chartView = ChartView(hostContext)
        content.addView(chartView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(280),
        ).apply { topMargin = dp(12) })

        plotView = PlotView(hostContext)
        plotView.visibility = android.view.View.GONE
        content.addView(plotView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(360),
        ).apply { topMargin = dp(12) })

        val savedFields = savedInstanceState?.getStringArrayList(KEY_FIELDS)
        val typeCount = modeLabels(currentTool)?.size ?: 1
        currentType = (savedInstanceState?.getInt(KEY_TYPE, 0) ?: 0)
            .coerceIn(0, maxOf(0, typeCount - 1))

        typeSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            if (position != currentType) {
                val isSymmetry = isToolName("对称变换")
                if (isSymmetry) {
                    symmetryCache[currentType.coerceIn(0, symmetryCache.size - 1)] =
                        fields.map { it.text.toString() }
                }
                currentType = position
                requestSeq++
                if (isSymmetry) {
                    rebuildFields()
                    restoreSymmetryFields()
                }
                // 统计图表切类型要立即重画（对齐 Dart 的 autoRun + 换 key）。
                if (isToolName("统计图表") && ::resultsHost.isInitialized && fields.isNotEmpty()) {
                    curveSpinner.visibility = if (position == 1) {
                        android.view.View.VISIBLE
                    } else {
                        android.view.View.GONE
                    }
                    run()
                }
            }
        }
        curveSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            val curved = position == 1
            if (curved != lineCurved) {
                lineCurved = curved
                if (isToolName("统计图表") && fields.isNotEmpty()) run()
            }
        }
        lineCurved = savedInstanceState?.getBoolean(KEY_CURVED, true) ?: true
        curveSpinner.setSelection(if (lineCurved) 1 else 0)
        regressionShowLine = savedInstanceState?.getBoolean(KEY_REGRESSION_LINE, true) ?: true
        regressionLineSwitch.isChecked = regressionShowLine
        savedInstanceState?.let { st ->
            for (i in symmetryCache.indices) {
                st.getStringArrayList("$KEY_SYMMETRY_PREFIX$i")?.let { symmetryCache[i] = it }
            }
            restoredChartRows = st.getInt(KEY_CHART_ROWS, 0)
            restoredConvX = st.getStringArrayList(KEY_CONV_X)
            restoredConvY = st.getStringArrayList(KEY_CONV_Y)
            restoredPlotFnRows = st.getInt(KEY_PLOT_FN_ROWS, 0)
            if (st.containsKey(KEY_PLOT_XMIN)) {
                plotXMin = st.getDouble(KEY_PLOT_XMIN, -10.0)
                plotXMax = st.getDouble(KEY_PLOT_XMAX, 10.0)
                plotYMin = st.getDouble(KEY_PLOT_YMIN, -10.0)
                plotYMax = st.getDouble(KEY_PLOT_YMAX, 10.0)
                restoredPlotRanges = true
            }
        }

        updateModeSpinner()
        typeSpinner.setSelection(currentType)
        rebuildFields()
        savedFields?.forEachIndexed { i, text ->
            fields.getOrNull(i)?.setText(text)
        }
        // 默认带输入的 autoRun 工具（恢复完输入再跑，避免算出空默认值）。
        if (runAuto && autoRuns(currentTool)) run()
    }

    // ------------------------------------------------------------------ 状态保存（批次 92：View 自带机制）

    // 批次 93：状态必须以**纯 Bundle** 存进框架的 view hierarchy。
    // 早先用的插件私有 Parcelable（PageSavedState）会把插件 dex 里的类名写进 Parcel，
    // 状态一旦经 system_server 往返（不保留活动 / 进程被回收后返回 / 系统重建），
    // 宿主 classloader 找不到该类 → BadParcelableException，宿主页直接崩。
    // Bundle 在 boot classloader 且只装基本类型，可安全跨进程。
    override fun onSaveInstanceState(): Parcelable {
        // 批次 94：必须调 super——框架靠 View.onSaveInstanceState 置 PFLAG_SAVE_STATE_CALLED，
        // 不调会在 dispatchSaveInstanceState 里抛 IllegalStateException（工具页在屏时按 Home 即崩）。
        super.onSaveInstanceState()
        val bundle = Bundle()
        saveState(bundle)
        return bundle
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is Bundle) {
            super.onRestoreInstanceState(state)
            return
        }
        // 批次 94：必须调 super（传 null）——传 Bundle 会抛 IllegalArgumentException（View 只收 AbsSavedState）。
        super.onRestoreInstanceState(null)
        stateRestored = true
        removeCallbacks(autoRunTask)
        // init 里已经用 null 建过一版 UI；先清空再按存档重建（initPage 对字段容器是可重入的）。
        root.removeAllViews()
        initPage(state, runAuto = true)
    }

    fun saveState(outState: Bundle) {
        outState.putInt(KEY_TYPE, currentType)
        outState.putBoolean(KEY_CURVED, lineCurved)
        outState.putBoolean(KEY_REGRESSION_LINE, regressionShowLine)
        outState.putStringArrayList(KEY_FIELDS, ArrayList(fields.map { it.text.toString() }))
        outState.putInt(KEY_CHART_ROWS, chartRowViews.size)
        outState.putStringArrayList(
            KEY_CONV_X,
            ArrayList(convXRows.map { it.valueEdit.text.toString() + CONV_FIELD_SEP + it.probEdit.text.toString() }),
        )
        outState.putStringArrayList(
            KEY_CONV_Y,
            ArrayList(convYRows.map { it.valueEdit.text.toString() + CONV_FIELD_SEP + it.probEdit.text.toString() }),
        )
        outState.putInt(KEY_PLOT_FN_ROWS, plotFnRows.size)
        symmetryCache.forEachIndexed { i, values ->
            if (values != null) outState.putStringArrayList("$KEY_SYMMETRY_PREFIX$i", ArrayList(values))
        }
        outState.putDouble(KEY_PLOT_XMIN, plotXMin)
        outState.putDouble(KEY_PLOT_XMAX, plotXMax)
        outState.putDouble(KEY_PLOT_YMIN, plotYMin)
        outState.putDouble(KEY_PLOT_YMAX, plotYMax)
    }

    private fun currentToolName(): String = tools.getOrNull(currentTool)?.name.orEmpty()

    private fun isToolName(name: String): Boolean = currentToolName() == name

    /** 工具的模式选项来源：按工具名绑定，避免 tools 重排后裸下标静默绑错工具。 */
    private fun modeLabels(tool: Int): List<String>? = when (tools.getOrNull(tool)?.name) {
        "统计图表" -> chartTypeNames
        "对称变换" -> symmetryModes
        else -> null
    }

    private fun restoreSymmetryFields() {
        val cached = symmetryCache.getOrNull(currentType) ?: return
        cached.forEachIndexed { i, text -> fields.getOrNull(i)?.setText(text) }
    }

    /** 后台任务期间的 busy 状态：按钮文案与可点性同步，避免重复提交堆积。 */
    private fun updateRunButton() {
        if (!::runButton.isInitialized) return
        val plotTool = tools.getOrNull(currentTool)?.name == "函数图像绘制" ||
            tools.getOrNull(currentTool)?.name == "参数方程绘图"
        runButton.isEnabled = !busy
        runButton.text = when {
            busy -> "计算中…"
            plotTool -> "绘制"
            else -> "计算"
        }
    }

    private fun updateModeSpinner() {
        val labels = modeLabels(currentTool)
        if (labels == null) {
            typeSpinner.visibility = android.view.View.GONE
        } else {
            typeSpinner.adapter = themedSpinnerAdapter(labels)
            typeSpinner.visibility = android.view.View.VISIBLE
        }
        curveSpinner.visibility =
            if (isToolName("统计图表") && currentType == 1) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
    }

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        hostContext.theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    // ------------------------------------------------------------------ 动态表单

    private fun rebuildFields() {
        // 作废旧工具/旧模式仍在后台跑的请求，结果回来不渲染到新页面。
        requestSeq++
        fieldsHost.removeAllViews()
        fields.clear()
        resultsHost.removeAllViews()
        chartView.visibility = android.view.View.GONE
        chartView.setChart(null, chartColors())
        if (::plotView.isInitialized) {
            plotView.visibility = android.view.View.GONE
            plotView.setPlot(null, chartColors())
        }

        chartRowViews.clear()
        chartLabel.text = ""
        chartLabel.visibility = android.view.View.GONE
        curveSpinner.visibility = android.view.View.GONE

        val spec = tools[currentTool]
        if (::regressionLineSwitch.isInitialized) {
            regressionLineSwitch.visibility =
                if (spec.name == "线性回归") android.view.View.VISIBLE else android.view.View.GONE
            regressionLineSwitch.isChecked = regressionShowLine
        }
        busy = false
        updateRunButton()
        // 批次 81：窄列放不下的示例/公式说明移到页面说明行，placeholder 保持短文案不截断。
        pageNoteFor(spec.name, currentType)?.let { note ->
            fieldsHost.addView(TextView(hostContext).apply {
                text = note
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
                setPadding(0, dp(2), 0, dp(6))
            })
        }
        // 列表型输入：统计图表 / 卷积分布列 / 函数图像绘制各建各的控件。
        when (spec.name) {
            "统计图表" -> {
                buildChartRows()
                curveSpinner.visibility = if (currentType == 1) {
                    android.view.View.VISIBLE
                } else {
                    android.view.View.GONE
                }
                return
            }
            "卷积分布列" -> {
                buildConvRows()
                return
            }
            "函数图像绘制" -> {
                buildFunctionPlotFields()
                return
            }
            "参数方程绘图" -> addParametricPresetRow()
        }
        val fieldSpecs = spec.modeFields?.getOrNull(currentType) ?: spec.fields
        var index = 0
        while (index < fieldSpecs.size) {
            var end = index + 1
            while (end < fieldSpecs.size && fieldSpecs[end].sameRow) end++
            if (end - index == 1) {
                val field = fieldSpecs[index]
                fieldsHost.addView(TextView(hostContext).apply {
                    text = field.label
                    textSize = 13f
                    setTextColor(colorOnSurfaceVariant())
                    setPadding(0, dp(10), 0, dp(2))
                })
                val edit = newFieldEdit(field.hint)
                edit.tag = "field_$index"
                edit.setText(plotDefaults[spec.name]?.getOrNull(index) ?: "")
                fieldsHost.addView(edit, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ))
                fields.add(edit)
            } else {
                // 同一行的字段并排成等宽列（卡方 2×2 田字格、点坐标 x/y、直线 A/B/C、法向量 x/y/z）。
                val row = LinearLayout(hostContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, dp(2))
                }
                for (k in index until end) {
                    val field = fieldSpecs[k]
                    val column = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
                    column.addView(TextView(hostContext).apply {
                        text = field.label
                        textSize = 13f
                        setTextColor(colorOnSurfaceVariant())
                        setPadding(0, 0, 0, dp(2))
                    })
                    val edit = newFieldEdit(field.hint)
                    edit.tag = "field_$k"
                    edit.setText(plotDefaults[spec.name]?.getOrNull(k) ?: "")
                    column.addView(edit, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ))
                    fields.add(edit)
                    row.addView(column, LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                    ).apply { if (k > index) leftMargin = dp(8) })
                }
                fieldsHost.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ))
            }
            index = end
        }
    }

    private fun pageNoteFor(toolName: String, type: Int): String? = when (toolName) {
        "直方图统计" -> "各组频率用空格分隔且和为 1；百分位数填 0~1 的比例（如 3/4 或 0.75），可留空。"
        "二项分布" -> "n 为非负整数；p 填 0~1 的分数或小数（如 1/3、0.3）。"
        "二分法求根" -> "f(x) 变量用 x；a、b 和精度可填分数（如 1/2）或小数。"
        "三点法向量" -> "坐标可填分数、sqrt(2)、pi 等表达式，例如 2/3；输入框为数字键盘，也可用 √、π 写法。"
        "圆的方程" -> "点坐标可填分数（如 1/2）或小数。"
        "对称变换" -> if (type == 2) {
            "原直线填 Px+Qy+R=0 的系数 P、Q、R；对称轴填 Ax+By+C=0 的系数 A、B、C。"
        } else {
            "直线填 Ax+By+C=0 的系数 A、B、C；点坐标可填分数（如 1/2）或小数。"
        }
        "错位相减法" -> "a、b、q 可填分数（如 1/2）或小数。"
        "函数图像绘制" -> "函数表达式可填 x^2、sin(x)、sqrt(x) 等，变量用 x；数字键盘下可用 √、π。"
        "参数方程绘图" -> "x、y 是 t 的表达式，例如 cos(t)、sin(t)、t^2；数字键盘下可用 √、π。"
        else -> null
    }

    private fun newFieldEdit(hint: String): EditText = EditText(hostContext).apply {
        textSize = 15f
        // 批次 81：placeholder 用小一号字 + 最多两行换行，窄列也不截断；输入仍过滤换行保持单行提交语义。
        if (hint.isNotEmpty()) {
            val px = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                ToolHints.HINT_TEXT_SIZE_SP,
                resources.displayMetrics,
            ).toInt().coerceAtLeast(1)
            val span = SpannableString(hint)
            span.setSpan(AbsoluteSizeSpan(px), 0, hint.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            this.hint = span
        }
        // 批次 85：所有工具输入框统一弹数字键盘（带小数/负号），不再是文本键盘。
        // 同时用 InputFilter 白名单保留分数 2/3、括号、√、π 等既有数学写法（提交前归一化）。
        inputType = InputType.TYPE_CLASS_NUMBER or
            InputType.TYPE_NUMBER_FLAG_DECIMAL or
            InputType.TYPE_NUMBER_FLAG_SIGNED
        keyListener = MathDigitsKeyListener()
        setTextColor(colorOnSurface())
        setHintTextColor(colorOnSurfaceVariant())
        backgroundTintList = ColorStateList.valueOf(colorOf(
            com.google.android.material.R.attr.colorPrimary,
            com.google.android.material.R.attr.colorAccent,
            0xFF6750A4.toInt(),
        ))
        isSingleLine = false
        maxLines = ToolHints.HINT_MAX_LINES
        ellipsize = null
        setHorizontallyScrolling(false)
        imeOptions = EditorInfo.IME_ACTION_DONE
        filters = arrayOf(
            InputFilter { source, _, _, _, _, _ ->
                source.toString().replace('\n', ' ')
            },
            InputFilter { source, start, end, _, _, _ ->
                val kept = StringBuilder(end - start)
                for (i in start until end) {
                    val ch = source[i]
                    if (isAllowedMathInputChar(ch)) kept.append(ch)
                }
                kept.toString()
            },
        )
    }

    /** 数字键盘下仍允许键入/粘贴的数学字符（含 √、π、×、÷、−）；CJK 标签保持可粘贴。 */
    private fun isAllowedMathInputChar(ch: Char): Boolean =
        ch in MATH_INPUT_CHARS || ch.code >= 0x2E80

    // ------------------------------------------------------------------ 参数方程：预设 chip

    private fun addParametricPresetRow() {
        val row = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        for (preset in PARAMETRIC_PRESETS) {
            val button = actionButton(preset.name) {
                if (fields.size >= 5) {
                    fields[0].setText(preset.x)
                    fields[1].setText(preset.y)
                    fields[2].setText(preset.tMin)
                    fields[3].setText(preset.tMax)
                    fields[4].setText("0.1")
                    if (tools.getOrNull(currentTool)?.name == "参数方程绘图") run()
                }
            }.apply { textSize = 13f }
            row.addView(button, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = if (row.childCount == 0) 0 else dp(6) })
        }
        val scroller = HorizontalScrollView(hostContext).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        fieldsHost.addView(scroller, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
    }

    // ------------------------------------------------------------------ 卷积分布列：逐行输入

    private fun buildConvRows() {
        convXRows.clear()
        convYRows.clear()
        convXHost = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
        convYHost = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
        fieldsHost.addView(convGroupButtons("X", convXRows, convXHost, insertHost = false))
        fieldsHost.addView(convXHost)
        fieldsHost.addView(convGroupButtons("Y", convYRows, convYHost, insertHost = true))
        fieldsHost.addView(convYHost)
        val savedX = restoredConvX
        val savedY = restoredConvY
        if (savedX != null && savedX.isNotEmpty()) {
            for (item in savedX) addConvRow("X", convXRows, convXHost, item.substringBefore(CONV_FIELD_SEP), item.substringAfter(CONV_FIELD_SEP, ""))
        } else {
            addConvRow("X", convXRows, convXHost, "0", "1/2")
            addConvRow("X", convXRows, convXHost, "1", "1/2")
        }
        if (savedY != null && savedY.isNotEmpty()) {
            for (item in savedY) addConvRow("Y", convYRows, convYHost, item.substringBefore(CONV_FIELD_SEP), item.substringAfter(CONV_FIELD_SEP, ""))
        } else {
            addConvRow("Y", convYRows, convYHost, "0", "1/3")
            addConvRow("Y", convYRows, convYHost, "1", "1/3")
            addConvRow("Y", convYRows, convYHost, "2", "1/3")
        }
    }

    private fun convGroupButtons(
        name: String,
        rows: MutableList<ConvRowUi>,
        host: LinearLayout,
        insertHost: Boolean,
    ): LinearLayout {
        val buttons = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(actionButton("删除一行") {
            if (rows.size > 1) {
                val last = rows.removeAt(rows.size - 1)
                host.removeView(last.rowView)
                clearOutputs()
            }
        })
        buttons.addView(actionButton("添加一行") {
            addConvRow(name, rows, host, "", "")
            clearOutputs()
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(6) })
        return buttons
    }

    private fun addConvRow(
        name: String,
        rows: MutableList<ConvRowUi>,
        host: LinearLayout,
        initialValue: String,
        initialProb: String,
    ) {
        val index = rows.size + 1
        val row = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        fun column(label: String, hint: String, initial: String): EditText {
            val col = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(hostContext).apply {
                text = label
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
            })
            val edit = newFieldEdit(hint)
            edit.setText(initial)
            col.addView(edit, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return edit
        }
        val valueEdit = column("$name 取值 $index", "如 0", initialValue)
        val probEdit = column("$name 概率 $index", "如 1/2", initialProb)
        host.addView(row)
        rows.add(ConvRowUi(row, valueEdit, probEdit))
    }

    // ------------------------------------------------------------------ 函数图像绘制：多函数 + 范围滑条

    private fun buildFunctionPlotFields() {
        plotFnRows.clear()
        if (!restoredPlotRanges) {
            plotXMin = -10.0
            plotXMax = 10.0
            plotYMin = -10.0
            plotYMax = 10.0
        }
        fieldsHost.addView(plotRangeRow("横轴范围", isX = true))
        fieldsHost.addView(plotRangeRow("纵轴范围", isX = false))
        val buttons = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(actionButton("添加函数") {
            if (fields.size < 5) {
                addFunctionPlotRow("函数 ${fields.size + 1}", "")
                clearOutputs()
            }
        })
        buttons.addView(actionButton("删除函数") {
            if (fields.size > 1) {
                val row = plotFnRows.removeAt(plotFnRows.size - 1)
                fieldsHost.removeView(row)
                fields.removeAt(fields.size - 1)
                clearOutputs()
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(6) })
        fieldsHost.addView(buttons)
        val count = restoredPlotFnRows.coerceIn(1, 5)
        for (i in 1..count) {
            addFunctionPlotRow("函数 $i", if (i == 1) "x^2" else "")
        }
    }

    private fun plotRangeRow(label: String, isX: Boolean): LinearLayout {
        val valueText = TextView(hostContext).apply {
            text = if (isX) "${plotXMin.toInt()} ~ ${plotXMax.toInt()}"
            else "${plotYMin.toInt()} ~ ${plotYMax.toInt()}"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(colorOnSurfaceVariant())
            gravity = android.view.Gravity.END
        }
        if (isX) plotXRangeText = valueText else plotYRangeText = valueText
        val slider = RangeSlider(hostContext).apply {
            valueFrom = -50f
            valueTo = 50f
            stepSize = 1f
            setValues(
                if (isX) listOf(plotXMin.toFloat(), plotXMax.toFloat())
                else listOf(plotYMin.toFloat(), plotYMax.toFloat()),
            )
            addOnChangeListener(object : RangeSlider.OnChangeListener {
                override fun onValueChange(slider: RangeSlider, value: Float, fromUser: Boolean) {
                    val values = slider.values
                    if (values.size < 2) return
                    val low = values[0].toDouble()
                    val high = values[1].toDouble()
                    if (isX) {
                        plotXMin = low
                        plotXMax = high
                    } else {
                        plotYMin = low
                        plotYMax = high
                    }
                    valueText.text = "${low.toInt()} ~ ${high.toInt()}"
                }
            })
        }
        return LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(hostContext).apply {
                text = label
                textSize = 13f
                setTextColor(colorOnSurfaceVariant())
            }, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueText, LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun addFunctionPlotRow(label: String, initial: String) {
        val row = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
        row.addView(TextView(hostContext).apply {
            text = label
            textSize = 13f
            setTextColor(colorOnSurfaceVariant())
            setPadding(0, dp(10), 0, dp(2))
        })
        val edit = newFieldEdit("如 x^2")
        edit.setText(initial)
        row.addView(edit, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        fieldsHost.addView(row)
        plotFnRows.add(row)
        fields.add(edit)
    }

    // ------------------------------------------------------------------ 统计图表：逐行输入

    /** Dart `StatisticalChartsPage.initState`：默认 5 行「数据1..5」/ 10,20,…,50。 */
    private fun buildChartRows() {
        val buttons = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(actionButton("添加数据") { onAddChartRow() })
        buttons.addView(actionButton("删除数据") { onRemoveChartRow() }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(8) })
        fieldsHost.addView(buttons)
        val rowCount = if (restoredChartRows > 0) restoredChartRows else 5
        for (i in 0 until rowCount) {
            addChartRow(initialLabel = "数据${i + 1}", initialValue = "${(i + 1) * 10}")
        }
    }

    private fun onAddChartRow() {
        addChartRow()
        run()
    }

    private fun onRemoveChartRow() {
        if (fields.size / 2 <= 1) return
        val row = chartRowViews.removeLastOrNull() ?: return
        fieldsHost.removeView(row)
        repeat(2) { if (fields.isNotEmpty()) fields.removeAt(fields.size - 1) }
        run()
    }

    /** 一行 = 标签 + 数值；编号按当前行数动态生成（对齐 Dart `_addRow`）。 */
    private fun addChartRow(
        initialLabel: String = "新数据",
        initialValue: String = "0",
    ) {
        val n = fields.size / 2 + 1
        val row = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        fun column(label: String, hint: String, initial: String): EditText {
            val col = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(hostContext).apply {
                text = label
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
            })
            val edit = newFieldEdit(hint)
            edit.setText(initial)
            col.addView(edit, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return edit
        }
        val labelEdit = column("第 $n 项标签", "数据名", initialLabel)
        val valueEdit = column("第 $n 项数值", "如 10", initialValue)
        labelEdit.tag = "chart_field_${fields.size}"
        valueEdit.tag = "chart_field_${fields.size + 1}"
        fieldsHost.addView(row)
        chartRowViews.add(row)
        fields.add(labelEdit)
        fields.add(valueEdit)
    }

    private fun collectValues(): List<String> {
        if (tools.getOrNull(currentTool)?.name == "卷积分布列") {
            val out = mutableListOf<String>()
            for (row in convXRows) {
                out.add(GiacMath.normalizeInput(row.valueEdit.text.toString()))
                out.add(GiacMath.normalizeInput(row.probEdit.text.toString()))
            }
            for (row in convYRows) {
                out.add(GiacMath.normalizeInput(row.valueEdit.text.toString()))
                out.add(GiacMath.normalizeInput(row.probEdit.text.toString()))
            }
            return out
        }
        return fields.map { GiacMath.normalizeInput(it.text.toString()) }
    }

    private fun clearOutputs() {
        requestSeq++
        busy = false
        updateRunButton()
        resultsHost.removeAllViews()
        chartLabel.text = ""
        chartLabel.visibility = android.view.View.GONE
        chartView.visibility = android.view.View.GONE
        chartView.setChart(null, chartColors())
        if (::plotView.isInitialized) {
            plotView.visibility = android.view.View.GONE
            plotView.setPlot(null, chartColors())
        }
    }

    private fun run() {
        val request = ++requestSeq
        busy = true
        updateRunButton()
        resultsHost.removeAllViews()
        chartLabel.text = ""
        chartLabel.visibility = android.view.View.GONE
        chartView.visibility = android.view.View.GONE
        chartView.setChart(null, chartColors())
        if (::plotView.isInitialized) {
            plotView.visibility = android.view.View.GONE
            plotView.setPlot(null, chartColors())
        }
        val values = collectValues()
        val spec = tools[currentTool]
        val toolName = spec.name
        if (toolName == "函数图像绘制" || toolName == "参数方程绘图") {
            runPlot(values, request, isExplicit = toolName == "函数图像绘制")
            return
        }
        val type = currentType
        val loading = TextView(hostContext).apply {
            text = "计算中…"
            textSize = 14f
            setTextColor(colorOnSurfaceVariant())
            setPadding(0, dp(8), 0, dp(8))
        }
        resultsHost.addView(loading)
        val computeAction: () -> ToolUiResult = if (toolName == "卷积分布列") {
            val xCount = convXRows.size
            { ToolUiResult(computeConvolutionRowsFlat(values, xCount, approxDigits), null) }
        } else {
            { spec.compute(values, type) }
        }
        taskRunner.submit {
            val outcome = runCatching { computeAction() }
            post {
                if (request != requestSeq) return@post
                resultsHost.removeAllViews()
                outcome.onSuccess { renderResult(it) }.onFailure { e ->
                    showToolFailure(e)
                }
                busy = false
                updateRunButton()
            }
        }
    }

    /**
     * 结果区：每条 [ToolRow] 一张小卡（标签 + 值）。
     * 有 TeX 用 [TexView] 排版（不缩字号、超宽横向滚），否则等宽纯文本；
     * TeX 解析失败由 TexView 自己退回 [ToolRow.text]。
     */
    private fun renderResult(result: ToolUiResult) {
        for (row in result.rows) {
            val block = LinearLayout(hostContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            block.addView(TextView(hostContext).apply {
                text = row.label
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
            })
            val tex = row.tex
            if (tex.isNullOrBlank()) {
                block.addView(TextView(hostContext).apply {
                    text = row.text
                    textSize = if (row.isApproximate) 13f else 15f
                    typeface = Typeface.MONOSPACE
                    setTextColor(
                        if (row.isApproximate) colorOnSurfaceVariant() else colorOnSurface(),
                    )
                })
            } else {
                // 批次 79（插件 API 2）：TeX 行交给宿主 TexView 渲染；解析失败由宿主
                // 退回 row.text。旧宿主/单测无渲染能力时回退等宽 TextView。
                val formula = PluginEval.host?.createFormulaView(
                    hostContext,
                    tex ?: "",
                    row.text,
                    if (row.isApproximate) 16f else 20f,
                )
                if (formula != null) {
                    block.addView(formula, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ))
                } else {
                    block.addView(TextView(hostContext).apply {
                        text = row.text
                        textSize = if (row.isApproximate) 16f else 20f
                        typeface = Typeface.MONOSPACE
                        setTextColor(
                            if (row.isApproximate) colorOnSurfaceVariant() else colorOnSurface(),
                        )
                    })
                }
            }
            resultsHost.addView(block)
        }
        // 绘图工具按 Dart 输出顺序：先是图像（带 label），下面的文字行在图像之后。
        if (::contentRoot.isInitialized) {
            contentRoot.removeView(resultsHost)
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            if (result.plot != null) {
                contentRoot.addView(resultsHost, params)
            } else {
                val idx = contentRoot.indexOfChild(chartLabel)
                if (idx >= 0) contentRoot.addView(resultsHost, idx, params)
                else contentRoot.addView(resultsHost, params)
            }
        }
        chartLabel.text = result.chartLabel.orEmpty()
        chartLabel.visibility =
            if (result.chart == null && result.plot == null) {
                android.view.View.GONE
            } else {
                android.view.View.VISIBLE
            }
        chartView.visibility =
            if (result.chart == null) android.view.View.GONE else android.view.View.VISIBLE
        chartView.setChart(result.chart, chartColors())
        plotView.visibility =
            if (result.plot == null) android.view.View.GONE else android.view.View.VISIBLE
        plotView.setPlot(result.plot, chartColors())
    }

    // ------------------------------------------------------------------ 批次 4：绘图工具（Symja 采样走后台线程）

    private fun runPlot(values: List<String>, request: Int, isExplicit: Boolean) {
        // 在 UI 线程快照范围，避免后台采样期间滑条继续写入导致域/坐标轴撕裂。
        val plotFrom = plotXMin
        val plotTo = plotXMax
        val plotYLo = plotYMin
        val plotYHi = plotYMax
        val loading = TextView(hostContext).apply {
            text = "计算中…"
            textSize = 14f
            setTextColor(colorOnSurfaceVariant())
            setPadding(0, dp(8), 0, dp(8))
        }
        resultsHost.addView(loading)
        taskRunner.submit {
            val outcome = runCatching {
                if (isExplicit) {
                    computeExplicitPlot(values, plotFrom, plotTo, plotYLo, plotYHi)
                } else {
                    computeParametricPlot(values)
                }
            }
            post {
                if (request == requestSeq) {
                    resultsHost.removeAllViews()
                    outcome.onSuccess { renderResult(it) }.onFailure { e ->
                        showToolFailure(e)
                    }
                    busy = false
                    updateRunButton()
                }
            }
        }
    }

    private fun computeExplicitPlot(
        f: List<String>,
        from: Double,
        to: Double,
        yMin: Double,
        yMax: Double,
    ): ToolUiResult {
        val count = explicitSampleCount(from, to, perUnit = 60.0)
        val curves = mutableListOf<PlotCurveData>()
        val failed = mutableListOf<String>()
        for ((i, raw) in f.withIndex()) {
            val expr = raw.trim()
            if (expr.isEmpty()) continue
            try {
                val ys = PlotSampler.sampleExplicit(expr, "x", from, to, count)
                val built = buildExplicitSeries(ys, from, to)
                curves.add(
                    PlotCurveData(label = expr, colorIndex = i, segments = built.segments),
                )
            } catch (e: Throwable) {
                failed.add("$expr：${e.message ?: e.toString()}")
            }
        }
        requireAnyPlotted(curves.size, failed.size)
        return ToolUiResult(
            rows = functionPlotFailureRows(failed),
            chart = null,
            plot = if (curves.isEmpty()) {
                null
            } else {
                PlotSpec(
                    curves = curves,
                    xMin = from,
                    xMax = to,
                    yMin = yMin,
                    yMax = yMax,
                )
            },
            chartLabel = FUNCTION_PLOT_LABEL,
        )
    }

    private fun computeParametricPlot(f: List<String>): ToolUiResult {
        val xExpr = f.getOrElse(0) { "" }.trim()
        val yExpr = f.getOrElse(1) { "" }.trim()
        val tMinRaw = f.getOrElse(2) { "" }.trim()
        val tMaxRaw = f.getOrElse(3) { "" }.trim()
        val stepRaw = f.getOrElse(4) { "" }.trim()
        val spec = planParametricRequest(xExpr, yExpr, tMinRaw, tMaxRaw, stepRaw)
        val built = try {
            val xs = PlotSampler.sampleExplicit(xExpr, "t", spec.tMin, spec.tMax, spec.count)
            val ys = PlotSampler.sampleExplicit(yExpr, "t", spec.tMin, spec.tMax, spec.count)
            buildParametricSeries(xs, ys)
        } catch (e: ToolInputException) {
            throw e
        } catch (e: Throwable) {
            throw ToolInputException("采样失败：${e.message ?: e.toString()}")
        }
        val win = autoPlotWindow(built.segments, equalAspect = true)
        return ToolUiResult(
            rows = listOf(
                ToolRow(
                    "方程",
                    parametricEquationText(
                        xExpr, yExpr, tMinRaw, tMaxRaw, stepRaw, spec.count,
                    ),
                ),
            ),
            chart = null,
            plot = PlotSpec(
                curves = listOf(
                    PlotCurveData(
                        label = "x=$xExpr, y=$yExpr",
                        colorIndex = 0,
                        segments = built.segments,
                    ),
                ),
                xMin = win.x0,
                xMax = win.x1,
                yMin = win.y0,
                yMax = win.y1,
                equalAspect = true,
            ),
            chartLabel = PARAMETRIC_PLOT_LABEL,
        )
    }

    private fun showToolFailure(e: Throwable) {
        if (e is ToolInputException) {
            showError(e.message ?: "输入不合法")
        } else {
            android.util.Log.e("ToolsActivity", "工具计算出错", e)
            showError("计算出错")
        }
    }

    private fun showError(message: String) {
        val tv = TextView(hostContext).apply {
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
        if (::plotView.isInitialized) {
            plotView.visibility = android.view.View.GONE
            plotView.setPlot(null, chartColors())
        }
    }

    /** Spinner 文本显式取语义前景色：深色主题 + E-Ink 强制白底时平台默认浅色字不可见。 */
    private fun themedSpinnerAdapter(items: List<String>): ArrayAdapter<String> {
        val textColor = colorOnSurface()
        return object : ArrayAdapter<String>(
            hostContext,
            android.R.layout.simple_spinner_item,
            items,
        ) {
            override fun getView(
                position: Int,
                convertView: android.view.View?,
                parent: android.view.ViewGroup,
            ): android.view.View {
                val view = super.getView(position, convertView, parent)
                (view as? TextView)?.setTextColor(textColor)
                return view
            }

            override fun getDropDownView(
                position: Int,
                convertView: android.view.View?,
                parent: android.view.ViewGroup,
            ): android.view.View {
                val view = super.getDropDownView(position, convertView, parent)
                (view as? TextView)?.setTextColor(textColor)
                return view
            }
        }.also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    }

    /**
     * 批次 32：工具页所有动作按钮统一 48dp 最小触控高度；E-Ink 下白底黑字 + 1dp 黑描边，
     * 普通主题用 MD3 primary 容器 / onPrimary 文本。
     */
    private fun actionButton(text: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(hostContext).apply {
            this.text = text
            minWidth = 0
            minHeight = dp(48)
            if (eInk) {
                setTextColor(Color.BLACK)
                backgroundTintList = ColorStateList.valueOf(Color.WHITE)
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(Color.BLACK)
            } else {
                setTextColor(colorOf(
                    com.google.android.material.R.attr.colorOnPrimary,
                    android.R.attr.colorBackground,
                    Color.WHITE,
                ))
                backgroundTintList = ColorStateList.valueOf(colorOf(
                    com.google.android.material.R.attr.colorPrimary,
                    com.google.android.material.R.attr.colorAccent,
                    0xFF6750A4.toInt(),
                ))
            }
            setOnClickListener { onClick() }
        }

    private fun makeSpinner(items: List<String>): Spinner = Spinner(hostContext).apply {
        adapter = themedSpinnerAdapter(items)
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
            MaterialColors.getColor(this, fallbackAttr, default)
        }.getOrDefault(default)
        return runCatching {
            MaterialColors.getColor(this, attr, fallback)
        }.getOrDefault(fallback)
    }

    private fun colorSurface(): Int =
        if (eInk) Color.WHITE else colorOf(
            com.google.android.material.R.attr.colorSurface,
            android.R.attr.colorBackground,
            0xFFFEF7FF.toInt(),
        )

    private fun colorOnSurface(): Int =
        if (eInk) Color.BLACK else colorOf(
            com.google.android.material.R.attr.colorOnSurface,
            android.R.attr.colorForeground,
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
            android.R.attr.colorBackground,
            Color.WHITE,
        )
        val onSecondary = colorOf(
            com.google.android.material.R.attr.colorOnSecondary,
            android.R.attr.colorBackground,
            Color.WHITE,
        )
        val onTertiary = colorOf(
            com.google.android.material.R.attr.colorOnTertiary,
            android.R.attr.colorBackground,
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

    override fun onDetachedFromWindow() {
        removeCallbacks(autoRunTask)
        // 批次 94：复位挪到 detach——onRestoreInstanceState 之后紧跟 attach，
        // 在 attach 里复位会让带存档的恢复路径必然再算一遍。
        stateRestored = false
        taskRunner.close()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TOOL_NAME = "tools_extra_tool_name"
        const val MAX_RESULT_ROWS = 200
        const val KEY_TYPE = "tools_type"
        const val KEY_FIELDS = "tools_fields"
        const val KEY_CURVED = "tools_curved"
        const val KEY_REGRESSION_LINE = "tools_regression_show_line"
        const val KEY_CHART_ROWS = "tools_chart_rows"
        const val KEY_CONV_X = "tools_conv_x"
        const val KEY_CONV_Y = "tools_conv_y"
        const val KEY_PLOT_FN_ROWS = "tools_plot_fn_rows"
        const val KEY_PLOT_XMIN = "tools_plot_xmin"
        const val KEY_PLOT_XMAX = "tools_plot_xmax"
        const val KEY_PLOT_YMIN = "tools_plot_ymin"
        const val KEY_PLOT_YMAX = "tools_plot_ymax"
        const val KEY_SYMMETRY_PREFIX = "tools_symmetry_mode_"
        const val CONV_FIELD_SEP = "\u0001"
        val TOKEN_SPLIT = Regex("[\\s,，]+")

    }
}
