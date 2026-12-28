package com.nonvioce.cal.mcpplugin

import android.view.View
import com.nonvioce.cal.plugin.PluginEntry
import com.nonvioce.cal.plugin.PluginHost

/**
 * 「MCP 服务器」插件入口（批次 87，插件 API 3）。
 *
 * 把宿主计算引擎（Giac）以 Model Context Protocol 开放给 AI 客户端：插件在 App 进程内
 * 起一个本地 HTTP 服务器（Streamable HTTP，默认端口 8734，`POST /mcp`），只通过
 * [PluginHost.evaluate] 求值，不读写文件、不执行任意代码。
 *
 * 注册内容：
 *  · 工具页 `mcp-server`（「MCP 服务器」）：启停、端口、连接地址与工具说明；
 *  · 控制台命令 `mcp`：查看运行状态与连接地址。
 *
 * 纯插件限制（不依赖宿主 API 4）：没有前台服务，App 进程被系统回收后服务中断；
 * 也不提供会话变量与 LaTeX 工具（宿主插件 API 尚未暴露）。
 */
class McpServerPlugin : PluginEntry {

    override fun onCreate(host: PluginHost) {
        McpServerRuntime.attach(host)
        host.registerToolPage(
            TOOL_PAGE_ID,
            "MCP 服务器",
            "把计算引擎开放给 AI 客户端（MCP over HTTP）",
        ) { ctx -> McpServerPageView(ctx) as View }
        host.registerConsoleCommand("mcp", "查看 MCP 服务器状态与连接地址") { _ ->
            McpServerRuntime.statusText(host)
        }
    }

    companion object {
        const val TOOL_PAGE_ID = "mcp-server"
    }
}
