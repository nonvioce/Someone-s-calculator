package com.nonvioce.cal.mathplugin

import com.nonvioce.cal.tools.ToolInputException
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * 批次 4：绘图采样的纯计算层（无 Android 依赖）。
 *
 * 与 Dart 侧 `lib/tools/plot_sample_core.dart` 逐函数对应：同样的采样点数公式、
 * 同样的校验文案、同样的 NaN / ±Inf 抬笔与 Liang–Barsky 裁剪。
 * golden 由 Dart 生成，本类在 JVM 单测里重放比对。
 */
data class PlotPoint(val x: Double, val y: Double) {
    val isFinite: Boolean get() = x.isFinite() && y.isFinite()
}

/** 曲线是否至少有一个有限点（全 NaN/Inf 时 UI 应显示「没有可绘制的有限点」）。 */
fun segmentsHaveFinitePoints(segments: List<List<PlotPoint>>): Boolean =
    segments.any { seg -> seg.any { it.isFinite } }

data class PlotMargins(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * 绘图区域边距：随 SP 字号缩放，避免大字体下刻度标签被裁掉。
 * 默认 10sp 时与旧常量几乎一致，字号放大时按标签高度/宽度让出空间。
 */
fun plotMargins(width: Int, height: Int, textSize: Float, density: Float): PlotMargins {
    val labelGap = kotlin.math.max(26f * density, textSize * 1.2f + 6f * density)
    val left = kotlin.math.max(46f * density, textSize * 5f)
    val right = width - 12f * density
    val top = 12f * density
    val bottom = height - labelGap
    return PlotMargins(left, top, right, bottom)
}

data class ParametricSpec(
    val tMin: Double,
    val tMax: Double,
    val step: Double,
    val count: Int,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("tMin", tMin)
        .put("tMax", tMax)
        .put("step", step)
        .put("count", count)
}

data class PlotSeriesData(
    val count: Int,
    val points: List<PlotPoint>,
    val segments: List<List<PlotPoint>>,
    val breaks: List<Int>,
    val closed: Boolean,
)

/** JSON 不能表示 NaN/±Infinity：与 Dart 侧统一编码成三个字符串。 */
fun plotNumber(v: Double): Any = when {
    v.isNaN() -> "NaN"
    v.isInfinite() -> if (v > 0) "Infinity" else "-Infinity"
    else -> v
}

fun plotPointJson(p: PlotPoint): JSONObject =
    JSONObject().put("x", plotNumber(p.x)).put("y", plotNumber(p.y))

private fun pointsJson(ps: List<PlotPoint>): JSONArray {
    val arr = JSONArray()
    for (p in ps) arr.put(plotPointJson(p))
    return arr
}

fun plotSeriesJson(d: PlotSeriesData): JSONObject {
    val segments = JSONArray()
    for (seg in d.segments) segments.put(pointsJson(seg))
    return JSONObject()
        .put("count", d.count)
        .put("points", pointsJson(d.points))
        .put("breaks", JSONArray(d.breaks))
        .put("segmentCount", d.segments.size)
        .put("segments", segments)
        .put("closed", d.closed)
        .put("first", plotPointJson(d.points.first()))
        .put("last", plotPointJson(d.points.last()))
}

fun decodePlotNumber(v: Any?): Double = when (v) {
    is Number -> v.toDouble()
    "NaN" -> Double.NaN
    "Infinity" -> Double.POSITIVE_INFINITY
    "-Infinity" -> Double.NEGATIVE_INFINITY
    else -> throw IllegalArgumentException("不是合法的绘图数值：$v")
}

fun decodePlotNumbers(raw: JSONArray): List<Double> =
    List(raw.length()) { i -> decodePlotNumber(raw.get(i)) }

private fun checkRange(lo: Double, hi: Double, label: String) {
    if (!lo.isFinite() || !hi.isFinite()) {
        throw ToolInputException("${label}范围必须是有限数")
    }
    if (lo >= hi) {
        throw ToolInputException("${label}最小值必须小于最大值")
    }
}

fun explicitSampleCount(
    from: Double,
    to: Double,
    perUnit: Double = 60.0,
    minCount: Int = 200,
    maxCount: Int = 2000,
): Int {
    checkRange(from, to, "横轴")
    if (!perUnit.isFinite() || perUnit <= 0.0) {
        throw ToolInputException("每单位采样点数必须是有限正数")
    }
    if (minCount < 2 || maxCount < minCount) {
        throw ToolInputException("采样点数上下限不合法")
    }
    val raw = ((to - from) * perUnit).roundToLong()
    if (raw < minCount) return minCount
    if (raw > maxCount) return maxCount
    return raw.toInt()
}

fun planExplicitCount(
    expr: String,
    from: Double,
    to: Double,
    perUnit: Double = 60.0,
): Int {
    if (expr.trim().isEmpty()) throw ToolInputException("请填写函数表达式")
    return explicitSampleCount(from, to, perUnit = perUnit)
}

fun planExplicitRequest(
    expr: String,
    from: Double,
    to: Double,
    perUnit: Double = 60.0,
): JSONObject = JSONObject().put("count", planExplicitCount(expr, from, to, perUnit))

fun plotXAt(i: Int, count: Int, from: Double, to: Double): Double {
    if (!from.isFinite() || !to.isFinite()) {
        throw ToolInputException("采样区间必须是有限数")
    }
    if (from >= to) {
        throw ToolInputException("采样区间左端点必须小于右端点")
    }
    if (count < 2) {
        throw ToolInputException("采样点数至少为 2")
    }
    return from + i * (to - from) / (count - 1)
}

private fun breakIndices(points: List<PlotPoint>): List<Int> {
    val out = ArrayList<Int>()
    for (i in points.indices) {
        if (!points[i].isFinite) out.add(i)
    }
    return out
}

/** 遇到 NaN / ±Inf 就抬笔：断成多段有限折线，不连线也不当 0。 */
fun splitPlotSegments(points: List<PlotPoint>): List<List<PlotPoint>> {
    val out = ArrayList<List<PlotPoint>>()
    var cur = ArrayList<PlotPoint>()
    for (p in points) {
        if (!p.isFinite) {
            if (cur.isNotEmpty()) {
                out.add(cur)
                cur = ArrayList()
            }
            continue
        }
        cur.add(p)
    }
    if (cur.isNotEmpty()) out.add(cur)
    return out
}

private fun clipSegment(
    a: PlotPoint,
    b: PlotPoint,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): Pair<PlotPoint, PlotPoint>? {
    var t0 = 0.0
    var t1 = 1.0
    val dx = b.x - a.x
    val dy = b.y - a.y

    fun clip(p: Double, q: Double): Boolean {
        if (p == 0.0) return q >= 0.0
        val r = q / p
        if (p < 0.0) {
            if (r > t1) return false
            if (r > t0) t0 = r
        } else {
            if (r < t0) return false
            if (r < t1) t1 = r
        }
        return true
    }

    if (!clip(-dx, a.x - xMin)) return null
    if (!clip(dx, xMax - a.x)) return null
    if (!clip(-dy, a.y - yMin)) return null
    if (!clip(dy, yMax - a.y)) return null
    if (t0 > t1) return null

    fun at(t: Double) = PlotPoint(a.x + t * dx, a.y + t * dy)
    val p = if (t0 == 0.0) a else at(t0)
    val q = if (t1 == 1.0) b else at(t1)
    if (!p.isFinite || !q.isFinite) return null
    return p to q
}

fun clipPlotSegments(
    segments: List<List<PlotPoint>>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): List<List<PlotPoint>> {
    checkRange(xMin, xMax, "横轴")
    checkRange(yMin, yMax, "纵轴")
    val out = ArrayList<List<PlotPoint>>()
    for (seg in segments) {
        var cur: ArrayList<PlotPoint>? = null
        var prevEnd: PlotPoint? = null
        for (i in 0 until seg.size - 1) {
            val a = seg[i]
            val b = seg[i + 1]
            if (!a.isFinite || !b.isFinite) {
                cur = null
                prevEnd = null
                continue
            }
            val clipped = clipSegment(a, b, xMin, xMax, yMin, yMax)
            if (clipped == null) {
                cur = null
                prevEnd = null
                continue
            }
            val (p, q) = clipped
            val chain = cur
            if (chain != null && prevEnd != null && prevEnd.x == p.x && prevEnd.y == p.y) {
                chain.add(q)
            } else {
                val created = arrayListOf(p, q)
                cur = created
                out.add(created)
            }
            prevEnd = q
        }
    }
    return out
}

fun buildExplicitSeries(
    ys: List<Double>,
    from: Double,
    to: Double,
    yMin: Double? = null,
    yMax: Double? = null,
): PlotSeriesData {
    checkRange(from, to, "横轴")
    if (ys.size < 2) throw ToolInputException("采样点数至少为 2")
    if ((yMin == null) != (yMax == null)) {
        throw ToolInputException("纵轴范围必须同时给出上下界")
    }
    val points = List(ys.size) { i -> PlotPoint(plotXAt(i, ys.size, from, to), ys[i]) }
    var segments = splitPlotSegments(points)
    if (yMin != null && yMax != null) {
        segments = clipPlotSegments(segments, from, to, yMin, yMax)
    }
    return PlotSeriesData(
        count = points.size,
        points = points,
        segments = segments,
        breaks = breakIndices(points),
        closed = false,
    )
}

private fun parsePlotDouble(raw: String): Double? {
    val t = raw.trim()
    return when (t) {
        "Infinity", "+Infinity" -> Double.POSITIVE_INFINITY
        "-Infinity" -> Double.NEGATIVE_INFINITY
        "NaN" -> Double.NaN
        else -> t.toDoubleOrNull()
    }
}

fun planParametricRequest(
    xExpr: String,
    yExpr: String,
    tMinRaw: String,
    tMaxRaw: String,
    stepRaw: String,
): ParametricSpec {
    if (xExpr.trim().isEmpty() || yExpr.trim().isEmpty()) {
        throw ToolInputException("请填写 x(t) 和 y(t) 表达式")
    }
    val tMin = parsePlotDouble(tMinRaw)
    val tMax = parsePlotDouble(tMaxRaw)
    val step = parsePlotDouble(stepRaw)
    if (tMin == null || tMax == null || step == null) {
        throw ToolInputException("请输入有效的 t 范围与步长")
    }
    if (!tMin.isFinite() || !tMax.isFinite() || !step.isFinite()) {
        throw ToolInputException("t 范围与步长必须是有限数")
    }
    if (tMin >= tMax) throw ToolInputException("t 最小值必须小于 t 最大值")
    if (step <= 0.0) throw ToolInputException("步长必须大于 0")
    val ratio = (tMax - tMin) / step
    val raw = if (ratio >= 1999.0) 2000L else ratio.roundToLong() + 1
    val n = when {
        raw < 2L -> 2
        raw > 2000L -> 2000
        else -> raw.toInt()
    }
    return ParametricSpec(tMin = tMin, tMax = tMax, step = step, count = n)
}

fun isParametricClosed(points: List<PlotPoint>, eps: Double = 1e-9): Boolean {
    if (points.size < 2) return false
    val first = points.first()
    val last = points.last()
    if (!first.isFinite || !last.isFinite) return false
    var minX = first.x
    var maxX = first.x
    var minY = first.y
    var maxY = first.y
    for (p in points) {
        if (!p.isFinite) continue
        minX = min(minX, p.x)
        maxX = max(maxX, p.x)
        minY = min(minY, p.y)
        maxY = max(maxY, p.y)
    }
    val span = max(maxX - minX, maxY - minY)
    val scale = if (span > 0) span else 1.0
    val dx = last.x - first.x
    val dy = last.y - first.y
    return sqrt(dx * dx + dy * dy) <= eps * scale
}

fun buildParametricSeries(
    xs: List<Double>,
    ys: List<Double>,
    xMin: Double? = null,
    xMax: Double? = null,
    yMin: Double? = null,
    yMax: Double? = null,
): PlotSeriesData {
    if (xs.isEmpty() || ys.isEmpty()) throw ToolInputException("采样结果为空")
    val n = min(xs.size, ys.size)
    val points = List(n) { i -> PlotPoint(xs[i], ys[i]) }
    var segments = splitPlotSegments(points)
    val hasRect = xMin != null || xMax != null || yMin != null || yMax != null
    if (hasRect) {
        if (xMin == null || xMax == null || yMin == null || yMax == null) {
            throw ToolInputException("裁剪范围必须同时给出上下界")
        }
        segments = clipPlotSegments(segments, xMin, xMax, yMin, yMax)
    }
    return PlotSeriesData(
        count = n,
        points = points,
        segments = segments,
        breaks = breakIndices(points),
        closed = isParametricClosed(points),
    )
}
