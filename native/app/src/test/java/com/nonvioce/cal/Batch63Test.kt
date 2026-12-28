package com.nonvioce.cal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 63：移除旧工具入口 + 插件系统第一版 + 「插件管理」入口/宿主代理页源码契约。 */
class Batch63Test {

    @Test
    fun navRailAndCalculatorUsePluginEntryInsteadOfTools() {
        val nav = mainFile("java/com/nonvioce/cal/ui/NavRailView.kt").readText(Charsets.UTF_8)
        assertTrue("NavRail 使用插件图标", nav.contains("R.drawable.ic_nav_plugin"))
        assertTrue("NavRail 展开项为「插件工具」", nav.contains("\"插件工具\""))
        assertFalse("NavRail 不再有旧工具入口", nav.contains("ic_nav_tools") || nav.contains("\"工具\""))
        assertTrue("NavRail 顺序：插件工具→控制台→设置→关于",
            nav.indexOf("\"插件工具\"") < nav.indexOf("\"控制台\"") &&
                nav.indexOf("\"控制台\"") < nav.indexOf("\"设置\"") &&
                nav.indexOf("\"设置\"") < nav.indexOf("\"关于\""))
        assertFalse("NavRail 不再有 MCP 入口", nav.contains("ic_nav_mcp"))

        val calc = mainFile("java/com/nonvioce/cal/CalculatorActivity.kt").readText(Charsets.UTF_8)
        assertTrue("计算器顶栏「插件工具」进已注册工具 / 命令页", calc.contains("RegisteredPluginsActivity::class.java"))
        assertFalse("计算器顶栏不再直达插件管理页", calc.contains("PluginManagerActivity::class.java"))
        assertFalse("计算器不再进旧工具页", calc.contains("ToolsHomeActivity"))
        assertFalse("计算器不再进旧工具表单页", calc.contains("ToolsActivity"))
        assertTrue("四个/右侧动作保留", calc.contains("ConsoleActivity::class.java") &&
            calc.contains("SettingsActivity::class.java") && calc.contains("AboutActivity::class.java"))

        val settings = mainFile("java/com/nonvioce/cal/SettingsActivity.kt").readText(Charsets.UTF_8)
        assertTrue("设置页提供插件管理入口", settings.contains("PluginManagerActivity::class.java") &&
            settings.contains("\"插件管理\""))
    }

    @Test
    fun manifestRemovesOldToolActivitiesAndRegistersPluginHost() {
        val manifest = mainFile("AndroidManifest.xml").readText(Charsets.UTF_8)
        assertFalse("Manifest 摘除 ToolsHomeActivity", manifest.contains(".ToolsHomeActivity"))
        assertFalse("Manifest 摘除 ToolsActivity", manifest.contains(".ToolsActivity"))
        assertTrue("Manifest 注册插件管理页", manifest.contains(".PluginManagerActivity"))
        assertTrue("Manifest 注册已注册工具 / 命令页", manifest.contains(".RegisteredPluginsActivity"))
        assertTrue("Manifest 注册宿主代理工具页", manifest.contains(".PluginToolHostActivity"))
        assertTrue("更新/插件库仍需 INTERNET", manifest.contains("android.permission.INTERNET"))
        assertFalse("MCP 服务/入口不清", manifest.contains("McpService"))
        assertFalse("插件管理入口不导出", manifest.contains(".PluginManagerActivity")
            && Regex("android:name=\"\\.PluginManagerActivity\"[^>]*android:exported=\"true\"")
                .containsMatchIn(manifest))
        assertFalse("已注册工具 / 命令入口不导出", Regex(
            "android:name=\"\\.RegisteredPluginsActivity\"[^>]*android:exported=\"true\"",
        ).containsMatchIn(manifest))
    }

    @Test
    fun pluginManagerPageAndIconContracts() {
        val icon = mainFile("res/drawable/ic_nav_plugin.xml").readText(Charsets.UTF_8)
        assertTrue("ic_nav_plugin 是 vector", icon.contains("<vector") && icon.contains("</vector>"))
        assertTrue("ic_nav_plugin 24dp", icon.contains("android:width=\"24dp\"") &&
            icon.contains("android:height=\"24dp\""))
        assertTrue("ic_nav_plugin viewport 24", icon.contains("android:viewportWidth=\"24\"") &&
            icon.contains("android:viewportHeight=\"24\""))

        val page = mainFile("java/com/nonvioce/cal/PluginManagerActivity.kt").readText(Charsets.UTF_8)
        assertTrue("标题「插件管理」", page.contains("title = \"插件管理\""))
        assertTrue("返回按钮", page.contains("navigationContentDescription = \"返回\"") &&
            page.contains("setNavigationOnClickListener { finish() }"))
        assertTrue("已安装插件区块", page.contains("\"已安装插件\""))
        assertTrue("启用开关", page.contains("MaterialSwitch") && page.contains("\"启用\""))
        assertTrue("卸载按钮", page.contains("text = \"卸载\"") && page.contains("MaterialAlertDialogBuilder"))
        assertTrue("加载错误提示", page.contains("加载失败："))
        assertTrue("官方插件库区块", page.contains("\"官方插件库\"") && page.contains("PluginRegistry.DEFAULT_REGISTRY_URL"))
        assertTrue("显示版本/大小/描述", page.contains("版本 ") && page.contains("大小 ") && page.contains("description"))
        assertTrue("默认为空与第三方风险说明", page.contains("默认不带任何插件") &&
            page.contains("第三方插件") && page.contains("sha256"))
        assertTrue("安装走 registry 校验", page.contains("installFromUrl(entry.url, entry.sha256)"))
        assertTrue("主题规范（内置 + 插件主题）", page.contains("AppSettings.theme(this)") && page.contains("AppThemes.apply(this, appTheme)") &&
            page.contains("WindowAppearance.applySystemBars"))
        assertTrue("插件主题按 ThemePalette 取色", page.contains("ThemePalette") && page.contains("palette?.onSurface") &&
            page.contains("palette?.background"))
    }

