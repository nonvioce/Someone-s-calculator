package com.nonvioce.cal

import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.SessionHistoryEntry
import com.nonvioce.cal.parity.displayFunctionAliases
import com.nonvioce.cal.parity.displayFunctionName
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.parity.recentHistoryForPreview
import com.nonvioce.cal.parity.symjaValueToTex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 85：显示层 ln/lg/C/P 别名（内部仍是 log/log10/binomial/perm）+ 插件数字键盘/1.1.3。 */
class Batch85Test {

    private fun repoFile(relative: String): String = listOf(
        File(relative),
        File("../$relative"),
        File("../../$relative"),
    ).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("缺少仓库文件：$relative（cwd=${File(".").absolutePath}）")

    private fun pluginFile(relative: String): String = listOf(
        File("../plugin-math-tools/$relative"),
        File("native/plugin-math-tools/$relative"),
    ).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("缺少插件文件：$relative")

    @Test
    fun displayAliasesCoverAllKeypadNames() {
        assertEquals("ln", displayFunctionName("log"))
        assertEquals("ln", displayFunctionName("log", 1))
        assertEquals("log", displayFunctionName("log", 2))
        assertEquals("lg", displayFunctionName("log10"))
        assertEquals("C", displayFunctionName("binomial"))
        assertEquals("P", displayFunctionName("perm"))
        assertEquals("P", displayFunctionName("FactorialPower"))
        assertEquals("设置别名只影响显示", "sin", displayFunctionName("sin"))

        assertEquals("ln(□)", "ln(9)".replace("9", "□"))
        assertEquals("ln(9)", displayMathText("log(9)"))
        assertEquals("lg(100)", displayMathText("log10(100)"))
        assertEquals("C(5, 2)", displayMathText("binomial(5, 2)"))
        assertEquals("P(5, 2)", displayMathText("perm(5, 2)"))
        assertEquals("log(8, 2)", displayMathText("log(8, 2)"))
        assertEquals("ln(□) 的嵌套", "ln(sin(1))", displayMathText("log(sin(1))"))
        assertEquals("结果文本别名", "ln(9)", displayFunctionAliases("log(9)"))
        assertEquals("ln(9)", formatCalculatorResult("log(9)", null).first)
        assertEquals("x = ln(2)", formatCalculatorResult("list[x=log(2)]", null).first)
        assertEquals("ln(2), 1", formatCalculatorResult("list[log(2),1]", null).first)
    }

    @Test
    fun internalSerializationRemainsGiacLowercase() {
        val ln = ExprDoc().apply {
            makeFunction("log", listOf("9"))
        }
        assertEquals("log(9)", ln.toGiac())
        val lg = ExprDoc().apply {
            makeFunction("log10", listOf("100"))
        }
        assertEquals("log10(100)", lg.toGiac())
        val c = ExprDoc().apply {
            makeFunction("binomial", listOf("5", "2"))
        }
        assertEquals("binomial(5, 2)", c.toGiac())
        val p = ExprDoc().apply {
            makeFunction("perm", listOf("5", "2"))
        }
        assertEquals("perm(5, 2)", p.toGiac())
    }

    @Test
    fun texAndHistoryUseDisplayAliases() {
        assertTrue(symjaValueToTex("log(9)")!!.contains("\\mathrm{ln}"))
        assertTrue(symjaValueToTex("log10(100)")!!.contains("\\mathrm{lg}"))
        assertTrue(symjaValueToTex("binomial(5, 2)")!!.contains("\\mathrm{C}"))
        assertTrue(symjaValueToTex("perm(5, 2)")!!.contains("\\mathrm{P}"))
        val twoArg = symjaValueToTex("log(8, 2)")!!
        assertTrue(twoArg.contains("\\mathrm{log}"))
        assertFalse(twoArg.contains("\\mathrm{ln}"))

        val lines = recentHistoryForPreview(
            listOf(
                SessionHistoryEntry("log(9)", "log(9)", 1, null),
                SessionHistoryEntry("binomial(5, 2)", "binomial(5, 2)", 1, null),
            ),
            5,
        )
        assertEquals("ln(9)  = ln(9)", lines[0].text)
        assertEquals("ln(9)", lines[0].input)
        assertTrue(lines[0].inputTex!!.contains("\\mathrm{ln}"))
        assertEquals("C(5, 2)  = C(5, 2)", lines[1].text)
        assertEquals("C(5, 2)", lines[1].input)
        assertTrue(lines[1].inputTex!!.contains("\\mathrm{C}"))
    }

    @Test
    fun pluginInputsUseNumericKeyboardWithMathCharacters() {
        val tools = pluginFile("src/main/java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(tools.contains("InputType.TYPE_CLASS_NUMBER"))
        assertTrue(tools.contains("InputType.TYPE_NUMBER_FLAG_DECIMAL"))
        assertTrue(tools.contains("InputType.TYPE_NUMBER_FLAG_SIGNED"))
        assertFalse("不再给工具输入框设文本键盘", tools.contains("TYPE_CLASS_TEXT"))
        assertTrue("白名单保留 √ 与 π", tools.contains("√π"))
        assertTrue("提交前归一化键面符号", tools.contains("GiacMath.normalizeInput"))
        assertTrue(tools.contains("EditorInfo.IME_ACTION_DONE"))
        assertTrue("页面说明提示可用 √、π", tools.contains("也可用 √、π"))
    }

    @Test
    fun pluginAndAppVersionsAre113And203() {
        val manifest = repoFile("native/plugin-math-tools/src/main/assets/manifest.json")
        assertTrue(manifest.contains("\"version\": \"1.1.3\""))
        assertTrue(
            repoFile("native/plugin-math-tools/build.gradle.kts")
                .contains("val pluginVersion = \"1.1.3\""),
        )
        val props = repoFile("native/version.properties")
        assertTrue(props.contains("versionName=2.1.0-beta.1"))
        assertTrue(props.contains("buildNumber=40"))
        val release = repoFile(".github/workflows/plugin-release.yml")
        assertTrue(release.contains("plugin-math-tools-v1.1.3"))
    }
}
