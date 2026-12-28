package com.nonvioce.cal.plugin

import com.nonvioce.cal.AppSettings
import com.nonvioce.cal.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 86：插件主题能力（API 3）与 E-Ink 主题插件契约。
 *
 * 覆盖：PluginTheme 校验、`plugin:<pluginId>:<themeId>` 存储值解析、旧版 `eink` 迁移路径、
 * 宿主各 Activity 不再保留内置 E-Ink 分支而是按 ThemePalette 取色，
 * 以及 `plugin-eink-theme` 模块 / 清单 / 打包版本 / 发布工作流契约。
 */
class Batch86ThemePluginTest {

    private fun repoFile(relative: String): String {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
            File("../../../$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到仓库文件 $relative（cwd=${File(".").absolutePath}）")
    }

    // ---------------------------------------------------------------- 纯逻辑

    @Test
    fun pluginThemeIdValidation() {
        assertTrue(PluginTheme.isValidId("eink"))
        assertTrue(PluginTheme.isValidId("a"))
        assertTrue(PluginTheme.isValidId("dark_blue-2"))
        assertTrue(PluginTheme.isValidId("a".repeat(32)))
        assertFalse(PluginTheme.isValidId(""))
        assertFalse(PluginTheme.isValidId("A".repeat(1) + "".repeat(0)))
        assertFalse(PluginTheme.isValidId("Eink"))
        assertFalse(PluginTheme.isValidId("-eink"))
        assertFalse(PluginTheme.isValidId("_eink"))
        assertFalse(PluginTheme.isValidId("e ink"))
        assertFalse(PluginTheme.isValidId("plugin:eink"))
        assertFalse(PluginTheme.isValidId("a".repeat(33)))
    }

    @Test
    fun pluginThemeStorageValueRoundTrip() {
        assertEquals("plugin:", AppSettings.PLUGIN_THEME_PREFIX)
        val value = AppSettings.pluginThemeValue("eink-theme", "eink")
        assertEquals("plugin:eink-theme:eink", value)
        assertEquals("eink-theme" to "eink", AppSettings.parsePluginThemeValue(value))
        assertEquals("a" to "b_c-d", AppSettings.parsePluginThemeValue("plugin:a:b_c-d"))
        assertNull(AppSettings.parsePluginThemeValue(null))
        assertNull(AppSettings.parsePluginThemeValue("eink"))
        assertNull(AppSettings.parsePluginThemeValue("default"))
        assertNull(AppSettings.parsePluginThemeValue("plugin:"))
        assertNull(AppSettings.parsePluginThemeValue("plugin:eink-theme"))
        assertNull(AppSettings.parsePluginThemeValue("plugin::eink"))
        assertNull(AppSettings.parsePluginThemeValue("plugin:eink-theme:"))
        assertNull("旧版内置值不再是内置枚举", AppTheme.from("eink"))
        assertEquals("eink", AppSettings.LEGACY_EINK_VALUE)
        assertEquals(listOf("default", "sakura"), AppTheme.entries.map { it.storageValue })
    }

    // ---------------------------------------------------------------- 插件 API 3