    @Test
    fun pluginCoreAndHostActivitySourceContracts() {
        val api = mainFile("java/com/nonvioce/cal/plugin/PluginApi.kt").readText(Charsets.UTF_8)
        assertTrue(api.contains("const val PLUGIN_API_VERSION"))
        assertTrue(api.contains("interface PluginEntry") && api.contains("fun onCreate(host: PluginHost)"))
        assertTrue(api.contains("interface PluginHost"))
        assertTrue(api.contains("fun registerToolPage(") &&
            api.contains("fun registerConsoleCommand(") && api.contains("fun evaluate(expr: String): String"))

        val installer = mainFile("java/com/nonvioce/cal/plugin/PluginInstaller.kt").readText(Charsets.UTF_8)
        assertTrue("zip 必须含 manifest.json/classes.dex", installer.contains("MANIFEST_NAME") &&
            installer.contains("DEX_NAME") && installer.contains("\"classes.dex\""))
        assertTrue("sha256 校验", installer.contains("MessageDigest") && installer.contains("sha256Hex"))
        assertTrue("路径穿越防护", installer.contains("\"..\"") && installer.contains("startsWith(\"/\")") &&
            installer.contains("contains('\\\\')") && installer.contains("canonicalFile"))

        val manager = mainFile("java/com/nonvioce/cal/plugin/PluginManager.kt").readText(Charsets.UTF_8)
        assertTrue("持久化 SharedPreferences", manager.contains("getSharedPreferences(PREFS_NAME") &&
            manager.contains("SharedPrefsPluginStateStore"))
        assertTrue("启用/禁用/卸载/加载", manager.contains("fun setEnabled(") &&
            manager.contains("fun uninstall(") && manager.contains("fun loadEnabledPlugins("))
        assertTrue("应用启动加载", mainFile("java/com/nonvioce/cal/CalApplication.kt").readText(Charsets.UTF_8)
            .contains("PluginManager.loadOnStartup"))
        assertTrue("控制台接入插件命令", mainFile("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
            .readText(Charsets.UTF_8).contains("findConsoleCommand"))

        val host = mainFile("java/com/nonvioce/cal/PluginToolHostActivity.kt").readText(Charsets.UTF_8)
        assertTrue("宿主代理页按 pluginId+toolId 找页", host.contains("findToolPage(pluginId, toolId)"))
        assertTrue("宿主代理页调用插件 factory", host.contains("page.factory(this)"))
        assertTrue("宿主兜住插件 View 异常", host.contains("catch (t: Throwable)"))
    }

    @Test
    fun toolsPageMovedIntoMathPluginAndNoReachableAppEntry() {
        assertTrue("工具页实现已迁入插件模块",
            mainFile("java/com/nonvioce/cal/ToolsActivity.kt").readText(Charsets.UTF_8)
                .contains("class MathToolsPageView"))
        assertTrue("插件入口已注册工具页",
            mainFile("java/com/nonvioce/cal/mathplugin/MathToolsPlugin.kt").isFile)
        assertTrue("插件 manifest 已生成",
            mainFile("assets/manifest.json").isFile)
        val calc = mainFile("java/com/nonvioce/cal/CalculatorActivity.kt").readText(Charsets.UTF_8)
        assertFalse("主界面无旧工具/ MCP 弹窗入口", calc.contains("ToolsHomeActivity") ||
            calc.contains("ToolsActivity") || calc.contains("showMcpDialog"))
        val manifest = mainFile("AndroidManifest.xml").readText(Charsets.UTF_8)
        assertFalse("Manifest 无旧工具 Activity", manifest.contains(".ToolsHomeActivity") ||
            manifest.contains(".ToolsActivity"))
    }

    private fun mainFile(relative: String): File =
        listOf(
            "src/main/$relative",
            "app/src/main/$relative",
            "native/app/src/main/$relative",
            "../plugin-api/src/main/$relative",
            "plugin-api/src/main/$relative",
            "native/plugin-api/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
        ).map(::File).firstOrNull { it.isFile }
            ?: error("找不到文件 $relative（cwd=${File(".").absolutePath}）")
}
