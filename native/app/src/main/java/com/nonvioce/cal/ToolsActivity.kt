package com.nonvioce.cal

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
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
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.ui.MathPalette
import com.nonvioce.cal.ui.PlotCurveData
import com.nonvioce.cal.ui.PlotSpec
import com.nonvioce.cal.ui.PlotView
import com.nonvioce.cal.ui.TexView
import com.nonvioce.cal.ui.autoPlotWindow
import com.nonvioce.cal.tools.PlotSampler
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.ToolRow
import com.nonvioce.cal.tools.SymjaToolEval
import com.nonvioce.cal.tools.buildExplicitSeries
import com.nonvioce.cal.tools.buildParametricSeries
import com.nonvioce.cal.tools.explicitSampleCount
import com.nonvioce.cal.tools.planParametricRequest
import com.nonvioce.cal.tools.computeBinomial
import com.nonvioce.cal.tools.computeChiSquare
import com.nonvioce.cal.tools.computeHistogram
import com.nonvioce.cal.tools.computeHypergeometric
import com.nonvioce.cal.tools.computeMixedVariance
import com.nonvioce.cal.tools.computeRegression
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
import com.nonvioce.cal.tools.formatNumber
import com.nonvioce.cal.tools.parametricEquationText
import com.nonvioce.cal.tools.parseNumber
import com.nonvioce.cal.tools.parseNumberList
import com.nonvioce.cal.tools.requireAnyPlotted
import com.google.android.material.slider.RangeSlider
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 批次 2：7 个统计/分布工具的原生页面。
 *
 * 入口在 CalculatorActivity 的菜单（「工具」）。输入沿用 EditText 文本输入，
 * 结果区逐条列表 + Canvas 自绘图表（[ChartView]）。计算全部调用 [ToolCores]
 * 的纯 Kotlin 函数 —— 与 Dart 侧 core 同一套数值口径。
 */
class ToolsActivity : AppCompatActivity() {

    private var eInk = false
    private var approxDigits = AppSettings.DEFAULT_APPROX_DIGITS
    private lateinit var root: LinearLayout
    private lateinit var toolSpinner: Spinner
    private lateinit var typeSpinner: Spinner
    private lateinit var curveSpinner: Spinner
    private lateinit var fieldsHost: LinearLayout
    private lateinit var resultsHost: LinearLayout
    private lateinit var chartLabel: TextView
    private val chartRowViews = mutableListOf<LinearLayout>()
    private lateinit var chartView: ChartView
    private lateinit var plotView: PlotView
    private val fields = mutableListOf<EditText>()
    private val plotExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private lateinit var contentRoot: LinearLayout
    private lateinit var runButton: MaterialButton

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

    private var currentTool = 0
    private var currentType = 0
    private var requestSeq = 0

    /** 折线图曲线类型（对齐 Dart：默认光滑曲线）。 */
    private var lineCurved = true

    private data class FieldSpec(val label: String, val hint: String = "")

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
    private val symmetryModeFields = listOf(
        listOf(
            FieldSpec("点 x", "分数如 1/2，或小数"),
            FieldSpec("点 y", "分数如 1/2，或小数"),
            FieldSpec("直线 A", "Ax + By + C = 0 的 A"),
            FieldSpec("直线 B", "Ax + By + C = 0 的 B"),
            FieldSpec("直线 C", "Ax + By + C = 0 的 C"),
        ),
        listOf(
            FieldSpec("直线 A", "Ax + By + C = 0 的 A"),
            FieldSpec("直线 B", "Ax + By + C = 0 的 B"),
            FieldSpec("直线 C", "Ax + By + C = 0 的 C"),
            FieldSpec("点 x", "分数如 1/2，或小数"),
            FieldSpec("点 y", "分数如 1/2，或小数"),
        ),
        listOf(
            FieldSpec("原直线 A", "Px + Qy + R = 0 的 P"),
            FieldSpec("原直线 B", "Px + Qy + R = 0 的 Q"),
            FieldSpec("原直线 C", "Px + Qy + R = 0 的 R"),
            FieldSpec("对称轴 A", "Ax + By + C = 0 的 A"),
            FieldSpec("对称轴 B", "Ax + By + C = 0 的 B"),
            FieldSpec("对称轴 C", "Ax + By + C = 0 的 C"),
        ),
    )