    @Test
    fun pluginApi3ExposesThemePaletteAndRegisterTheme() {
        val api = repoFile("native/plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt")
        assertTrue(api.contains("const val PLUGIN_API_VERSION = 3"))
        assertTrue(api.contains("data class ThemePalette("))
        assertTrue(api.contains("data class PluginTheme("))
        assertTrue(api.contains("fun isValidId(id: String): Boolean"))
        assertTrue(api.contains("fun registerTheme(theme: PluginTheme)"))
        for (field in listOf(
            "val background: Int",
            "val surface: Int",
            "val surfaceVariant: Int",
            "val onSurface: Int",
            "val onSurfaceVariant: Int",
            "val primary: Int",
            "val onPrimary: Int",
            "val outline: Int",
            "val error: Int",
            "val hint: Int",
            "val outlineWidthDp: Int = 0",
            "val lightSystemBars: Boolean = false",
            "val monochrome: Boolean = false",
        )) {
            assertTrue("ThemePalette 缺少字段 $field", api.contains(field))
        }

        val loader = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginLoader.kt")
        assertTrue("PluginHostImpl 实现 registerTheme", loader.contains("override fun registerTheme(theme: PluginTheme)"))
        assertTrue("主题 id 非法拒绝", loader.contains("PluginTheme.isValidId(theme.id)"))
        assertTrue("主题重名拒绝", loader.contains("重复的主题 id"))
        assertTrue("isEInk 改为读生效主题 monochrome", loader.contains("AppThemes.isMonochrome(context)"))
        assertFalse("isEInk 不再读内置 AppSettings.theme", loader.contains("AppSettings.theme(context)"))

        val manager = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginManager.kt")
        assertTrue(manager.contains("data class RegisteredTheme("))
        assertTrue(manager.contains("fun themes(): List<RegisteredTheme>"))
        assertTrue(manager.contains("fun findTheme(pluginId: String, themeId: String): RegisteredTheme?"))
        assertTrue(manager.contains("fun findThemeById(themeId: String): RegisteredTheme?"))
        assertTrue(manager.contains("fun registeredThemes(context: Context): List<RegisteredTheme>"))
        assertTrue("插件重载/卸载时清理已注册主题", manager.contains("themes.clear()") &&
            manager.contains("themes.keys.removeAll { it.first == pluginId }"))
    }

    /** 内置 E-Ink 时代的分支写法（if (eInk) / var eInk / setEInk(...)）；注释里的迁移说明不算。 */
    private fun hasLegacyEInkBranch(src: String): Boolean =
        listOf("if (eInk", "var eInk", "val eInk", "setEInk(", "eInk: Boolean").any { src.contains(it) }

    // ---------------------------------------------------------------- 宿主主题解析

    @Test
    fun hostResolvesPluginThemeAndMigratesLegacyEink() {
        val settings = repoFile("native/app/src/main/java/com/nonvioce/cal/AppSettings.kt")
        assertTrue(settings.contains("fun themeValue(context: Context): String"))
        assertTrue(settings.contains("fun setThemeValue(context: Context, value: String)"))
        assertTrue(settings.contains("fun parsePluginThemeValue(value: String?): Pair<String, String>?"))
        assertTrue(settings.contains("fun pluginThemeValue(pluginId: String, themeId: String): String"))
        assertFalse("旧 eInk() 已删除", settings.contains("fun eInk(context: Context)"))
        assertFalse("旧 setEInk() 已删除", settings.contains("fun setEInk("))
        assertFalse("AppTheme 不再含 EINK 枚举值", settings.contains("EINK(\"eink\""))

        val themes = repoFile("native/app/src/main/java/com/nonvioce/cal/AppThemes.kt")
        assertTrue(themes.contains("data class ResolvedTheme("))
        assertTrue(themes.contains("PluginManager.findTheme(context, ref.first, ref.second)"))
        assertTrue(themes.contains("PluginManager.findThemeById(context, value)"))
        assertTrue("插件主题缺失回落默认", themes.contains("storageValue = AppTheme.DEFAULT.storageValue"))
        assertTrue(themes.contains("fun palette(context: Context): ThemePalette?"))
        assertTrue(themes.contains("fun key(context: Context): String"))
        assertTrue(themes.contains("fun isMonochrome(context: Context): Boolean"))
        assertTrue(themes.contains("resolved.palette?.lightSystemBars"))

        val mathRender = repoFile("native/app/src/main/java/com/nonvioce/cal/ui/MathRender.kt")
        assertTrue("MathPalette 支持从 ThemePalette 映射", mathRender.contains("fun fromTheme(palette: ThemePalette)"))
        assertTrue("MathPalette 提供基准配色", mathRender.contains("fun baseline()"))
        assertFalse("MathPalette.eInk() 已移出宿主", mathRender.contains("fun eInk()"))
    }

