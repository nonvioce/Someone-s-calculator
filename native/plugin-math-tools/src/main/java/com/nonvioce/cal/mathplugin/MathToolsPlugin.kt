package com.nonvioce.cal.mathplugin

import android.view.View
import com.nonvioce.cal.plugin.PluginEntry
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.ToolCatalog

/**
 * 「高中数学工具」官方插件入口（批次 65）。
 *
 * 注册 17 个工具页，id 按 ToolCatalog 顺序稳定生成：
 * `tool-01-cuowei` …；每个工具页由宿主 [PluginToolHostActivity] 承载，
 * factory 返回 [MathToolsPageView]。求值统一走 [PluginHost.evaluate]。
 */
class MathToolsPlugin : PluginEntry {

    override fun onCreate(host: PluginHost) {
        PluginEval.host = host
        for (entry in ToolCatalog.entries) {
            val id = TOOL_IDS.getOrNull(entry.index) ?: "tool-${entry.index + 1}"
            val name = entry.name
            host.registerToolPage(
                id,
                name,
                "高中数学工具：$name",
            ) { ctx -> MathToolsPageView(ctx, name) as View }
        }
    }

    companion object {
        val TOOL_IDS: List<String> = listOf(
            "tool-01-cuowei",
            "tool-02-binomial",
            "tool-03-hypergeometric",
            "tool-04-convolution",
            "tool-05-chi-square",
            "tool-06-regression",
            "tool-07-mixed-variance",
            "tool-08-histogram",
            "tool-09-statistical-charts",
            "tool-10-group-allocation",
            "tool-11-cycle-coloring",
            "tool-12-symmetry",
            "tool-13-circle-equation",
            "tool-14-vector-normal",
            "tool-15-bisection",
            "tool-16-function-plot",
            "tool-17-parametric-plot",
        )
    }
}
