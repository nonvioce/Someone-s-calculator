package com.nonvioce.cal.einkplugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.plugin.PluginTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 86：E-Ink 主题插件入口与 manifest 契约。 */
class EInkThemePluginTest {

    private class FakeHost : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("单测不访问 Android Context")

        val themes = mutableListOf<PluginTheme>()

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) = throw UnsupportedOperationException("主题插件不注册工具页")

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) =
            throw UnsupportedOperationException("主题插件不注册控制台命令")

        override fun evaluate(expr: String): String = throw UnsupportedOperationException("主题插件不求值")

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("主题插件不创建公式 View")

        override fun approxDigits(): Int = 10

        override fun isEInk(): Boolean = false

        override fun registerTheme(theme: PluginTheme) {
            themes.add(theme)
        }
    }

    @Test
    fun registersSingleEinkThemeWithLegacyId() {
        val host = FakeHost()
        EInkThemePlugin().onCreate(host)
        assertEquals(1, host.themes.size)
        val theme = host.themes.single()
        assertEquals("eink", theme.id)
        assertTrue(PluginTheme.isValidId(theme.id))
        assertEquals("E-Ink", theme.name)
        assertTrue(theme.description.isNotBlank())
        assertEquals(EInkThemePlugin.THEME_ID, theme.id)
        assertEquals(EInkThemePlugin.THEME_NAME, theme.name)
    }

    @Test
    fun paletteMatchesLegacyEInkBuiltinColors() {
        val p = EInkThemePlugin.PALETTE
        assertEquals(0xFFFFFFFF.toInt(), p.background)
        assertEquals(0xFFFFFFFF.toInt(), p.surface)
        assertEquals(0xFFFFFFFF.toInt(), p.surfaceVariant)
        assertEquals(0xFF000000.toInt(), p.onSurface)
        assertEquals(0xFF444444.toInt(), p.onSurfaceVariant)
        assertEquals(0xFF000000.toInt(), p.primary)
        assertEquals(0xFFFFFFFF.toInt(), p.onPrimary)
        assertEquals(0xFF000000.toInt(), p.outline)
        assertEquals(0xFF000000.toInt(), p.error)
        assertEquals(0xFF888888.toInt(), p.hint)
        assertEquals(1, p.outlineWidthDp)
        assertTrue("浅底主题：系统栏用深色图标", p.lightSystemBars)
        assertTrue("灰阶主题：host.isEInk() 继续返回 true", p.monochrome)
        assertEquals(0x33000000, p.ripple)
    }

    @Test
    fun manifestMatchesPluginEntryAndApiVersion() {
        val manifest = File("src/main/assets/manifest.json").readText(Charsets.UTF_8)
        assertTrue(manifest.contains("\"id\": \"eink-theme\""))
        assertTrue(manifest.contains("\"name\": \"E-Ink 主题\""))
        assertTrue(manifest.contains("\"version\": \"1.0.0\""))
        assertTrue(manifest.contains("\"apiVersion\": 3"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.1.0\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.einkplugin.EInkThemePlugin\""))
        assertTrue(manifest.contains("\"description\""))
        assertFalse(manifest.contains("\"entry\": \"com.nonvioce.cal\""))
        assertTrue(
            "插件打包版本号与 manifest 同步",
            File("build.gradle.kts").readText(Charsets.UTF_8)
                .contains("val pluginVersion = \"1.0.0\""),
        )
    }
}
