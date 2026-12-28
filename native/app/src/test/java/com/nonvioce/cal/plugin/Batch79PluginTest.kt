package com.nonvioce.cal.plugin

import com.nonvioce.cal.tools.ExactApproxFormatter
import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.computeBinomialRows
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeHypergeometricRows
import com.nonvioce.cal.tools.computeSymmetryRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 79：插件 API 2（公式渲染入口）+ 高中数学工具 1.1.0 校对修复。
 *
 * 覆盖：apiVersion 2 兼容规则、PluginHost.createFormulaView 宿主实现、
 * 插件结果区调用与回退、超几何/二项概率分数 TeX、卷积 TeX、对称变换 C 符号修复、
 * 1.1.0 manifest / zip / release workflow 契约。
 */
class Batch79PluginTest {
    init {
        TestEngineBridge.install()
    }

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

    private fun manifestJson(apiVersion: String, version: String = "1.1.0"): String =
        """
        {
          "id": "calc.sample",
          "name": "示例插件",
          "version": "$version",
          "apiVersion": $apiVersion,
          "minAppVersion": "2.0.0-beta.6",
          "entry": "com.example.PluginEntry"
        }
        """.trimIndent()

    // ---------------------------------------------------------------- API 版本

    @Test
    fun pluginApiVersionIsTwoAndOldPluginsStayCompatible() {
        assertEquals("PLUGIN_API_VERSION 升到 3（批次 86 主题注册）", 3, PLUGIN_API_VERSION)
        val api = repoFile("native/plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt")
        assertTrue(api.contains("const val PLUGIN_API_VERSION = 3"))
        assertTrue("PluginHost 需暴露公式渲染入口", api.contains("fun createFormulaView("))
        assertTrue("API 2 同时暴露宿主近似位数", api.contains("fun approxDigits("))
        assertTrue("API 2 同时暴露宿主 E-Ink 状态", api.contains("fun isEInk("))

        // 宿主接受 apiVersion 1（旧插件 1.0.0）与 2（新插件 1.1.0）；解析层不判上限，
        // 安装与加载两处按 `manifest.apiVersion > PLUGIN_API_VERSION` 拒绝更高版本（API 3 起为 4+）。
        assertEquals(1, PluginManifest.parse(manifestJson("1", "1.0.0")).apiVersion)
        assertEquals(2, PluginManifest.parse(manifestJson("2")).apiVersion)
        assertEquals(3, PluginManifest.parse(manifestJson("3", "9.9.9")).apiVersion)
        val loader = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginLoader.kt")
        val installer = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginInstaller.kt")
        assertTrue(
            "加载校验仍是 manifest.apiVersion > PLUGIN_API_VERSION",
            loader.contains("manifest.apiVersion > PLUGIN_API_VERSION"),
        )
        assertTrue(
            "安装校验仍是 manifest.apiVersion > PLUGIN_API_VERSION",
            installer.contains("manifest.apiVersion > PLUGIN_API_VERSION"),
        )
    }

