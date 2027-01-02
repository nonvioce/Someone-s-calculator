package com.nonvioce.cal.complexplugin

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

private fun resultText(
    scaffold: ComplexPageScaffold,
    text: String,
    color: Int = scaffold.theme.onSurface,
    bold: Boolean = false,
    sizeSp: Float = 14f,
): TextView = TextView(scaffold.hostContext).apply {
    this.text = text
    textSize = sizeSp
    setTextColor(color)
    if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    setPadding(0, scaffold.hostContext.dp(4), 0, scaffold.hostContext.dp(4))
    setLineSpacing(0f, 1.15f)
    setTextIsSelectable(true)
}

private fun addNoteLines(scaffold: ComplexPageScaffold, results: LinearLayout, notes: List<String>) {
    for (note in notes) {
        results.addView(
            resultText(scaffold, "提示：$note", scaffold.theme.onSurfaceVariant, sizeSp = 12f),
        )
    }
}

/** 页面 1：复积分。 */
internal class ComplexIntegralPageView(hostContext: Context) :
    ComplexPageScaffold(
        hostContext,
        "复积分",
        "输入 f(z)（变量 z，Giac 表达式）与围道。圆围道优先用留数定理 2πi·ΣRes，" +
            "无法可靠判定极点时回退自适应 Simpson 数值积分（64→256 段，显示误差估计）。结果精确值来自 Giac，近似位数跟宿主设置。",
        hostEInk(),
    ) {
    private val digits: Int = hostApproxDigits()
    private val fInput: EditText = field("f(z)（Giac 表达式）", "如 1/(z^2+1) 或 exp(z)/z^5", "1/(z^2+1)")
    private val editor = ContourEditor(this, Contour.Circle("0", "1/2"))
    private val results = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
    private val runButton: Button

    init {
        content.addView(
            presetRow(
                listOf(
                    "∮ dz/(z²+1), |z|=1/2" to {
                        applyPreset("1/(z^2+1)", Contour.Circle("0", "1/2"))
                    },
                    "∮ dz/(z²+1), |z-i|=1" to {
                        applyPreset("1/(z^2+1)", Contour.Circle("i", "1"))
                    },
                    "∮ e^z/z^5 dz, |z|=1" to {
                        applyPreset("exp(z)/z^5", Contour.Circle("0", "1"))
                    },
                    "∫ z² dz, 0→1+i" to {
                        applyPreset("z^2", Contour.Segment("0", "1+i"))
                    },
                    "∮ dz/z 矩形 [-1-i,1+i]" to {
                        applyPreset("1/z", Contour.Rectangle("-1-i", "2", "2"))
                    },
                    "∮ dz/(z²+1), z=e^{it}" to {
                        applyPreset("1/(z^2+1)", Contour.Custom("exp(i*t)", "0", "2*pi"))
                    },
                ),
            ),
        )
        runButton = actionButton("计算复积分") { run() }
        content.addView(runButton)
        addSectionTitle("结果")
        content.addView(results)
    }

    private fun applyPreset(f: String, contour: Contour) {
        if (isTaskBusy()) return
        fInput.setText(f)
        editor.setContour(contour)
        run()
    }

    private fun run() {
        if (isTaskBusy()) return
        val f = fInput.text.toString()
        val contour = try {
            editor.readContour()
        } catch (e: ComplexInputException) {
            showError(e.message ?: "输入有误")
            return
        }
        results.removeAllViews()
        results.addView(resultText(this, "计算中…", theme.onSurfaceVariant))
        startTask(
            runButton,
            { computeIntegral(f, contour, digits) },
            { out ->
                results.removeAllViews()
                results.addView(resultText(this, "围道：${contourLabel(contour)}", theme.onSurfaceVariant))
                if (out.exact != null) {
                    results.addView(resultText(this, "精确结果", bold = true))
                    results.addView(formulaView(out.exact, 20f))
                }
                results.addView(resultText(this, "数值近似（${digits} 位）：${out.approx}", bold = true))
                results.addView(resultText(this, "方法：${out.method}"))
                out.errorEstimate?.let {
                    results.addView(resultText(this, "估计误差：$it", theme.onSurfaceVariant, sizeSp = 12f))
                }
                out.note?.let {
                    results.addView(resultText(this, "提示：$it", theme.onSurfaceVariant, sizeSp = 12f))
                }
            },
            { e ->
                results.removeAllViews()
                results.addView(resultText(this, "错误：${e.message ?: "计算失败"}", theme.error))
            },
        )
    }

    private fun showError(msg: String) {
        results.removeAllViews()
        results.addView(resultText(this, "错误：$msg", theme.error))
    }
}

