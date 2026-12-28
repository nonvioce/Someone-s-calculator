package com.nonvioce.cal.plugin

import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.computeChiSquareRows
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import com.nonvioce.cal.tools.computeHistogramRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 82：卷积分布列精确分数 + 小数近似、其它分布工具审计、插件 1.1.2 / v2.0.0 版本契约。
 */
class Batch82PluginTest {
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

    @Test
    fun convolutionDecimalProbabilitiesKeepExactFractionAndApproxTex() {
        val rows = computeConvolutionRows(
            listOf(ConvRow("0", "0.2"), ConvRow("1", "0.8")),
            listOf(ConvRow("0", "0.25"), ConvRow("1", "0.75")),
            10,
        )
        assertEquals(
            listOf("X + Y = 0", "X + Y = 1", "X + Y = 2", "概率总和"),
            rows.map { it.label },
        )
        // 0.2 → 1/5、0.8 → 4/5；概率乘积先在 Giac 有理化回分数，再附 evalf 近似。
        assertEquals("1/20 ≈ 0.05", rows[0].text)
        assertEquals("\\frac{1}{20} \\approx 0.05", rows[0].tex)
        assertEquals("7/20 ≈ 0.35", rows[1].text)
        assertEquals("\\frac{7}{20} \\approx 0.35", rows[1].tex)
        assertEquals("3/5 ≈ 0.6", rows[2].text)
        assertEquals("\\frac{3}{5} \\approx 0.6", rows[2].tex)
        // 概率总和仍精确为 1，且整数不生成分数 TeX。
        assertEquals("1", rows.last().text)
        assertNull("概率总和为 1 时不出 TeX", rows.last().tex)
    }

    @Test
    fun convolutionDecimalFractionInputsAreRationalizedBeforeGiac() {
        // 小数分数 0.2/0.4 的分子/分母也先转精确有理，再参与卷积求和。
        val rows = computeConvolutionRows(
            listOf(ConvRow("0", "0.2/0.4"), ConvRow("1", "0.5")),
            listOf(ConvRow("0", "1")),
            10,
        )
        assertEquals(3, rows.size)
        assertEquals("1/2 ≈ 0.5", rows[0].text)
        assertEquals("\\frac{1}{2} \\approx 0.5", rows[0].tex)
        assertEquals("1/2 ≈ 0.5", rows[1].text)
        assertEquals("1", rows[2].text)
    }

    @Test
    fun distributionToolsAuditHasNoDecimalOnlyProbabilityColumns() {
        // 卡方：K² 精确分数 + 近似（不是只有小数）。
        val chi = computeChiSquareRows(listOf("10", "20", "30", "40"), 10)
        assertEquals("50/63", chi[0].text)
        assertEquals("\\frac{50}{63}", chi[0].tex)
        assertEquals("K²（近似）", chi[1].label)
        assertEquals("0.7936507937", chi[1].text)

        // 直方图统计：均值/方差/中位数等精确分数 + 近似。
        val hist = computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", "3/4"), 10).rows
        assertEquals("均值", hist[0].label)
        assertEquals("7/6", hist[0].text)
        assertEquals("\\frac{7}{6}", hist[0].tex)
        assertEquals("均值（近似）", hist[1].label)
        assertEquals("1.1666666667", hist[1].text)

        // 分组分配：整数结果精确值与近似同值，单行精确输出（不出现只有小数的列）。
        val group = computeGroupAllocationRows(listOf("5", "3"), 10)
        assertEquals("150", group[0].text)
        assertEquals("25", group[1].text)
        assertTrue("整数结果不应被格式化成小数", group.none { it.text.contains(".") })
    }

    @Test
    fun plugin112AndHost200VersionContracts() {
        val manifest = PluginManifest.parse(
            repoFile("native/plugin-math-tools/src/main/assets/manifest.json"),
        )
        assertEquals("math-tools", manifest.id)
        assertEquals("1.1.3", manifest.version)
        assertEquals(2, manifest.apiVersion)
        // 已装 2.0.0-beta.6 的用户仍可加载：minAppVersion 只做索引/页面展示，
        // 实际门控是 apiVersion（PluginLoader / PluginInstaller 均检查 apiVersion）。
        assertEquals("2.0.0-beta.6", manifest.minAppVersion)
        assertTrue(
            repoFile("native/plugin-math-tools/build.gradle.kts")
                .contains("val pluginVersion = \"1.1.3\""),
        )
        val props = repoFile("native/version.properties")
        assertTrue(props.contains("versionName=2.1.0-beta.1"))
        assertTrue(props.contains("buildNumber=40"))
        val loader = repoFile("native/app/src/main/java/com/nonvioce/cal/plugin/PluginLoader.kt")
        assertTrue(loader.contains("manifest.apiVersion > PLUGIN_API_VERSION"))
        assertFalse("加载层不按 minAppVersion 字符串门控", loader.contains("minAppVersion"))

        val ci = repoFile(".github/workflows/native-ci.yml")
        assertTrue(ci.contains("math-tools-1.1.3.zip"))
        val release = repoFile(".github/workflows/plugin-release.yml")
        assertTrue(release.contains("plugin-math-tools-v1.1.3"))
        val buildApk = repoFile(".github/workflows/build-apk.yml")
        assertTrue(buildApk.contains("prerelease: \${{ contains(github.ref_name, '-') }}"))
        assertTrue(buildApk.contains("make_latest: \${{ !contains(github.ref_name, '-') }}"))
    }
}
