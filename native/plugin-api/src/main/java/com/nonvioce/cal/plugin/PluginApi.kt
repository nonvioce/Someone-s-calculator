package com.nonvioce.cal.plugin

import android.content.Context
import android.view.View

/** 插件 API 版本。宿主与 manifest.apiVersion 不兼容时拒绝加载。 */
const val PLUGIN_API_VERSION = 1

/** 插件入口接口：插件 classes.dex 中的 entry 类必须实现它并提供无参构造。 */
interface PluginEntry {
    fun onCreate(host: PluginHost)
}

/** 插件可用的宿主能力。 */
interface PluginHost {
    val context: Context

    /**
     * 注册一个工具页：由宿主 [com.nonvioce.cal.PluginToolHostActivity] 按
     * `pluginId + toolId` 承载，factory 在 UI 线程调用并返回要显示的 View。
     */
    fun registerToolPage(id: String, name: String, description: String, factory: (Context) -> View)

    /** 注册控制台命令；handler 收到参数串并返回一行/多行文本结果。 */
    fun registerConsoleCommand(name: String, help: String, handler: (String) -> String)

    /** 调用计算引擎同步求值（阻塞，禁止在主线程调用）。 */
    fun evaluate(expr: String): String
}

/** 宿主侧已注册的工具页描述。 */
data class PluginToolPage(
    val pluginId: String,
    val id: String,
    val name: String,
    val description: String,
    val factory: (Context) -> View,
)

/** 宿主侧已注册的控制台命令。 */
data class PluginConsoleCommand(
    val pluginId: String,
    val name: String,
    val help: String,
    val handler: (String) -> String,
)