/** 页面 2：留数。 */
internal class ComplexResiduePageView(hostContext: Context) :
    ComplexPageScaffold(
        hostContext,
        "留数",
        "输入 f(z) 与点 z0（如 i、0、1/2），调用 Giac residue 求精确留数与 evalf 近似，" +
            "并尝试判定该点奇点类型。可选附圆围道 |z-z0|=1 的留数定理校核。",
        hostEInk(),
    ) {
    private val digits: Int = hostApproxDigits()
    private val fInput: EditText = field("f(z)（Giac 表达式）", "如 1/(z^2+1)", "1/(z^2+1)")
    private val pointInput: EditText = field("点 z0（复数）", "如 i、0、1/2", "i")
    private val checkSwitch: Switch = Switch(hostContext).apply {
        text = "附留数定理校核（圆围道 |z-z0|=1）"
        textSize = 13f
        setTextColor(theme.onSurface)
        setPadding(0, hostContext.dp(10), 0, 0)
    }
    private val results = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
    private val runButton: Button

    init {
        content.addView(
            presetRow(
                listOf(
                    "1/(z²+1) @ i" to { applyPreset("1/(z^2+1)", "i") },
                    "e^z/z^5 @ 0" to { applyPreset("exp(z)/z^5", "0") },
                    "1/(z-1)² @ 1" to { applyPreset("1/(z-1)^2", "1") },
                    "sin(z)/z @ 0" to { applyPreset("sin(z)/z", "0") },
                    "1/(z²+1) @ 0" to { applyPreset("1/(z^2+1)", "0") },
                ),
            ),
        )
        content.addView(checkSwitch)
        runButton = actionButton("计算留数") { run() }
        content.addView(runButton)
        addSectionTitle("结果")
        content.addView(results)
    }

    private fun applyPreset(f: String, point: String) {
        if (isTaskBusy()) return
        fInput.setText(f)
        pointInput.setText(point)
        run()
    }

    private fun run() {
        if (isTaskBusy()) return
        val f = fInput.text.toString()
        val point = pointInput.text.toString()
        val wantCheck = checkSwitch.isChecked
        results.removeAllViews()
        results.addView(resultText(this, "计算中…", theme.onSurfaceVariant))
        startTask(
            runButton,
            {
                val res = computeResidue(f, point, digits)
                val check = if (wantCheck) {
                    val trimmedPoint = cleanComplexNumberExpr(point, "点 z0")
                    runCatching {
                        val integral = computeIntegral(f, Contour.Circle(trimmedPoint, "1"), digits)
                        val twoPiRes = approxText("2*pi*i*(${res.exact})", digits)
                        Triple(integral, twoPiRes, trimmedPoint)
                    }
                } else {
                    null
                }
                Pair(res, check)
            },
            { (res, check) ->
                results.removeAllViews()
                results.addView(resultText(this, "精确留数", bold = true))
                results.addView(formulaView(res.exact, 20f))
                results.addView(resultText(this, "数值近似（${digits} 位）：${res.approx}", bold = true))
                if (res.kind != null) {
                    results.addView(resultText(this, "奇点类型：${res.kind}"))
                }
                if (check != null) {
                    check.onSuccess { (integral, twoPiRes, trimmedPoint) ->
                        results.addView(resultText(this, "留数定理校核（圆 |z-$trimmedPoint|=1）", bold = true))
                        twoPiRes?.let {
                            results.addView(resultText(this, "2πi·Res ≈ $it"))
                        }
                        results.addView(
                            resultText(this, "围道积分 ≈ ${integral.approx}（${integral.method}）"),
                        )
                        results.addView(
                            resultText(
                                this,
                                "提示：若圆内只有 z0 一个奇点，两者应相等；否则围道积分会包含圆内其它奇点。",
                                theme.onSurfaceVariant,
                                sizeSp = 12f,
                            ),
                        )
                    }.onFailure { e ->
                        results.addView(resultText(this, "围道积分失败：${e.message}", theme.error))
                    }
                }
            },
            { e ->
                results.removeAllViews()
                results.addView(resultText(this, "错误：${e.message ?: "计算失败"}", theme.error))
            },
        )
    }
}

