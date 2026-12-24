package com.nonvioce.cal.ui

data class ChartColors(
    val series: List<Int>,
    val grid: Int,
    val label: Int,
    val stroke: Int,
    val background: Int,
    val textOnSeries: List<Int>,
    val eInk: Boolean,
) {
    fun seriesAt(i: Int): Int = series[i % series.size]
    fun onSeriesAt(i: Int): Int = textOnSeries[i % textOnSeries.size]
}

enum class ChartKind { HISTOGRAM, BAR, LINE, SCATTER, PIE, STACKED, RADAR }

data class ChartSpec(
    val kind: ChartKind,
    val labels: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
    val edges: List<Double> = emptyList(),
    val heights: List<Double> = emptyList(),
    val points: List<Pair<Double, Double>> = emptyList(),
    val line: List<Pair<Double, Double>> = emptyList(),
    /** 堆积条：组1 A、组1 B、组2 A、组2 B（比例 0..1）。 */
    val proportions: List<Double> = emptyList(),
    /** 折线图是否用光滑曲线（对齐 Dart 统计图表的「光滑曲线」选项）。 */
    val curved: Boolean = false,
    /** 线性回归散点图是否显示回归直线（批次 25 可取消/恢复，默认显示，对齐 Dart 版始终显示）。 */
    val showRegressionLine: Boolean = true,
)
