package com.nonvioce.cal.mathplugin

/**
 * 批次 25：折线图「光滑曲线」改用单调三次 Hermite 插值（PCHIP / Fritsch–Carlson）。
 *
 * 旧实现每段用水平控制点的三次 Bézier，数据点处斜率恒为 0，段与段之间出现
 * 明显「鼓包/平台」；Dart 侧用的是 fl_chart 的 isCurved（非单调约束），没有可照抄的
 * 自研算法，因此这里用标准的单调三次 Hermite：
 *  · 过每个数据点；
 *  · 每段内单调，不越过两端点（不会过冲）；
 *  · 局部极值点（相邻割线异号）切线为 0。
 * 纯 Kotlin 实现（无 Android 依赖），可直接 JVM 单测。
 */
data class CubicSegment(
    val x0: Double,
    val y0: Double,
    val c1x: Double,
    val c1y: Double,
    val c2x: Double,
    val c2y: Double,
    val x1: Double,
    val y1: Double,
)

object MonotoneCubic {

    /** PCHIP 切线：端点取相邻割线，内部用加权调和平均；割线异号/为零时切线为 0。 */
    fun tangents(xs: DoubleArray, ys: DoubleArray): DoubleArray {
        val n = minOf(xs.size, ys.size)
        if (n == 0) return DoubleArray(0)
        if (n == 1) return DoubleArray(1)
        val h = DoubleArray(n - 1) { xs[it + 1] - xs[it] }
        val d = DoubleArray(n - 1) {
            if (h[it] > 0.0 && h[it].isFinite()) (ys[it + 1] - ys[it]) / h[it] else 0.0
        }
        val m = DoubleArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) {
            if (d[i - 1] == 0.0 || d[i] == 0.0 || d[i - 1] * d[i] <= 0.0) {
                m[i] = 0.0
            } else {
                val w1 = 2.0 * h[i] + h[i - 1]
                val w2 = h[i] + 2.0 * h[i - 1]
                val denom = w1 / d[i - 1] + w2 / d[i]
                m[i] = if (denom == 0.0 || !denom.isFinite()) 0.0 else (w1 + w2) / denom
            }
        }
        return m
    }

    /** 每对相邻点生成一段三次 Hermite（转成 Bézier 控制点，供 Path.cubicTo 使用）。 */
    fun segments(xs: DoubleArray, ys: DoubleArray): List<CubicSegment> {
        val n = minOf(xs.size, ys.size)
        if (n < 2) return emptyList()
        val m = tangents(xs, ys)
        val out = ArrayList<CubicSegment>(n - 1)
        for (i in 0 until n - 1) {
            val h = xs[i + 1] - xs[i]
            if (h <= 0.0 || !h.isFinite()) continue
            out.add(
                CubicSegment(
                    x0 = xs[i],
                    y0 = ys[i],
                    c1x = xs[i] + h / 3.0,
                    c1y = ys[i] + m[i] * h / 3.0,
                    c2x = xs[i + 1] - h / 3.0,
                    c2y = ys[i + 1] - m[i + 1] * h / 3.0,
                    x1 = xs[i + 1],
                    y1 = ys[i + 1],
                ),
            )
        }
        return out
    }

    /** 在参数 t∈[0,1] 处求一段三次 Bézier 的 y（仅供单测/验证使用）。 */
    fun sampleY(segment: CubicSegment, t: Double): Double {
        val u = 1.0 - t
        return u * u * u * segment.y0 +
            3.0 * u * u * t * segment.c1y +
            3.0 * u * t * t * segment.c2y +
            t * t * t * segment.y1
    }
}
