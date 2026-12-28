package com.nonvioce.cal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 9c 源码/资源契约：
 *  · 主界面顶栏无文字、48dp 图标条、5 个图标入口 + 右侧精确/近似与函数面板动作；
 *  · 旧 overflow 菜单（onCreateOptionsMenu / menu/calculator.xml）彻底移除；
 *  · 批次 63 起顶栏入口改为「插件」；批次 78 起顶栏「插件工具」进已注册工具 / 命令页，
 *    插件管理只在设置页入口可达。
 */
class TopBarToolsNavTest {

    @Test
    fun mainTopBarHasNoTitleTextAndUses44dpIconRail() {
        val xml = mainFile("res/layout/activity_calculator.xml").readText(Charsets.UTF_8)
        assertTrue("顶栏应使用 NavRailView", xml.contains("com.nonvioce.cal.ui.NavRailView"))
        assertTrue("顶栏高度应为 48dp 触控目标（批次 27）", xml.contains("android:layout_height=\"48dp\""))
        assertFalse("主界面顶栏不得再有标题文字", xml.contains("app:title"))
        assertFalse("主界面顶栏不得引用 app_name", xml.contains("@string/app_name"))
        assertFalse("不应再保留 MaterialToolbar 顶栏", xml.contains("MaterialToolbar"))
        assertFalse("旧 menu/calculator.xml 应已删除", findMainFile("res/menu/calculator.xml") != null)
    }

    @Test
    fun calculatorActivityRemovesOptionsMenuAndWiresIconRail() {
        val src = mainFile("java/com/nonvioce/cal/CalculatorActivity.kt").readText(Charsets.UTF_8)
        assertFalse("不能再有 overflow 菜单创建", src.contains("onCreateOptionsMenu"))
        assertFalse("不能再有菜单状态准备", src.contains("onPrepareOptionsMenu"))
        assertFalse("不能再 inflate 旧菜单", src.contains("R.menu.calculator"))
        assertFalse("不再调用 setSupportActionBar", src.contains("setSupportActionBar"))
        assertFalse("不再直接操作旧 toolbar", src.contains("findViewById<MaterialToolbar>"))
        assertTrue("应接入 NavRailView", src.contains("NavRailView"))
        assertTrue("插件工具入口应进入已注册工具 / 命令页", src.contains("RegisteredPluginsActivity::class.java"))
        assertFalse("计算器页不再直达插件管理页", src.contains("PluginManagerActivity::class.java"))
        assertFalse("旧工具入口已移除", src.contains("ToolsHomeActivity::class.java"))
        assertTrue("控制台入口保持可用", src.contains("ConsoleActivity::class.java"))
        assertTrue("设置入口保持可用", src.contains("SettingsActivity::class.java"))
        assertTrue("关于入口保持可用", src.contains("AboutActivity::class.java"))
        assertFalse("MCP 入口已移除", src.contains("showMcpDialog"))
        assertTrue("精确/近似切换保留并持久化", src.contains("KEY_APPROXIMATE") && src.contains("toggleApproximate"))
        assertTrue("函数面板入口保留", src.contains("FunctionPaletteDialog"))
    }

    @Test
    fun navRailIsIconOnlyWithFiveEntriesInFlutterOrderAndA11y() {
        val src = mainFile("java/com/nonvioce/cal/ui/NavRailView.kt").readText(Charsets.UTF_8)
        val order = listOf("插件工具", "控制台", "设置", "关于")
        var cursor = -1
        for (label in order) {
            val idx = src.indexOf("\"$label\"", cursor + 1)
            assertTrue("图标条缺少入口 $label", idx >= 0)
            assertTrue("图标条入口顺序应与 Flutter main.dart 一致（$label）", idx > cursor)
            cursor = idx
        }
        assertTrue("展开态菜单按钮用 MD3 secondaryContainer", src.contains("colorSecondaryContainer"))
        assertTrue("插件主题按 ThemePalette 取色（surface/onSurface/outline）", src.contains("ThemePalette") &&
            src.contains("p?.surface") && src.contains("p?.onSurface") && src.contains("p.outlineWidthDp"))
        assertTrue("图标必须有 contentDescription 无障碍名称", src.contains("contentDescription = description"))
        assertTrue("精确/近似切换用纯图标且状态可辨", src.contains("R.drawable.ic_action_approx") &&
            src.contains("R.drawable.ic_action_exact"))
        assertTrue("精确/近似文案写进无障碍描述", src.contains("当前精确") && src.contains("当前近似"))
        assertTrue("函数面板为图标按钮", src.contains("ic_action_functions") && src.contains("\"函数面板\""))
        assertFalse("图标条界面不设置可见文字", Regex("""\.text\s*=""").containsMatchIn(src))
    }

    @Test
    fun legacyToolsActivitiesRemovedFromManifestButCodeKept() {
        val manifest = mainFile("AndroidManifest.xml").readText(Charsets.UTF_8)
        assertFalse("Manifest 摘除 ToolsHomeActivity", manifest.contains("ToolsHomeActivity"))
        assertFalse("Manifest 摘除 ToolsActivity", manifest.contains("ToolsActivity"))
        assertTrue("Manifest 注册 PluginManagerActivity", manifest.contains(".PluginManagerActivity"))
        assertTrue("Manifest 注册 RegisteredPluginsActivity", manifest.contains(".RegisteredPluginsActivity"))
        assertTrue("Manifest 注册 PluginToolHostActivity", manifest.contains(".PluginToolHostActivity"))
        // 批次 65：工具实现迁入 plugin-math-tools，app 不再保留旧工具 Activity。
        assertTrue(
            "插件模块承载工具页实现",
            findMainFile("java/com/nonvioce/cal/ToolsActivity.kt") != null &&
                findMainFile("java/com/nonvioce/cal/mathplugin/MathToolsPlugin.kt") != null,
        )
        assertTrue(
            "app 主源码不再保留旧工具实现",
            listOf(
                "src/main/java/com/nonvioce/cal/ToolsActivity.kt",
                "native/app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
                "../app/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
                "src/main/java/com/nonvioce/cal/ToolsHomeActivity.kt",
                "native/app/src/main/java/com/nonvioce/cal/ToolsHomeActivity.kt",
                "../app/src/main/java/com/nonvioce/cal/ToolsHomeActivity.kt",
            ).none { File(it).isFile },
        )
    }

    private fun findMainFile(relative: String): File? = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }

    private fun mainFile(relative: String): File =
        findMainFile(relative)
            ?: error("找不到文件 $relative（cwd=${File(".").absolutePath}）")
}
