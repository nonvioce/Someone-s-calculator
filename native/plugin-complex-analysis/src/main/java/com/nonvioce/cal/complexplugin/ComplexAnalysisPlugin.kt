package com.nonvioce.cal.complexplugin

import android.view.View
import com.nonvioce.cal.plugin.PluginEntry
import com.nonvioce.cal.plugin.PluginHost

/**
 * 「复变函数」插件入口（批次 101，插件 API 3）。
 *
 * 注册 3 个工具页，计算全部走宿主 [PluginHost.evaluate]（Giac）：
 *  · 复积分：圆 / 线段 / 矩形 / 自定义参数化围道，优先留数定理，兜底参数化积分与数值 Simpson；
 *  · 留数：residue(f, z, z0) 精确 + evalf 近似，附奇点类型与可选圆围道校核；
 *  · 围道与奇点图：自绘复平面，叠加围道曲线与极点/零点标记。
 */
class ComplexAnalysisPlugin : PluginEntry {
    override fun onCreate(host: PluginHost) {
        ComplexEval.host = host
        host.registerToolPage(
            PAGE_INTEGRAL,
            "复积分",
            "复变函数：沿圆 / 线段 / 矩形 / 自定义围道求复积分（留数定理 / 参数化积分）",
        ) { ctx -> ComplexIntegralPageView(ctx) as View }
        host.registerToolPage(
            PAGE_RESIDUE,
            "留数",
            "复变函数：求函数在指定点的留数、奇点类型，可做圆围道定理校核",
        ) { ctx -> ComplexResiduePageView(ctx) as View }
        host.registerToolPage(
            PAGE_PLANE,
            "围道与奇点图",
            "复变函数：绘制复平面上的围道与极点 / 零点分布图",
        ) { ctx -> ComplexPlanePageView(ctx) as View }
    }

    companion object {
        const val PAGE_INTEGRAL = "complex-integral"
        const val PAGE_RESIDUE = "complex-residue"
        const val PAGE_PLANE = "complex-plane"
    }
}
