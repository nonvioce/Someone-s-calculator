package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.ExprLayout
import com.nonvioce.cal.parity.GlyphMeasurer
import com.nonvioce.cal.parity.Ink
import com.nonvioce.cal.parity.MathBox
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.MathMetrics
import com.nonvioce.cal.parity.bigOpGlyph
import com.nonvioce.cal.parity.bigOpKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 78：方括号键（长按花括号）+ 底行顺序 + ∏ 键修复 + 插件已注册工具/命令页面拆分。 */
class Batch78Test {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun collectTexts(box: MathBox, out: MutableList<String>) {
        (box.ink as? Ink.Text)?.let { out.add(it.text) }
        for (child in box.children) collectTexts(child.box, out)
    }

    @Test
    fun bracketsShortPressAndBraceLongPress() {
        val section = CalcKeypad.primarySection
        val open = section.keyAt(2, 1)!!
        assertEquals("[", open.label)
        assertEquals(KeyAction.CHAR, open.action)
        assertEquals("[", open.payload)
        assertEquals("{", open.longPress?.label)
        assertEquals(KeyAction.CHAR, open.longPress?.action)
        assertEquals("{", open.longPress?.payload)

        val close = section.keyAt(3, 1)!!
        assertEquals("]", close.label)
        assertEquals(KeyAction.CHAR, close.action)
        assertEquals("]", close.payload)
        assertEquals("}", close.longPress?.label)
        assertEquals(KeyAction.CHAR, close.longPress?.action)
        assertEquals("}", close.longPress?.payload)

        val doc = ExprDoc()
        doc.insertChar(open.payload)
        doc.insertChar("1")
        doc.insertChar(close.payload)
        assertEquals("[1]", doc.toGiac())
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    @Test
    fun bottomRowOrderIsCommaZeroDot() {
        val section = CalcKeypad.primarySection
        assertEquals("ANS", section.keyAt(3, 0)?.label)
        assertEquals("]", section.keyAt(3, 1)?.label)
        assertEquals(",", section.keyAt(3, 2)?.label)
        assertEquals(KeyAction.COMMA, section.keyAt(3, 2)?.action)
        assertEquals("0", section.keyAt(3, 3)?.label)
        assertEquals("0", section.keyAt(3, 3)?.payload)
        assertEquals(".", section.keyAt(3, 4)?.label)
        assertEquals(".", section.keyAt(3, 4)?.payload)
        assertEquals(KeyAction.COMMIT, section.keyAt(3, 5)?.action)
    }

    @Test
    fun productKeyRendersAsNaryProductAndSerializesToGiac() {
        val longPress = CalcKeypad.SUM.longPress!!
        assertEquals("∏", longPress.label)
        assertEquals(KeyAction.BIG_OP, longPress.action)
        assertEquals("product", longPress.payload)
        assertEquals(listOf("n", "1", "infinity"), longPress.prefill)

        // 键面 payload 是小写 Giac 名；显示字形必须仍为 ∏（原实现只认大写 Product，落回 ∑）。
        assertEquals("∏", bigOpGlyph("product"))
        assertEquals("∏", bigOpGlyph("Product"))
        assertEquals("∑", bigOpGlyph("sum"))
        assertEquals("∑", bigOpGlyph("Sum"))
        assertEquals("∫", bigOpGlyph("integrate"))
        assertEquals("∫", bigOpGlyph("Integrate"))
        assertEquals("limit", bigOpKind("Limit"))
        assertEquals("product", bigOpKind("Product"))

        val doc = ExprDoc()
        doc.makeBigOp(longPress.payload, variable = "k", lower = longPress.prefill[1], upper = "5")
        doc.insertChar("k")
        assertEquals("product(k, k, 1, 5)", doc.toGiac())

        val box = ExprLayout(doc, measurer, 20f, colors).layout()
        val texts = mutableListOf<String>()
        collectTexts(box, texts)
        assertTrue("输入区必须画出 ∏：$texts", texts.contains("∏"))
        assertFalse("输入区不得把 ∏ 画成 ∑：$texts", texts.contains("∑"))

        // Σ 仍画 ∑，dx 长按 ∫ 仍画 ∫ 并显示 d<变量>。
        val sumDoc = ExprDoc()
        sumDoc.makeBigOp(CalcKeypad.SUM.payload, variable = "n", lower = "1", upper = "5")
        sumDoc.insertChar("n")
        val sumTexts = mutableListOf<String>()
        collectTexts(ExprLayout(sumDoc, measurer, 20f, colors).layout(), sumTexts)
        assertEquals("sum(n, n, 1, 5)", sumDoc.toGiac())
        assertTrue("Σ 仍画 ∑：$sumTexts", sumTexts.contains("∑"))

        val intDoc = ExprDoc()
        intDoc.makeBigOp(CalcKeypad.DIFFERENTIAL.longPress!!.payload, variable = "x")
        intDoc.insertChar("x")
        val intTexts = mutableListOf<String>()
        collectTexts(ExprLayout(intDoc, measurer, 20f, colors).layout(), intTexts)
        assertTrue("∫ 仍画 ∫：$intTexts", intTexts.contains("∫"))
        assertTrue("∫ 仍显示 d 与变量：$intTexts", intTexts.contains("d") && intTexts.contains("x"))
    }

    @Test
    fun registeredPluginsPageSplitContracts() {
        val page = source("java/com/nonvioce/cal/RegisteredPluginsActivity.kt")
        assertTrue("页面标题「已注册工具 / 命令」", page.contains("title = \"已注册工具 / 命令\""))
        assertTrue("列出工具页并进宿主代理页", page.contains("manager.toolPages()") &&
            page.contains("PluginToolHostActivity::class.java") &&
            page.contains("EXTRA_PLUGIN_ID") && page.contains("EXTRA_TOOL_ID"))
        assertTrue("列出控制台命令名称/帮助", page.contains("manager.consoleCommands()") &&
            page.contains("command.name") && page.contains("command.help"))
        assertTrue("空态提示去设置里装插件", page.contains("设置 → 插件管理"))
        assertTrue("onResume 重新查询刷新", page.contains("override fun onResume()") &&
            page.contains("refreshRegistered()"))
        assertTrue("主题（内置 + 插件主题 palette）", page.contains("AppSettings.theme(this)") &&
            page.contains("AppThemes.apply(this, appTheme)") &&
            page.contains("WindowAppearance.applySystemBars") && page.contains("ThemePalette") &&
            page.contains("palette?.onSurface"))

        val nav = source("java/com/nonvioce/cal/ui/NavRailView.kt")
        assertTrue("NavRail 插件入口标签为「插件工具」", nav.contains("\"插件工具\""))
        assertEquals(
            "图标条仍 4 项",
            4,
            Regex("""addItem\(R\.drawable\.ic_nav_""").findAll(nav).count(),
        )
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("计算器插件入口进新页面", calc.contains("RegisteredPluginsActivity::class.java"))
        assertFalse("计算器不再直达插件管理", calc.contains("PluginManagerActivity::class.java"))

        val settings = source("java/com/nonvioce/cal/SettingsActivity.kt")
        assertTrue("设置页保留插件管理入口", settings.contains("PluginManagerActivity::class.java") &&
            settings.contains("\"插件管理\""))
        val manager = source("java/com/nonvioce/cal/PluginManagerActivity.kt")
        assertFalse("插件管理页不再承载已注册工具/命令列表",
            manager.contains("已注册工具页 / 命令") || manager.contains("PluginToolHostActivity"))

        val manifest = source("AndroidManifest.xml")
        assertTrue("Manifest 注册新页面", manifest.contains(".RegisteredPluginsActivity"))
        assertFalse("新页面不导出", Regex(
            "android:name=\"\\.RegisteredPluginsActivity\"[^>]*android:exported=\"true\"",
        ).containsMatchIn(manifest))
        assertTrue("Manifest 仍注册插件管理页", manifest.contains(".PluginManagerActivity"))
    }
}
