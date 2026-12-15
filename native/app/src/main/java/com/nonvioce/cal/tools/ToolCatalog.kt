package com.nonvioce.cal.tools

/**
 * 工具导航页目录（批次 9c，对齐 Flutter `lib/plugins.dart` 的 `kTools`）。
 *
 * 17 个工具、顺序、名称、搜索关键词与 `kTools` 一一对应；纯 Kotlin，不依赖 Android，
 * 供 [com.nonvioce.cal.ToolsHomeActivity] 做搜索/网格，也供 JVM 单测与 Dart 清单核对。
 * `iconKey` 对应 `R.drawable.ic_tool_<iconKey>`（Material 图标名风格）。
 */
data class ToolCatalogEntry(
    val index: Int,
    val name: String,
    val iconKey: String,
    val keywords: List<String>,
) {
    /** 与 Dart `ToolPlugin.matches` 同口径：名称或关键词（含拼音首字母）大小写不敏感包含。 */
    fun matches(query: String): Boolean {
        val q = query.trim().lowercase(java.util.Locale.ROOT)
        if (q.isEmpty()) return true
        if (name.lowercase(java.util.Locale.ROOT).contains(q)) return true
        return keywords.any { it.lowercase(java.util.Locale.ROOT).contains(q) }
    }
}

object ToolCatalog {

    val entries: List<ToolCatalogEntry> = listOf(
        ToolCatalogEntry(0, "错位相减法", "functions", listOf("cuowei", "cwxj", "数列")),
        ToolCatalogEntry(1, "二项分布", "casino", listOf("binomial", "exbf", "概率")),
        ToolCatalogEntry(2, "超几何分布", "pie_chart", listOf("hypergeometric", "cjhf", "概率")),
        ToolCatalogEntry(3, "卷积分布列", "layers", listOf("convolution", "juanji", "jj")),
        ToolCatalogEntry(4, "卡方检验", "rule", listOf("chi square", "kfjy", "统计")),
        ToolCatalogEntry(5, "线性回归", "show_chart", listOf("regression", "xxhg", "统计")),
        ToolCatalogEntry(6, "混合方差", "balance", listOf("variance", "hhfc", "统计")),
        ToolCatalogEntry(7, "直方图统计", "bar_chart", listOf("histogram", "zft", "统计")),
        ToolCatalogEntry(8, "统计图表", "area_chart", listOf("chart", "tjth", "图表")),
        ToolCatalogEntry(9, "分组分配", "groups", listOf("stirling", "fzfp", "分组", "组合")),
        ToolCatalogEntry(10, "n 边形染色", "palette", listOf("coloring", "ranse", "染色", "图论")),
        ToolCatalogEntry(11, "对称变换", "swap_horiz", listOf("symmetry", "dcbh", "几何")),
        ToolCatalogEntry(12, "圆的方程", "circle", listOf("circle", "ydfc", "几何")),
        ToolCatalogEntry(13, "三点法向量", "view_in_ar", listOf("normal", "sdfxl", "向量", "立体几何")),
        ToolCatalogEntry(14, "二分法求根", "search", listOf("bisection", "effqg", "求根")),
        ToolCatalogEntry(15, "函数图像绘制", "timeline", listOf("plot", "hstx", "绘图")),
        ToolCatalogEntry(16, "参数方程绘图", "gesture", listOf("parametric", "csfc", "绘图")),
    )

    fun search(query: String): List<ToolCatalogEntry> = entries.filter { it.matches(query) }

    fun byName(name: String): ToolCatalogEntry? = entries.firstOrNull { it.name == name }
}
