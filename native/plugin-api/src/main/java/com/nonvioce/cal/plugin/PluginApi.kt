package com.nonvioce.cal.plugin

import android.content.Context
import android.view.View

/** 插件 API 版本。宿主与 manifest.apiVersion 不兼容时拒绝加载。 */
const val PLUGIN_API_VERSION = 3

/** 插件入口接口：插件 classes.dex 中的 entry 类必须实现它并提供无参构造。 */
interface PluginEntry {
    fun onCreate(host: PluginHost)
}

/**
 * 插件主题配色（批次 86，API 3）：宿主界面按语义角色取色，不依赖 MD3 主题属性。
 *
 * 插件注册主题时提供一套完整配色；用户在「设置 → 主题」里选中后，宿主各页面
 * 按这里的颜色绘制（内置主题「默认 / 樱花」仍走 MD3 属性取色，不使用本类）。
 */
data class ThemePalette(
    /** 页面 / 窗口底色。 */
    val background: Int,
    /** 工具栏、面板、输入区、对话框底色。 */
    val surface: Int,
    /** 次级表面（如控制台补全条）。 */
    val surfaceVariant: Int,
    /** 主文字 / 图标。 */
    val onSurface: Int,
    /** 次要文字。 */
    val onSurfaceVariant: Int,
    /** 强调色：链接、滑块、选中项、主按钮底。 */
    val primary: Int,
    /** 强调色上的文字 / 图标。 */
    val onPrimary: Int,
    /** 分隔线、描边、选中指示描边。 */
    val outline: Int,
    /** 错误文字。 */
    val error: Int,
    /** 输入提示文字；同时用作公式排版里较淡的线条色。 */
    val hint: Int,
    /** >0 时键面 / 对话框 / 导航选中项加该宽度（dp）的描边；0 为无描边。 */
    val outlineWidthDp: Int = 0,
    /** true = 浅底主题：状态栏 / 导航栏图标用深色（深色系统模式下也保持）。 */
    val lightSystemBars: Boolean = false,
    /** 灰阶 / 高对比风格：PluginHost.isEInk() 返回 true，兼容旧插件的 E-Ink 分支。 */
    val monochrome: Boolean = false,
    /** 图标按钮水波纹按压色。 */
    val ripple: Int = 0x1F000000,
)

/**
 * 插件注册的主题（批次 86，API 3）。
 *
 * 插件在 [PluginEntry.onCreate] 里调用 [PluginHost.registerTheme] 提交；主题 id 同一插件内
 * 不能重复，用户选中后以 `plugin:<pluginId>:<themeId>` 持久化到宿主设置。
 */
data class PluginTheme(
    val id: String,
    val name: String,
    val palette: ThemePalette,
    val description: String = "",
) {
    companion object {
        private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9_-]{0,31}$")

        fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)
    }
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

    /**
     * 批次 79（API 2）：创建公式渲染 View。
     *
     * 宿主用数学排版渲染 [tex]（不缩字号、超宽横向滚动），TeX 解析失败或为空时
     * 退回 [plainText]；[fontSizeSp] 为基准字号（sp）。返回的 View 可直接加进
     * 插件的 `LinearLayout`。只支持 `apiVersion >= 2` 的宿主调用。
     */
    fun createFormulaView(context: Context, tex: String, plainText: String, fontSizeSp: Float): View

    /**
     * 批次 79（API 2）：宿主设置里的近似小数位数（0..15；默认 10，对应设置页滑动条）。
     * 工具页用它做 `N[...]`/近似行排版，避免插件硬编码位数与宿主设置不一致。
     */
    fun approxDigits(): Int

    /**
     * 批次 79（API 2）：宿主当前是否为灰阶 / E-Ink 风格主题（当前生效的插件主题
     * palette.monochrome = true）。批次 86 起 E-Ink 由主题插件提供，语义不变。
     */
    fun isEInk(): Boolean

    /**
     * 批次 86（API 3）：注册一个主题，用户可在「设置 → 主题」里选择。
     *
     * [PluginTheme.id] 必须匹配 `^[a-z0-9][a-z0-9_-]{0,31}$` 且同一插件内不重复，
     * [PluginTheme.name] 不能为空；不满足抛 [IllegalArgumentException]，该插件加载失败。
     */
    fun registerTheme(theme: PluginTheme)
}

/**
 * 插件工具页**可选**实现的状态保存接口（批次 91）。
 *
 * 宿主在 [com.nonvioce.cal.PluginToolHostActivity] 里用 `is` 判断后调用，
 * 老插件不实现也不会受影响（不会破坏 API 3 的二进制兼容）。
 */
interface PluginStatefulView {
    /** 把当前页面状态写进 [outState]（宿主在 onSaveInstanceState 调用）。 */
    fun savePluginState(outState: android.os.Bundle)

    /** 用 [savedState] 恢复页面状态；null 表示无存档（宿主在 onCreate 创建 View 后调用）。 */
    fun restorePluginState(savedState: android.os.Bundle?)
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