    @Test
    fun activitiesUseThemePaletteInsteadOfBuiltinEInkBranches() {
        for (rel in listOf(
            "native/app/src/main/java/com/nonvioce/cal/CalculatorActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/SettingsActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/AboutActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/PluginManagerActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/RegisteredPluginsActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/PluginToolHostActivity.kt",
            "native/app/src/main/java/com/nonvioce/cal/ui/ConsoleActivity.kt",
        )) {
            val src = repoFile(rel)
            val name = rel.substringAfterLast('/')
            assertFalse("$name 不应再有内置 eInk 分支", hasLegacyEInkBranch(src))
            assertTrue("$name 按 ThemePalette 取色", src.contains("ThemePalette") && src.contains("palette"))
            assertTrue("$name 系统栏按主题深浅设置", src.contains("WindowAppearance.applySystemBars"))
        }
        for (rel in listOf(
            "native/app/src/main/java/com/nonvioce/cal/ui/NavRailView.kt",
            "native/app/src/main/java/com/nonvioce/cal/keypad/KeypadView.kt",
            "native/app/src/main/java/com/nonvioce/cal/FunctionPaletteDialog.kt",
        )) {
            val src = repoFile(rel)
            assertFalse("${rel.substringAfterLast('/')} 不应再有内置 eInk 分支", hasLegacyEInkBranch(src))
            assertTrue("${rel.substringAfterLast('/')} 支持 ThemePalette", src.contains("ThemePalette"))
        }
        val settings = repoFile("native/app/src/main/java/com/nonvioce/cal/SettingsActivity.kt")
        assertTrue("设置页主题列表合并已注册插件主题", settings.contains("PluginManager.registeredThemes(this)") &&
            settings.contains("AppTheme.entries"))
        assertTrue("主题选择写入存储值", settings.contains("AppSettings.setThemeValue(this@SettingsActivity, chosen)"))
        val calc = repoFile("native/app/src/main/java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("MathColors 跟着插件主题走", calc.contains("MathPalette.fromTheme("))
    }

    // ---------------------------------------------------------------- E-Ink 主题插件模块

    @Test
    fun einkThemePluginModuleContracts() {
        val manifestText = repoFile("native/plugin-eink-theme/src/main/assets/manifest.json")
        val manifest = PluginManifest.parse(manifestText)
        assertEquals("eink-theme", manifest.id)
        assertEquals("E-Ink 主题", manifest.name)
        assertEquals("1.0.0", manifest.version)
        assertEquals(3, manifest.apiVersion)
        assertEquals("2.1.0", manifest.minAppVersion)
        assertEquals("com.nonvioce.cal.einkplugin.EInkThemePlugin", manifest.entry)
        assertTrue(manifest.description.isNotBlank())
        assertTrue(
            "插件打包版本号与 manifest 同步",
            repoFile("native/plugin-eink-theme/build.gradle.kts").contains("val pluginVersion = \"1.0.0\""),
        )
        val plugin = repoFile("native/plugin-eink-theme/src/main/java/com/nonvioce/cal/einkplugin/EInkThemePlugin.kt")
        assertTrue(plugin.contains("host.registerTheme("))
        assertTrue(plugin.contains("const val THEME_ID = \"eink\""))
        assertTrue(plugin.contains("monochrome = true"))
        assertTrue(plugin.contains("lightSystemBars = true"))
        assertTrue(plugin.contains("outlineWidthDp = 1"))
        assertTrue("官方主题仅依赖 plugin-api", repoFile("native/plugin-eink-theme/build.gradle.kts")
            .contains("compileOnly(project(\":plugin-api\"))"))
        assertTrue("Gradle settings 纳入主题插件模块",
            repoFile("native/settings.gradle.kts").contains("\":plugin-eink-theme\""))
        val proguard = repoFile("native/app/proguard-rules.pro")
        assertTrue("R8 keep PluginTheme", proguard.contains("-keep class com.nonvioce.cal.plugin.PluginTheme { *; }"))
        assertTrue("R8 keep ThemePalette", proguard.contains("-keep class com.nonvioce.cal.plugin.ThemePalette { *; }"))
        val check = repoFile("native/scripts/check_plugin_runtime.py")
        assertTrue(check.contains("com/nonvioce/cal/plugin/PluginTheme"))
        assertTrue(check.contains("com/nonvioce/cal/plugin/ThemePalette"))
    }
}