    @Test
    fun mathToolsManifestIs111WithApi2() {
        val text = repoFile(
            "native/plugin-math-tools/src/main/assets/manifest.json",
        )
        val manifest = PluginManifest.parse(text)
        assertEquals("math-tools", manifest.id)
        assertEquals("1.1.3", manifest.version)
        assertEquals(2, manifest.apiVersion)
        assertEquals("2.0.0-beta.6", manifest.minAppVersion)
        assertTrue(
            "插件聪明版本号与 packagePluginZip 产物名同步",
            repoFile("native/plugin-math-tools/build.gradle.kts").contains("val pluginVersion = \"1.1.3\""),
        )

        // 批次 79 校对：工具页近似位数/E-Ink 跟随宿主设置（不再硬编码 15 / false）。
        val page = repoFile("native/plugin-math-tools/src/main/java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(page.contains("PluginEval.host?.approxDigits()"))
        assertTrue(page.contains("PluginEval.host?.isEInk()"))
        assertFalse("不再硬编码 15 位近似", page.contains("private var approxDigits = 15"))
    }

    // ---------------------------------------------------------------- 宿主渲染入口

    @Test
    fun pluginHostImplCreatesFormulaViewViaTexView() {
        val loader = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginLoader.kt")
        assertTrue(loader.contains("override fun createFormulaView("))
        assertTrue(loader.contains("MathFormulaView.create(context, tex, plainText, fontSizeSp)"))
        assertTrue("宿主实现 approxDigits 读 AppSettings", loader.contains("AppSettings.approxDigits(context)"))
        assertTrue("宿主实现 isEInk 读生效主题 palette.monochrome", loader.contains("AppThemes.isMonochrome(context)"))

        val formula = repoFile("native/app/src/main/java/com/nonvioce/cal/ui/MathFormulaView.kt")
        assertTrue("用宿主 TexView 排版", formula.contains("TexView(context)"))
        assertTrue("超宽横向滚动", formula.contains("HorizontalScrollView(context)"))
        assertTrue("解析失败退回纯文本", formula.contains("setResult(tex, plainText, false)"))
        assertTrue("插件主题按 ThemePalette 取色", formula.contains("AppThemes.palette(context)") &&
            formula.contains("MathPalette.fromTheme("))
        assertTrue("普通主题用 MD3 语义色", formula.contains("MathPalette.themed("))
        assertTrue("不缩字号（按传入 sp 设置）", formula.contains("TypedValue.COMPLEX_UNIT_SP"))
    }

    @Test
    fun pluginRendersTexRowsThroughHostAndFallsBackToTextView() {
        val src = repoFile(
            "native/plugin-math-tools/src/main/java/com/nonvioce/cal/ToolsActivity.kt",
        )
        assertTrue("结果区必须调用宿主公式视图", src.contains("PluginEval.host?.createFormulaView("))
        assertTrue("TeX 解析失败/旧宿主回退等宽 TextView", src.contains("typeface = Typeface.MONOSPACE"))
        assertTrue("保留 row.tex 分支", src.contains("val tex = row.tex"))
    }

    // ---------------------------------------------------------------- 工具校对修复

    @Test
    fun hypergeometricProbabilitiesCarryFractionAndApproxTex() {
        val rows = computeHypergeometricRows(listOf("10", "4", "3"), 10).rows
        val p0 = rows.first { it.label == "P(X = 0)" }
        assertEquals("1/6 ≈ 0.1666666667", p0.text)
        assertEquals("\\frac{1}{6} \\approx 0.1666666667", p0.tex)
        val p3 = rows.first { it.label == "P(X = 3)" }
        assertEquals("1/30 ≈ 0.0333333333", p3.text)
        assertEquals("\\frac{1}{30} \\approx 0.0333333333", p3.tex)

        val binomial = computeBinomialRows(listOf("4", "1/3"), 10).rows
        val b0 = binomial.first { it.label == "P(X = 0)" }
        assertEquals("16/81 ≈ 0.1975308642", b0.text)
        assertEquals("\\frac{16}{81} \\approx 0.1975308642", b0.tex)

        // N > 2000 只给数值列（Dart 同口径）：仍保留精确分母上限行为。
        val big = computeHypergeometricRows(listOf("2001", "1001", "2"), 6).rows
        val bigP = big.first { it.label == "P(X = 0)" }
        assertTrue("大 N 不应带分数 TeX", bigP.tex.isNullOrBlank())
        assertFalse("大 N 概率文本仍应有数值", bigP.text.isBlank())
    }

    @Test
    fun withApproxTexFormatsFractions() {
        assertEquals("\\frac{1}{4} \\approx 0.25", ExactApproxFormatter.withApproxTex("1/4", "0.25"))
        assertEquals("-\\frac{2}{3} \\approx -0.6666666667",
            ExactApproxFormatter.withApproxTex("-2/3", "-0.6666666667"))
        assertEquals("\\frac{1}{2}", ExactApproxFormatter.withApproxTex("1/2", ""))
        assertNull("整数不生成分数 TeX", ExactApproxFormatter.withApproxTex("1", "1"))
        assertEquals("\\frac{1}{3} \\approx 0.333333", ExactApproxFormatter.withApproxTex("1/3", "0.333333"))
    }

    @Test
    fun convolutionRowsCarryWithApproxTex() {
        val rows = computeConvolutionRows(
            listOf(com.nonvioce.cal.tools.ConvRow("0", "1/2"), com.nonvioce.cal.tools.ConvRow("1", "1/2")),
            listOf(
                com.nonvioce.cal.tools.ConvRow("0", "1/3"),
                com.nonvioce.cal.tools.ConvRow("1", "1/3"),
                com.nonvioce.cal.tools.ConvRow("2", "1/3"),
            ),
            6,
        )
        assertEquals("1/6 ≈ 0.166667", rows[0].text)
        assertEquals("\\frac{1}{6} \\approx 0.166667", rows[0].tex)
        assertTrue("概率总和 1 无分数 TeX", rows.last().tex == null)
    }

    @Test
    fun cuoWeiFormulaRowCarriesRenderableTex() {
        val rows = computeCuoWeiRows(listOf("1", "0", "3", "0"), 6)
        val formula = rows[0].tex
        assertNotNull("错位相减结果行必须带 TeX（否则渲染不到公式）", formula)
        assertTrue("TeX 应含 S_{n}：$formula", formula!!.contains("S_{n}"))
        assertTrue("TeX 应含系数分数：$formula", formula.contains("\\frac{3}{2}"))
        assertTrue("TeX 应含 q^n：$formula", formula.contains("{3}^{n}"))
    }

    @Test
    fun symmetryLineAboutPointUsesMinusC() {
        // 直线 x - 2 = 0 关于点 (2, 3)：点在直线上，对称直线仍是 x - 2 = 0。
        // 旧式 C - 2Ax - 2By 会给出 x - 6 = 0；正确式 -2Ax - 2By - C = -2。
        val onLine = computeSymmetryRows(listOf("1", "0", "-2", "2", "3"), 1, 10)
        assertEquals("x - 2 = 0", onLine[0].text)
        assertNotNull(onLine[0].tex)

        // 直线 2x + 1 = 0 关于原点：2x - 1 = 0（C' = -C）。
        val aboutOrigin = computeSymmetryRows(listOf("2", "0", "1", "0", "0"), 1, 10)
        assertEquals("2*x - 1 = 0", aboutOrigin[0].text)

        // 模式 0 / 2 不回归。
        assertEquals("(-7/5 ≈ -1.4, -1/5 ≈ -0.2)",
            computeSymmetryRows(listOf("1", "1", "2", "1", "0"), 0, 10)[0].text)
        assertEquals("x = 0",
            computeSymmetryRows(listOf("1", "0", "0", "0", "1", "0"), 2, 10)[0].text)
    }

    // ---------------------------------------------------------------- 发布契约

    @Test
    fun ciAndReleaseWorkflowsTargetPlugin111Zip() {
        val ci = repoFile(".github/workflows/native-ci.yml")
        assertTrue("native-ci 打包/上传/汇总需指向 1.1.2 zip", ci.contains("math-tools-1.1.3.zip"))
        assertFalse("native-ci 不应残留旧版 zip 路径", ci.contains("math-tools-1.1.1.zip"))
        val release = repoFile(".github/workflows/plugin-release.yml")
        assertTrue(release.contains("plugin-math-tools-v1.1.3"))
        assertTrue("Release 说明同步 apiVersion=2", release.contains("apiVersion=2"))
    }
}