    private val plotDefaults = mapOf(
        "二分法求根" to listOf("x^3 - x - 2", "1", "2", "0.0001", "100"),
        "参数方程绘图" to listOf("Cos[t]", "Sin[t]", "0", "6.3", "0.1"),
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
                FieldSpec("各组频率（用空格分隔）", "用空格分隔多个值，和为 1"),
                FieldSpec("百分位数（可选）", "留空则不算，如 3/4 或 0.75"),
            ),
        ) { f, _ ->
            // 文案与顺序逐条对齐 Dart 页面：先缺 a/d，再空频率/百分位，再 Symja 判和。
            if (f[0].isBlank() || f[1].isBlank()) {
                throw ToolInputException("请填写左端点 a 和组距 d")
            }
            val fTokens = splitTokens(f[2])
            if (fTokens.isEmpty()) throw ToolInputException("请至少填一个频率")
            if (f[3].isNotBlank()) {
                val pRaw = f[3].trim()
                val pOk = SymjaToolEval.exact(
                    "With[{p=$pRaw}, And[Greater[p,0], Less[p,1]]]",
                ).text
                if (pOk != "True") {
                    throw ToolInputException(
                        "百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$pRaw」",
                    )
                }
            }
            val fExpr = "{" + fTokens.joinToString(", ") + "}"
            val sumOk = SymjaToolEval.exact("Total[$fExpr] == 1").text
            if (sumOk != "True") {
                val sum = SymjaToolEval.exact("Total[$fExpr]").text
                throw ToolInputException("各组频率之和必须为 1，当前为 $sum")
            }
            val a = parseNumber(f[0], "左端点 a")
            val d = parseNumber(f[1], "组距 d")
            val freq = parseNumberList(f[2], "各组频率")
            val pct = if (f[3].isBlank()) null else parseNumber(f[3], "百分位数")
            val r = computeHistogram(a, d, freq, pct)
            val aRaw = f[0].trim()
            val dRaw = f[1].trim()
            val fRaw = fTokens.joinToString(",")
            fun quantileExpr(pRaw: String): String =
                "With[{a=$aRaw,d=$dRaw,f={$fRaw},p=$pRaw}, " +
                    "Module[{cum=Accumulate[f],k}, " +
                    "k=First[FirstPosition[cum, q_ /; q>p]]; " +
                    "a+(k-1)*d+(p-If[k==1,0,cum[[k-1]]])/f[[k]]*d]]"
            val meanExpr =
                "With[{a=$aRaw,d=$dRaw,f={$fRaw}}, " +
                    "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]"
            val varianceExpr =
                "With[{a=$aRaw,d=$dRaw,f={$fRaw}}, " +
                    "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, " +
                    "Total[(mid-Total[mid*f])^2*f]]]"
            val rows = mutableListOf<ToolRow>()
            rows += exactRowsOr("均值", meanExpr, formatNumber(r.mean))
            rows += exactRowsOr("方差", varianceExpr, formatNumber(r.variance))
            rows += exactRowsOr("中位数", quantileExpr("1/2"), formatNumber(r.median))
            r.percentile?.let {
                rows += exactRowsOr(
                    "${f[3].trim()} 百分位数",
                    quantileExpr(f[3].trim()),
                    formatNumber(it),
                )
            }
            // 边界标签用 Symja 原文（1/2 就写 1/2），与 Dart 一致。
            val edgeExpr =
                "With[{a=$aRaw,d=$dRaw,f={$fRaw}}, " +
                    "Table[a+i*d,{i,0,Length[f]}]]"
            val edgeLabels = runCatching {
                ExactApproxFormatter.exactApproxList(edgeExpr).map { it.exact }
            }.getOrNull()?.takeIf { it.size == r.edges.size }
                ?: r.edges.map { formatNumber(it) }
            ToolUiResult(
                rows,
                ChartSpec(
                    kind = ChartKind.HISTOGRAM,
                    labels = edgeLabels,
                    edges = r.edges,
                    heights = r.heights,
                ),
                chartLabel = "直方图",
            )
        },
        ToolSpec(
            "线性回归",
            listOf(
                FieldSpec("x值", "用空格分隔多个值"),
                FieldSpec("y值", "用空格分隔多个值"),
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
            val x = parseNumberList(f[0], "x值")
            val y = parseNumberList(f[1], "y值")
            val r = computeRegression(x, y)
            fun n(v: Double) = ExactApproxFormatter.decimal(v, approxDigits)
            ToolUiResult(
                listOf(
                    ToolRow("x 均值 x̄", n(r.xMean)),
                    ToolRow("y 均值 ȳ", n(r.yMean)),
                    ToolRow("Σ(x−x̄)²", n(r.sxx)),
                    ToolRow("Σ(y−ȳ)²", n(r.syy)),
                    ToolRow("Σ(x−x̄)(y−ȳ)", n(r.sxy)),
                    ToolRow("相关系数 r", n(r.r)),
                    ToolRow("斜率 b", n(r.slope)),
                    ToolRow("截距 a", n(r.intercept)),
                    ToolRow("残差平方和", n(r.sse)),
                    ToolRow("决定系数 R²", n(r.r2)),
                ),
                ChartSpec(
                    kind = ChartKind.SCATTER,
                    points = r.points.map { it.x to it.y },
                    line = listOf(r.minX to r.lineStartY, r.maxX to r.lineEndY),
                ),
                chartLabel = "散点与回归直线",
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
            // 对齐 Dart `_need`：空着或填了多个值都直接报中文错。
            for ((index, label) in listOf("a", "b", "c", "d").withIndex()) {
                val count = splitTokens(f[index]).size
                if (count == 0) throw ToolInputException("请填写「$label」")
                if (count > 1) throw ToolInputException("「$label」只能填一个数")
            }
            val r = computeChiSquare(
                parseNumber(f[0], "a"),
                parseNumber(f[1], "b"),
                parseNumber(f[2], "c"),
                parseNumber(f[3], "d"),
            )
            val bind =
                "a=${f[0].trim()},b=${f[1].trim()},c=${f[2].trim()},d=${f[3].trim()}"
            val k2Expr =
                "With[{$bind}, Module[{nn=a+b+c+d}, " +
                    "nn*(a*d-b*c)^2/((a+b)*(c+d)*(a+c)*(b+d))]]"
            ToolUiResult(
                exactRowsOr("K²", k2Expr, formatNumber(r.k2)),
                ChartSpec(
                    kind = ChartKind.STACKED,
                    proportions = r.proportions,
                ),
                chartLabel = "各组比例",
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
            val r = computeMixedVariance(
                parseNumberList(f[0], "各层样本量 nᵢ"),
                parseNumberList(f[1], "各层均值 mᵢ"),
                parseNumberList(f[2], "各层方差 vᵢ"),
            )
            val n = "{" + splitTokens(f[0]).joinToString(",") + "}"
            val m = "{" + splitTokens(f[1]).joinToString(",") + "}"
            val v = "{" + splitTokens(f[2]).joinToString(",") + "}"
            val muExpr = "Total[$n*$m]/Total[$n]"
            val mixedExpr = "Total[$n*($v+($m-($muExpr))^2)]/Total[$n]"
            val rows = mutableListOf<ToolRow>()
            rows += exactRowsOr("总均值 μ", muExpr, formatNumber(r.mean))
            rows += exactRowsOr("混合方差", mixedExpr, formatNumber(r.variance))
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
                FieldSpec("n (试验次数)", "整数，如 4"),
                FieldSpec("p (成功概率)", "分数或小数，如 1/3"),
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
            // p 允许写分数（1/3），交给 Symja 判区间，错误文案带用户原文。
            val pOk = SymjaToolEval.exact(
                "With[{p=$pRaw}, And[GreaterEqual[p,0], LessEqual[p,1]]]",
            ).text
            if (pOk != "True") {
                throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
            }
            val r = computeBinomial(n, parseNumber(f[1], "p (成功概率)"))
            val nRaw = nText
            val shown = minOf(n + 1, MAX_RESULT_ROWS)
            val table =
                "With[{n=$nRaw,p=$pRaw}, " +
                    "Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,${shown - 1}}]]"
            distributionResult(
                r,
                "With[{n=$nRaw,p=$pRaw}, n*p]",
                "With[{n=$nRaw,p=$pRaw}, n*p*(1-p)]",
                table,
            )
        },
        ToolSpec(
            "超几何分布",
            listOf(
                FieldSpec("总数 N", "整数，如 10"),
                FieldSpec("满足条件数 M", "整数，如 4"),
                FieldSpec("抽取数 n", "整数，如 3"),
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
            val r = computeHypergeometric(total, good, draw)
            val wrap = "With[{nn=$totalText,mm=$goodText,kk=$drawText},"
            val shown = minOf(r.probabilities.size, MAX_RESULT_ROWS)
            val table =
                "$wrap Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/" +
                    "Binomial[nn,kk], {j, ${r.start}, ${r.start + shown - 1}}]]"
            distributionResult(
                r,
                "$wrap kk*mm/nn]",
                "$wrap kk*mm*(nn-mm)*(nn-kk)/(nn^2*(nn-1))]",
                table,
            )
        },
        ToolSpec(
            "二分法求根",
            listOf(
                FieldSpec("函数 f(x)", "例如 x^3 - x - 2，变量用 x"),
                FieldSpec("区间左端点 a", "输入分数如 1/2，或多个值用空格分隔"),
                FieldSpec("区间右端点 b", "输入分数如 1/2，或多个值用空格分隔"),
                FieldSpec("精度 tolerance", "输入分数如 1/2，或多个值用空格分隔"),
                FieldSpec("最大迭代次数", "输入分数如 1/2，或多个值用空格分隔"),
            ),
        ) { f, _ ->
            ToolUiResult(computeBisectionRows(f), null)
        },
        ToolSpec(
            "三点法向量",
            listOf(
                FieldSpec("点 A 的 x", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 A 的 y", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 A 的 z", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 B 的 x", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 B 的 y", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 B 的 z", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 C 的 x", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 C 的 y", "例如 2/3、Sqrt[2]、Pi"),
                FieldSpec("点 C 的 z", "例如 2/3、Sqrt[2]、Pi"),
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
                FieldSpec("点1 x", "分数如 1/2，或小数"),
                FieldSpec("点1 y", "分数如 1/2，或小数"),
                FieldSpec("点2 x", "分数如 1/2，或小数"),
                FieldSpec("点2 y", "分数如 1/2，或小数"),
                FieldSpec("点3 x", "分数如 1/2，或小数"),
                FieldSpec("点3 y", "分数如 1/2，或小数"),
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
                FieldSpec("n (边数)", "不小于 3 的整数"),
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
                FieldSpec("a (系数)", "输入分数如 1/2，或小数"),
                FieldSpec("b (常数)", "输入分数如 1/2，或小数"),
                FieldSpec("q (公比)", "输入分数如 1/2，或小数"),
                FieldSpec("m (指数偏移)", "整数，如 1"),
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
                FieldSpec("x = f(t)", "例如 Cos[t]、t^2"),
                FieldSpec("y = g(t)", "例如 Sin[t]、t^3"),
                FieldSpec("t 最小值", "例如 0"),
                FieldSpec("t 最大值", "例如 6.3"),
                FieldSpec("步长", "例如 0.1"),
            ),
        ) { _, _ ->
            throw ToolInputException("参数方程绘图使用异步采样")
        },
    )

    /**
     * 二项 / 超几何的公共结果（对齐 Dart 页面）：
     *  · 期望 / 方差走 `exactAndApprox`（精确行带 TeX）；
     *  · 逐项概率是「精确 ≈ 近似」一行（Dart `withApprox`，不带 TeX）；
     *  · 只展示前 [MAX_RESULT_ROWS] 项，截断时不给图表并补「概率明细」说明。
     */
    private fun distributionResult(
        r: com.nonvioce.cal.tools.DiscreteDistributionResult,
        meanExpr: String,
        varianceExpr: String,
        exactTableExpr: String,
    ): ToolUiResult {
        val rows = mutableListOf<ToolRow>()
        rows += exactRowsOr("期望 EX", meanExpr, formatNumber(r.mean))
        rows += exactRowsOr("方差 DX", varianceExpr, formatNumber(r.variance))
        val total = r.probabilities.size
        val shown = minOf(total, MAX_RESULT_ROWS)
        val exact = runCatching {
            ExactApproxFormatter.exactApproxList(exactTableExpr, approxDigits)
        }.getOrNull()
        for (i in 0 until shown) {
            val item = exact?.getOrNull(i)
            val exactText = item?.exact ?: formatNumber(r.probabilities[i])
            val approxText = item?.approx
                ?: ExactApproxFormatter.decimal(r.probabilities[i], approxDigits)
            rows += ToolRow(
                "P(X = ${r.start + i})",
                ExactApproxFormatter.withApprox(exactText, approxText),
            )
        }
        if (total > shown) {
            rows += ToolRow(
                "概率明细",
                "共 $total 项，仅显示前 $shown 项" +
                    "（P(X = ${r.start}) … P(X = ${r.start + shown - 1})）",
            )
        }
        return ToolUiResult(
            rows,
            // 截断时不给图表：拿前 200 项算峰值会把截断柱误当成峰。
            if (total <= shown) {
                ChartSpec(
                    kind = ChartKind.BAR,
                    labels = List(shown) { "${r.start + it}" },
                    values = r.probabilities.take(shown),
                )
            } else {
                null
            },
            chartLabel = "概率分布",
        )
    }

    private fun splitTokens(raw: String): List<String> =
        raw.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }

    private fun rowsOf(vararg pairs: Pair<String, String>): List<ToolRow> =
        pairs.map { ToolRow(it.first, it.second) }

    /** 精确值 + 近似值两行；数值相同只留一行（对应 Dart `exactAndApprox`，精确行带 TeX）。 */
    private fun exactRows(label: String, expr: String): List<ToolRow> =
        ExactApproxFormatter.richRowsFor(label, expr, approxDigits)

    /** Symja 精确路径异常时退回原有数值行，保证工具仍可用。 */
    private fun exactRowsOr(
        label: String,
        expr: String,
        fallback: String,
    ): List<ToolRow> =
        runCatching { exactRows(label, expr) }.getOrElse { listOf(ToolRow(label, fallback)) }

    // ------------------------------------------------------------------ 生命周期

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        eInk = getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getBoolean("eInk", false)
        approxDigits = AppSettings.approxDigits(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorSurface())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = "工具"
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
        contentRoot = content
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        toolSpinner = makeSpinner(tools.map { it.name })
        content.addView(toolSpinner)

        typeSpinner = makeSpinner(chartTypeNames)
        typeSpinner.visibility = android.view.View.GONE
        content.addView(typeSpinner)

        // 折线图的曲线类型（对应 Dart 的「直线 / 光滑曲线」ChoiceChip）。
        curveSpinner = makeSpinner(listOf("直线", "光滑曲线"))
        curveSpinner.visibility = android.view.View.GONE
        content.addView(curveSpinner)

        fieldsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(fieldsHost)

        runButton = MaterialButton(this).apply {
            text = "计算"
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

        chartLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(colorOnSurfaceVariant())
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        content.addView(chartLabel)

        chartView = ChartView(this)
        content.addView(chartView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(280),
        ).apply { topMargin = dp(12) })

        plotView = PlotView(this)
        plotView.visibility = android.view.View.GONE
        content.addView(plotView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(360),
        ).apply { topMargin = dp(12) })

        val savedFields = savedInstanceState?.getStringArrayList(KEY_FIELDS)
        val requestedName = intent.getStringExtra(EXTRA_TOOL_NAME)
        val requestedIndex = requestedName?.let { name ->
            tools.indexOfFirst { it.name == name }.takeIf { it >= 0 }
        } ?: 0
        currentTool = (savedInstanceState?.getInt(KEY_TOOL, requestedIndex) ?: requestedIndex)
            .coerceIn(0, tools.lastIndex)
        val typeCount = modeLabels(currentTool)?.size ?: 1
        currentType = (savedInstanceState?.getInt(KEY_TYPE, 0) ?: 0)
            .coerceIn(0, maxOf(0, typeCount - 1))
        toolSpinner.setSelection(currentTool)

        toolSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            if (position != currentTool) {
                currentTool = position
                currentType = 0
                updateModeSpinner()
                rebuildFields()
                // 统计图表、二分法与绘图类工具默认带值：进来就跑一次。
                if (autoRuns(position)) run()
            }
        }
        typeSpinner.onItemSelectedListener = SimpleSelectionListener { position ->
            if (position != currentType) {
                currentType = position
                requestSeq++
                if (currentTool == 11) rebuildFields()
                // 统计图表切类型要立即重画（对齐 Dart 的 autoRun + 换 key）。
                if (currentTool == 4 && ::resultsHost.isInitialized && fields.isNotEmpty()) {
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
                if (currentTool == 4 && fields.isNotEmpty()) run()
            }
        }

        applyInsets()
        updateModeSpinner()
        typeSpinner.setSelection(currentType)
        rebuildFields()
        savedFields?.forEachIndexed { i, text ->
            fields.getOrNull(i)?.setText(text)
        }
        // 默认带输入的 autoRun 工具（恢复完输入再跑，避免算出空默认值）。
        if (autoRuns(currentTool)) run()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TOOL, currentTool)
        outState.putInt(KEY_TYPE, currentType)
        outState.putStringArrayList(KEY_FIELDS, ArrayList(fields.map { it.text.toString() }))
    }

    override fun onResume() {
        super.onResume()
        // 从设置页返回时同步近似位数（工具结果双行显示用）。
        approxDigits = AppSettings.approxDigits(this)
    }

    /** 工具的模式选项来源：恢复状态与 updateModeSpinner 共用同一份，避免 typeCount 漂移。 */
    private fun modeLabels(tool: Int): List<String>? = when (tool) {
        4 -> chartTypeNames
        11 -> symmetryModes
        else -> null
    }

    private fun updateModeSpinner() {
        val labels = modeLabels(currentTool)
        if (labels == null) {
            typeSpinner.visibility = android.view.View.GONE
        } else {
            typeSpinner.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_item,
                labels,
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            typeSpinner.visibility = android.view.View.VISIBLE
        }
        curveSpinner.visibility =
            if (currentTool == 4 && currentType == 1) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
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
        WindowAppearance.applySystemBars(this, eInk)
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
        runButton.text = if (spec.name == "函数图像绘制" || spec.name == "参数方程绘图") {
            "绘制"
        } else {
            "计算"
        }
        // 列表型输入：统计图表 / 卷积分布列 / 函数图像绘制各建各的控件。
        when (spec.name) {
            "统计图表" -> {
                buildChartRows()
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
        for ((index, field) in fieldSpecs.withIndex()) {
            val label = TextView(this).apply {
                text = field.label
                textSize = 13f
                setTextColor(colorOnSurfaceVariant())
                setPadding(0, dp(10), 0, dp(2))
            }
            fieldsHost.addView(label)
            val edit = newFieldEdit(field.hint)
            edit.tag = "field_$index"
            edit.setText(plotDefaults[spec.name]?.getOrNull(index) ?: "")
            fieldsHost.addView(edit, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            fields.add(edit)
        }
    }

    private fun newFieldEdit(hint: String): EditText = EditText(this).apply {
        this.hint = hint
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
    }

    // ------------------------------------------------------------------ 参数方程：预设 chip

    private fun addParametricPresetRow() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        for (preset in PARAMETRIC_PRESETS) {
            val button = MaterialButton(this).apply {
                text = preset.name
                minWidth = 0
                textSize = 13f
                setOnClickListener {
                    if (fields.size >= 5) {
                        fields[0].setText(preset.x)
                        fields[1].setText(preset.y)
                        fields[2].setText(preset.tMin)
                        fields[3].setText(preset.tMax)
                        fields[4].setText("0.1")
                        if (tools.getOrNull(currentTool)?.name == "参数方程绘图") run()
                    }
                }
            }
            row.addView(button, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = if (row.childCount == 0) 0 else dp(6) })
        }
        val scroller = HorizontalScrollView(this).apply {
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
        convXHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        convYHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fieldsHost.addView(convGroupButtons("X", convXRows, convXHost, insertHost = false))
        fieldsHost.addView(convXHost)
        fieldsHost.addView(convGroupButtons("Y", convYRows, convYHost, insertHost = true))
        fieldsHost.addView(convYHost)
        addConvRow("X", convXRows, convXHost, "0", "1/2")
        addConvRow("X", convXRows, convXHost, "1", "1/2")
        addConvRow("Y", convYRows, convYHost, "0", "1/3")
        addConvRow("Y", convYRows, convYHost, "1", "1/3")
        addConvRow("Y", convYRows, convYHost, "2", "1/3")
    }

    private fun convGroupButtons(
        name: String,
        rows: MutableList<ConvRowUi>,
        host: LinearLayout,
        insertHost: Boolean,
    ): LinearLayout {
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(MaterialButton(this).apply {
            text = "删除一行"
            minWidth = 0
            setOnClickListener {
                if (rows.size > 1) {
                    val last = rows.removeAt(rows.size - 1)
                    host.removeView(last.rowView)
                    clearOutputs()
                }
            }
        })
        buttons.addView(MaterialButton(this).apply {
            text = "添加一行"
            minWidth = 0
            setOnClickListener {
                addConvRow(name, rows, host, "", "")
                clearOutputs()
            }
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
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        fun column(label: String, hint: String, initial: String): EditText {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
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
        plotXMin = -10.0
        plotXMax = 10.0
        plotYMin = -10.0
        plotYMax = 10.0
        fieldsHost.addView(plotRangeRow("横轴范围", isX = true))
        fieldsHost.addView(plotRangeRow("纵轴范围", isX = false))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(MaterialButton(this).apply {
            text = "添加函数"
            minWidth = 0
            setOnClickListener {
                if (fields.size >= 5) return@setOnClickListener
                addFunctionPlotRow("函数 ${fields.size + 1}", "")
                clearOutputs()
            }
        })
        buttons.addView(MaterialButton(this).apply {
            text = "删除函数"
            minWidth = 0
            setOnClickListener {
                if (fields.size <= 1) return@setOnClickListener
                val row = plotFnRows.removeAt(plotFnRows.size - 1)
                fieldsHost.removeView(row)
                fields.removeAt(fields.size - 1)
                clearOutputs()
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(6) })
        fieldsHost.addView(buttons)
        addFunctionPlotRow("函数 1", "x^2")
    }

    private fun plotRangeRow(label: String, isX: Boolean): LinearLayout {
        val valueText = TextView(this).apply {
            text = if (isX) "-10 ~ 10" else "-10 ~ 10"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(colorOnSurfaceVariant())
            gravity = android.view.Gravity.END
        }
        if (isX) plotXRangeText = valueText else plotYRangeText = valueText
        val slider = RangeSlider(this).apply {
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
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(this@ToolsActivity).apply {
                text = label
                textSize = 13f
                setTextColor(colorOnSurfaceVariant())
            }, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueText, LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun addFunctionPlotRow(label: String, initial: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(colorOnSurfaceVariant())
            setPadding(0, dp(10), 0, dp(2))
        })
        val edit = newFieldEdit("例如 x^2、Sin[x]、Sqrt[x]")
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
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        buttons.addView(MaterialButton(this).apply {
            text = "添加数据"
            minWidth = 0
            setOnClickListener { onAddChartRow() }
        })
        buttons.addView(MaterialButton(this).apply {
            text = "删除数据"
            minWidth = 0
            setOnClickListener { onRemoveChartRow() }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(8) })
        fieldsHost.addView(buttons)
        for (i in 0 until 5) {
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
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        fun column(label: String, hint: String, initial: String): EditText {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
            })
            val edit = EditText(this).apply {
                this.hint = hint
                textSize = 15f
                inputType = InputType.TYPE_CLASS_TEXT
                setTextColor(colorOnSurface())
                setHintTextColor(colorOnSurfaceVariant())
                setSingleLine(true)
                setText(initial)
            }
            col.addView(edit, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return edit
        }
        val labelEdit = column("第 $n 项标签", "数据名", initialLabel)
        val valueEdit = column("第 $n 项数值", "例如 10", initialValue)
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
                out.add(row.valueEdit.text.toString())
                out.add(row.probEdit.text.toString())
            }
            for (row in convYRows) {
                out.add(row.valueEdit.text.toString())
                out.add(row.probEdit.text.toString())
            }
            return out
        }
        return fields.map { it.text.toString() }
    }

    private fun clearOutputs() {
        requestSeq++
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
        val loading = TextView(this).apply {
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
        plotExecutor.execute {
            val outcome = runCatching { computeAction() }
            runOnUiThread {
                if (request != requestSeq || isFinishing || isDestroyed) return@runOnUiThread
                resultsHost.removeAllViews()
                outcome.onSuccess { renderResult(it) }.onFailure { e ->
                    if (e is ToolInputException) showError(e.message ?: "输入不合法")
                    else showError(e.message ?: "计算出错")
                }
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
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            block.addView(TextView(this).apply {
                text = row.label
                textSize = 12f
                setTextColor(colorOnSurfaceVariant())
            })
            val tex = row.tex
            if (tex.isNullOrBlank()) {
                block.addView(TextView(this).apply {
                    text = row.text
                    textSize = if (row.isApproximate) 13f else 15f
                    typeface = Typeface.MONOSPACE
                    setTextColor(
                        if (row.isApproximate) colorOnSurfaceVariant() else colorOnSurface(),
                    )
                })
            } else {
                val texView = TexView(this).apply {
                    mathColors = this@ToolsActivity.mathColors()
                    fontSizePx = (if (row.isApproximate) 16f else 20f) *
                        resources.displayMetrics.scaledDensity
                    errorTextColor = colorOnSurface()
                    setResult(tex, row.text, false)
                }
                block.addView(
                    HorizontalScrollView(this).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(texView)
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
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
        val loading = TextView(this).apply {
            text = "计算中…"
            textSize = 14f
            setTextColor(colorOnSurfaceVariant())
            setPadding(0, dp(8), 0, dp(8))
        }
        resultsHost.addView(loading)
        plotExecutor.execute {
            val outcome = runCatching {
                if (isExplicit) computeExplicitPlot(values) else computeParametricPlot(values)
            }
            runOnUiThread {
                if (request == requestSeq && !isFinishing && !isDestroyed) {
                    resultsHost.removeAllViews()
                    outcome.onSuccess { renderResult(it) }.onFailure { e ->
                        if (e is ToolInputException) showError(e.message ?: "输入不合法")
                        else showError(e.message ?: "计算出错")
                    }
                }
            }
        }
    }

    private fun computeExplicitPlot(f: List<String>): ToolUiResult {
        val from = plotXMin
        val to = plotXMax
        val yMin = plotYMin
        val yMax = plotYMax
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
        if (::plotView.isInitialized) {
            plotView.visibility = android.view.View.GONE
            plotView.setPlot(null, chartColors())
        }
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

    /** 结果区 TexView 的配色：E-Ink 用灰阶，普通模式跟随主题角色。 */
    private fun mathColors(): MathColors {
        if (eInk) return MathPalette.eInk()
        return MathPalette.themed(
            onSurface = colorOnSurface(),
            primary = colorOf(
                com.google.android.material.R.attr.colorPrimary,
                com.google.android.material.R.attr.colorAccent,
                0xFF6750A4.toInt(),
            ),
            outline = colorOf(
                com.google.android.material.R.attr.colorOutlineVariant,
                com.google.android.material.R.attr.colorOutline,
                0xFFCAC4D0.toInt(),
            ),
            surface = colorSurface(),
        )
    }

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

    override fun onDestroy() {
        plotExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TOOL_NAME = "tools_extra_tool_name"
        const val MAX_RESULT_ROWS = 200
        const val KEY_TOOL = "tools_tool"
        const val KEY_TYPE = "tools_type"
        const val KEY_FIELDS = "tools_fields"
        val TOKEN_SPLIT = Regex("[\\s,，]+")
    }
}
