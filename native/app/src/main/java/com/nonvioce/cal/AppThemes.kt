package com.nonvioce.cal

import android.app.Activity
import android.content.Context
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 当前生效主题的解析结果。
 *
 * · [storageValue]：实际生效的选择值（插件主题不可用时回落 `default`；旧版 `"eink"` 命中
 *   主题插件时规范化为 `plugin:<pluginId>:<themeId>`），Activity 在 onResume 用它判断是否重建；
 * · [palette]：插件主题配色；内置主题（默认 / 樱花）为 null，视图沿用 MD3 属性取色。
 */
data class ResolvedTheme(
    val storageValue: String,
    val builtin: AppTheme,
    val palette: ThemePalette?,
    val title: String,
)

/**
 * 主题落地入口（批次 25；批次 86 改为支持插件主题）。
 *
 * · DEFAULT：沿用 Theme.Cal（MD3 DayNight + API31+ 动态取色）；
 * · SAKURA：套 Theme.Cal.Sakura，全部颜色通过 MD3 语义角色覆盖；
 * · 插件主题（如 E-Ink 主题插件）：palette 非空，视图按 [ThemePalette] 的语义角色取色。
 *
 * 必须在 Activity.onCreate 里、构建任何视图前调用；DynamicColors 的
 * onActivityPreCreated 回调早于 onCreate，因此这里 setTheme 能覆盖动态取色。
 */
object AppThemes {
    fun apply(activity: Activity, theme: AppTheme) {
        if (theme == AppTheme.SAKURA) {
            activity.setTheme(R.style.Theme_Cal_Sakura)
        }
    }

    /** Sakura 是固定浅色主题：深色系统模式下系统栏图标也应保持深色。 */
    fun prefersLightSystemBars(theme: AppTheme): Boolean = theme == AppTheme.SAKURA

    /**
     * 解析当前主题：
     *  · 内置主题值 → 对应 [AppTheme]，palette = null；
     *  · `plugin:<pluginId>:<themeId>` → 查已启用插件注册的主题；
     *  · 旧版 `"eink"` → 按主题 id 匹配已注册的插件主题（E-Ink 主题插件的 id 就是 `eink`）；
     *  · 插件主题未安装 / 未启用 → 回落默认主题。
     */
    fun resolve(context: Context): ResolvedTheme {
        val value = AppSettings.themeValue(context)
        val builtin = AppTheme.from(value)
        if (builtin != null) return ResolvedTheme(value, builtin, null, builtin.label)
        val ref = AppSettings.parsePluginThemeValue(value)
        val registered = when {
            ref != null -> PluginManager.findTheme(context, ref.first, ref.second)
            value == AppSettings.LEGACY_EINK_VALUE -> PluginManager.findThemeById(context, value)
            else -> null
        }
        if (registered != null) {
            return ResolvedTheme(
                storageValue = registered.storageValue,
                builtin = AppTheme.DEFAULT,
                palette = registered.theme.palette,
                title = registered.theme.name,
            )
        }
        return ResolvedTheme(
            storageValue = AppTheme.DEFAULT.storageValue,
            builtin = AppTheme.DEFAULT,
            palette = null,
            title = AppTheme.DEFAULT.label,
        )
    }

    /** 当前插件主题配色；内置主题或插件主题不可用时为 null。 */
    fun palette(context: Context): ThemePalette? = resolve(context).palette

    /** 生效主题标识：Activity 在 onResume 用它判断是否需要重建界面。 */
    fun key(context: Context): String = resolve(context).storageValue

    /** 系统栏图标深浅：插件主题按 palette.lightSystemBars，内置主题按 [prefersLightSystemBars]。 */
    fun prefersLightSystemBars(context: Context): Boolean {
        val resolved = resolve(context)
        return resolved.palette?.lightSystemBars ?: prefersLightSystemBars(resolved.builtin)
    }

    /** 当前是否为灰阶 / E-Ink 风格主题（供 PluginHost.isEInk() 使用）。 */
    fun isMonochrome(context: Context): Boolean = palette(context)?.monochrome == true
}
