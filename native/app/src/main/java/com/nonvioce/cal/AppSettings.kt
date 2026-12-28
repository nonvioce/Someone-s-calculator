package com.nonvioce.cal

import android.content.Context
import android.content.SharedPreferences

/**
 * 内置主题（批次 25）：默认浅色 MD3 / 樱花。
 *
 * 批次 86：E-Ink 与其它扩展主题统一由插件注册（[com.nonvioce.cal.plugin.PluginHost.registerTheme]），
 * 不再是内置枚举值。旧存档里的 `eInk` 布尔键 / `"eink"` 字符串在 [AppSettings.themeValue] 里
 * 迁移为旧版 E-Ink 主题 id（[LEGACY_EINK_VALUE]），由 [AppThemes.resolve] 匹配主题插件；
 * 对应插件未安装 / 未启用时回落 [AppTheme.DEFAULT]。
 */
enum class AppTheme(val storageValue: String, val label: String) {
    DEFAULT("default", "默认（浅色 MD3）"),
    SAKURA("sakura", "樱花"),
    ;

    companion object {
        fun from(raw: String?): AppTheme? =
            entries.firstOrNull { it.storageValue == raw }
    }
}

/**
 * 全局设置（批次 6），对照 Dart `lib/settings.dart` 的 AppSettings。
 *
 * 原生设置项（批次 52 起移除 MCP 端口）：
 *  1. `approxDigits` 默认 10，范围 0..15（计算器与工具页的「近似」都用这个位数）；
 *  2. `theme`        主题选择存储值：内置主题 `default` / `sakura`，或插件主题
 *                     `plugin:<pluginId>:<themeId>`（批次 86）。
 *
 * 持久化沿用原生已有的 `SharedPreferences("settings")`；键名与 Dart
 * `settings.json` 的字段名保持一致，方便后续互导。读写都做范围校验：
 * 存档里的非法值直接回落到默认值，绝不把坏数据带到界面。
 */
object AppSettings {

    const val PREFS = "settings"
    const val KEY_APPROX_DIGITS = "approxDigits"
    /** 旧版 E-Ink 布尔键：只用于迁移旧存档；新写入同步为「是否选中的旧版 E-Ink 主题 id」。 */
    const val KEY_EINK = "eInk"
    const val KEY_THEME = "theme"
    const val KEY_APPROXIMATE = "approximate"

    const val DEFAULT_APPROX_DIGITS = 10
    const val MIN_DIGITS = 0
    const val MAX_DIGITS = 15

    /** 插件主题存储值前缀：`plugin:<pluginId>:<themeId>`。 */
    const val PLUGIN_THEME_PREFIX = "plugin:"

    /** 旧版内置 E-Ink 主题的存储值（批次 25～85 写入）：按主题 id 匹配已注册的插件主题。 */
    const val LEGACY_EINK_VALUE = "eink"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isValidDigits(digits: Int): Boolean = digits in MIN_DIGITS..MAX_DIGITS

    fun approxDigits(context: Context): Int {
        val d = prefs(context).getInt(KEY_APPROX_DIGITS, DEFAULT_APPROX_DIGITS)
        return if (isValidDigits(d)) d else DEFAULT_APPROX_DIGITS
    }

    fun setApproxDigits(context: Context, digits: Int) {
        if (!isValidDigits(digits)) return
        prefs(context).edit().putInt(KEY_APPROX_DIGITS, digits).apply()
    }

    /** 插件主题存储值。 */
    fun pluginThemeValue(pluginId: String, themeId: String): String =
        PLUGIN_THEME_PREFIX + pluginId + ":" + themeId

    /** 解析插件主题存储值 `plugin:<pluginId>:<themeId>`；不是插件主题返回 null。 */
    fun parsePluginThemeValue(value: String?): Pair<String, String>? {
        if (value == null || !value.startsWith(PLUGIN_THEME_PREFIX)) return null
        val rest = value.removePrefix(PLUGIN_THEME_PREFIX)
        val sep = rest.indexOf(':')
        if (sep <= 0 || sep >= rest.length - 1) return null
        return rest.substring(0, sep) to rest.substring(sep + 1)
    }

    /**
     * 主题选择存储值：优先 `theme` 字符串（内置主题值 / 插件主题值 / 旧版 `"eink"`）；
     * 旧存档只有 `eInk` 布尔值时迁移为 [LEGACY_EINK_VALUE] / 默认（不改写磁盘，
     * 直到下次 setThemeValue；读路径保持纯函数）。非法字符串同样回落到由旧 eInk 推导的值。
     */
    fun themeValue(context: Context): String {
        val p = prefs(context)
        val stored = p.getString(KEY_THEME, null)?.trim().orEmpty()
        if (stored == LEGACY_EINK_VALUE || AppTheme.from(stored) != null ||
            parsePluginThemeValue(stored) != null
        ) {
            return stored
        }
        return if (p.getBoolean(KEY_EINK, false)) LEGACY_EINK_VALUE else AppTheme.DEFAULT.storageValue
    }

    /** 保存主题选择值（内置主题值或 `plugin:<pluginId>:<themeId>`）；非法值忽略。 */
    fun setThemeValue(context: Context, value: String) {
        if (value != LEGACY_EINK_VALUE && AppTheme.from(value) == null &&
            parsePluginThemeValue(value) == null
        ) {
            return
        }
        prefs(context).edit()
            .putString(KEY_THEME, value)
            // 同步旧键，保证尚未迁移的读取方看到的语义一致。
            .putBoolean(KEY_EINK, value == LEGACY_EINK_VALUE)
            .apply()
    }

    /** 内置主题（默认 / 樱花）；当前选的是插件主题（或插件主题已不可用）时回落 [AppTheme.DEFAULT]。 */
    fun theme(context: Context): AppTheme = AppTheme.from(themeValue(context)) ?: AppTheme.DEFAULT

    fun setTheme(context: Context, theme: AppTheme) = setThemeValue(context, theme.storageValue)
}
