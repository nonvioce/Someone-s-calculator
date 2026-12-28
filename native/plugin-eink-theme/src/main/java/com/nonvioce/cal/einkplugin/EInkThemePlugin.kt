package com.nonvioce.cal.einkplugin

import com.nonvioce.cal.plugin.PluginEntry
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.plugin.PluginTheme
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 「E-Ink 主题」插件入口（批次 86，API 3）。
 *
 * 批次 25～85 里 E-Ink 是宿主内置主题；批次 86 起宿主只内置「默认 / 樱花」，
 * E-Ink 移出本体由本插件通过 [PluginHost.registerTheme] 注册。用户在
 * 「设置 → 主题」里选中后以 `plugin:eink-theme:eink` 持久化；旧存档里的
 * `eInk=true` / `"eink"` 由宿主按主题 id `eink` 自动迁移到本插件（未安装则回落默认）。
 *
 * 配色与旧内置 E-Ink 主题保持一致：白底、纯黑主色/描边、次级文字 #444444、
 * 键面与对话框加 1dp 描边、状态栏/导航栏用深色图标；`monochrome = true` 让
 * [PluginHost.isEInk] 继续返回 true，兼容按 E-Ink 分支绘图的已有插件（如数学工具）。
 */
class EInkThemePlugin : PluginEntry {

    override fun onCreate(host: PluginHost) {
        host.registerTheme(
            PluginTheme(
                id = THEME_ID,
                name = THEME_NAME,
                palette = PALETTE,
                description = "白底黑字灰阶主题：去掉动态取色与阴影，适合墨水屏与强光环境阅读",
            ),
        )
    }

    companion object {
        /** 主题 id：同时是旧版存储值 `"eink"` 的迁移匹配键。 */
        const val THEME_ID = "eink"

        /** 设置页主题单选列表里的显示名。 */
        const val THEME_NAME = "E-Ink"

        /**
         * E-Ink 调色板（与批次 25 内置实现逐项对齐）。
         * 用十六进制字面量而非 android.graphics.Color，避免纯 JVM 单测触碰 Android 桩类。
         */
        val PALETTE = ThemePalette(
            background = 0xFFFFFFFF.toInt(),
            surface = 0xFFFFFFFF.toInt(),
            surfaceVariant = 0xFFFFFFFF.toInt(),
            onSurface = 0xFF000000.toInt(),
            onSurfaceVariant = 0xFF444444.toInt(),
            primary = 0xFF000000.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            outline = 0xFF000000.toInt(),
            error = 0xFF000000.toInt(),
            hint = 0xFF888888.toInt(),
            outlineWidthDp = 1,
            lightSystemBars = true,
            monochrome = true,
            ripple = 0x33000000,
        )
    }
}
