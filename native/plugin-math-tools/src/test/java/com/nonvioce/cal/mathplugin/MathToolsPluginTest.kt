package com.nonvioce.cal.mathplugin

import android.content.Context
import android.view.View
import com.nonvioce.cal.plugin.PluginHost
import com.nonvioce.cal.tools.PluginEval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 65：高中数学工具插件入口与 manifest 契约。 */
class MathToolsPluginTest {

    private class FakeHost(
        private val evaluation: (String) -> String = { "" },
    ) : PluginHost {
        override val context: Context
            get() = throw UnsupportedOperationException("单测不访问 Android Context")

        val pages = mutableListOf<RegisteredPage>()
        val commands = mutableListOf<Triple<String, String, (String) -> String>>()

        override fun registerToolPage(
            id: String,
            name: String,
            description: String,
            factory: (Context) -> View,
        ) {
            pages.add(RegisteredPage(id, name, description, factory))
        }

        override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
            commands.add(Triple(name, help, handler))
        }

        override fun evaluate(expr: String): String = evaluation(expr)

        override fun createFormulaView(
            context: Context,
            tex: String,
            plainText: String,
            fontSizeSp: Float,
        ): View = throw UnsupportedOperationException("单测不创建公式 View")

        override fun approxDigits(): Int = 10

        override fun isEInk(): Boolean = false
    }

    private data class RegisteredPage(
        val id: String,
        val name: String,
        val description: String,
        val factory: (Context) -> View,
    )

    @Test
    fun registersSeventeenToolPagesWithUniqueIds() {
        val host = FakeHost()
        MathToolsPlugin().onCreate(host)
        assertEquals(17, host.pages.size)
        assertEquals(17, host.pages.map { it.id }.toSet().size)
        assertEquals(17, host.pages.map { it.name }.toSet().size)
        assertTrue(host.pages.all { it.description.isNotBlank() })
        assertTrue(host.pages.all { it.name.isNotBlank() })
        assertEquals("错位相减法", host.pages.first().name)
        assertEquals("参数方程绘图", host.pages.last().name)
        assertTrue(host.commands.isEmpty())
    }

    @Test
    fun pluginEvalDelegatesToHostEvaluate() {
        val host = FakeHost { expr -> "host:$expr" }
        MathToolsPlugin().onCreate(host)
        try {
            assertEquals("host:1+1", PluginEval.evaluate("1+1"))
        } finally {
            PluginEval.host = null
        }
    }

    @Test
    fun manifestMatchesPluginEntryAndApiVersion() {
        val manifest = File("src/main/assets/manifest.json").readText(Charsets.UTF_8)
        assertTrue(manifest.contains("\"id\": \"math-tools\""))
        assertTrue(manifest.contains("\"name\": \"高中数学工具\""))
        assertTrue(manifest.contains("\"version\": \"1.1.0\""))
        assertTrue(manifest.contains("\"apiVersion\": 2"))
        assertTrue(manifest.contains("\"minAppVersion\": \"2.0.0-beta.6\""))
        assertTrue(manifest.contains("\"entry\": \"com.nonvioce.cal.mathplugin.MathToolsPlugin\""))
        assertTrue(manifest.contains("\"description\""))
        assertFalse(manifest.contains("\"entry\": \"com.nonvioce.cal\""))
    }
}