/** 页面 3：围道与奇点分布图。 */
internal class ComplexPlanePageView(hostContext: Context) :
    ComplexPageScaffold(
        hostContext,
        "围道与奇点分布图",
        "绘制复平面（等比例 Re/Im 轴、网格与刻度），叠加所选围道及由 Giac 求出的极点 / 零点。" +
            "支持双指缩放、单指拖动与按钮缩放/复位；点击标记可查看信息。" +
            "极点用实心圆、零点用空心圆、可去奇点用圆环、本性奇点用方块表示；E-Ink 主题下白底黑线。",
        hostEInk(),
    ) {
    private val digits: Int = hostApproxDigits()
    private val fInput: EditText = field("f(z)（Giac 表达式）", "如 1/(z^2+1)", "1/(z^2+1)")
    private val editor = ContourEditor(this, Contour.Circle("0", "2"))
    private val plotView = ComplexPlaneView(hostContext).apply { eInk = this@ComplexPlanePageView.eInk }
    private val selectionLabel = resultText(
        this,
        "点击图中的极点 / 零点查看信息",
        theme.onSurfaceVariant,
        sizeSp = 12f,
    )
    private val results = LinearLayout(hostContext).apply { orientation = LinearLayout.VERTICAL }
    private val runButton: Button

    init {
        content.addView(
            presetRow(
                listOf(
                    "1/(z²+1), |z|=2" to { applyPreset("1/(z^2+1)", Contour.Circle("0", "2")) },
                    "(z²-1)/(z-1), 矩形" to { applyPreset("(z^2-1)/(z-1)", Contour.Rectangle("-2-i", "4", "2")) },
                    "e^z/z^5, |z|=1" to { applyPreset("exp(z)/z^5", Contour.Circle("0", "1")) },
                    "1/z, 线段 1→-1+i" to { applyPreset("1/z", Contour.Segment("1", "-1+i")) },
                    "tan(z), |z|=1" to { applyPreset("tan(z)", Contour.Circle("0", "1")) },
                ),
            ),
        )
        runButton = actionButton("绘制围道与奇点") { run() }
        content.addView(runButton)
        addSectionTitle("复平面图")
        content.addView(
            plotView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                hostContext.dp(420),
            ),
        )
        val zoomRow = LinearLayout(hostContext).apply { orientation = LinearLayout.HORIZONTAL }
        zoomRow.addView(compactButton("放大 +") { plotView.zoomBy(1.4) })
        zoomRow.addView(compactButton("缩小 −") { plotView.zoomBy(1.0 / 1.4) })
        zoomRow.addView(compactButton("复位") { plotView.resetView() })
        content.addView(zoomRow)
        content.addView(selectionLabel)
        plotView.onSingularitySelected = { s ->
            if (s == null) {
                selectionLabel.text = "点击图中的极点 / 零点查看信息"
                selectionLabel.setTextColor(theme.onSurfaceVariant)
            } else {
                val mark = if (s.isZero) "零点" else "奇点"
                selectionLabel.text = "已选$mark：z = ${s.point}    (${s.re}, ${s.im})    ${s.kind}"
                selectionLabel.setTextColor(theme.onSurface)
            }
        }
        content.addView(results)
    }

    private fun applyPreset(f: String, contour: Contour) {
        if (isTaskBusy()) return
        fInput.setText(f)
        editor.setContour(contour)
        run()
    }

    private fun run() {
        if (isTaskBusy()) return
        val f = fInput.text.toString()
        val contour = try {
            editor.readContour()
        } catch (e: ComplexInputException) {
            results.removeAllViews()
            results.addView(resultText(this, "错误：${e.message}", theme.error))
            return
        }
        results.removeAllViews()
        results.addView(resultText(this, "计算中…", theme.onSurfaceVariant))
        startTask(
            runButton,
            { computePlot(f, contour, digits) },
            { plot ->
                results.removeAllViews()
                plotView.setPlot(plot)
                selectionLabel.text = "点击图中的极点 / 零点查看信息"
                selectionLabel.setTextColor(theme.onSurfaceVariant)
                results.addView(resultText(this, "f(z) =", theme.onSurfaceVariant))
                results.addView(formulaView(cleanFunctionExpr(f, "f(z)"), 18f))
                results.addView(resultText(this, "围道：${plot.contourLabel}", bold = true))
                if (plot.singularities.isEmpty()) {
                    results.addView(
                        resultText(
                            this,
                            "未检测到极点或零点（可能该函数无零点极点，或超越函数需看下方提示）。",
                            theme.onSurfaceVariant,
                        ),
                    )
                } else {
                    val poles = plot.singularities.count { !it.isZero }
                    val zeros = plot.singularities.count { it.isZero }
                    results.addView(resultText(this, "检测到 $poles 个极点、$zeros 个零点：", bold = true))
                    for (s in plot.singularities) {
                        val mark = if (s.isZero) "○ 零点" else "● 奇点"
                        results.addView(
                            resultText(
                                this,
                                "$mark  z = ${s.point}    (${s.re}, ${s.im})    ${s.kind}",
                            ),
                        )
                    }
                }
                addNoteLines(this, results, plot.notes)
            },
            { e ->
                results.removeAllViews()
                results.addView(resultText(this, "错误：${e.message ?: "计算失败"}", theme.error))
            },
        )
    }
}
