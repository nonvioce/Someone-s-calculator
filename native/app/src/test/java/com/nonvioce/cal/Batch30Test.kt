package com.nonvioce.cal

import com.nonvioce.cal.tools.CoalescingTaskRunner
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeCircleEquation
import com.nonvioce.cal.tools.computeConvolution
import com.nonvioce.cal.tools.computeHypergeometric
import com.nonvioce.cal.tools.computeRegression
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.computeVectorNormal
import com.nonvioce.cal.tools.computePointAboutLine
import com.nonvioce.cal.tools.logGamma
import com.nonvioce.cal.tools.TestEngineBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 批次 30：ToolsActivity 队列合并/busy、对称输入缓存、KeypadView 缓存、Dart/Kotlin 语义同步与 CI 版本推导。 */
class Batch30Test {
    init {
        TestEngineBridge.install()
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun repoFile(relative: String): String = listOf(
        relative,
        "../$relative",
        "../../$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到仓库文件 $relative")

    private fun expectInputError(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    @Test
    fun coalescingRunnerKeepsOnlyLatestQueuedTask() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val firstFinished = CountDownLatch(1)
        val ran = AtomicInteger(0)
        val lastValue = AtomicInteger(0)
        val runner = CoalescingTaskRunner("batch30-test")
        try {
            runner.submit {
                ran.incrementAndGet()
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                firstFinished.countDown()
            }
            assertTrue("首个任务应开始", started.await(5, TimeUnit.SECONDS))
            runner.submit {
                ran.incrementAndGet()
                lastValue.set(1)
            }
            runner.submit {
                ran.incrementAndGet()
                lastValue.set(2)
            }
            runner.submit {
                ran.incrementAndGet()
                lastValue.set(3)
            }
            assertTrue("忙状态覆盖运行与排队", runner.isBusy())
            release.countDown()
            assertTrue("等待空闲", runner.awaitIdle(5000))
            assertEquals("正在跑的 1 个 + 排队只保留最新的 1 个", 2, ran.get())
            assertEquals("排队任务被最新一次覆盖", 3, lastValue.get())
            assertFalse(runner.isBusy())
        } finally {
            release.countDown()
            runner.close()
        }
    }

    @Test
    fun toolsActivityUsesCoalescedBusyStateAndSymmetryCache() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue("不再每次 newSingleThreadExecutor", !src.contains("Executors.newSingleThreadExecutor"))
        assertTrue("接入 CoalescingTaskRunner", src.contains("CoalescingTaskRunner("))
        assertTrue("提交走 taskRunner.submit", src.contains("taskRunner.submit"))
        assertTrue("busy 标志 + 按钮文案", src.contains("private var busy = false") && src.contains("计算中…"))
        assertTrue("busy 时禁用按钮", src.contains("runButton.isEnabled = !busy"))
        assertTrue("对称输入缓存", src.contains("symmetryCache") && src.contains("restoreSymmetryFields()"))
        assertTrue("缓存进 Bundle", src.contains("KEY_SYMMETRY_PREFIX"))
        assertTrue("销毁回收 worker", src.contains("taskRunner.close()"))
        val runner = source("java/com/nonvioce/cal/tools/CoalescingTaskRunner.kt")
        assertTrue("单线程 daemon worker", runner.contains("isDaemon = true"))
        assertTrue("排队位只有最新任务", runner.contains("pending = task"))
    }

    @Test
    fun keypadCachesThemeColorsAndTypefaces() {
        val src = source("java/com/nonvioce/cal/keypad/KeypadView.kt")
        assertTrue("缓存 attr id", src.contains("attrIdCache.getOrPut"))
        assertTrue("缓存 attr color", src.contains("attrColorCache.getOrPut"))
        assertTrue("缓存角色配色", src.contains("keyColorCache[role]"))
        assertTrue("Typeface 常量", src.contains("TYPEFACE_BOLD") && src.contains("TYPEFACE_SANS"))
        // onDraw 绘制路径里不再每帧 Typeface.create（只允许 companion 里 3 处）。
        val creates = Regex("Typeface\\.create\\(").findAll(src).count()
        assertEquals("Typeface.create 仅在 companion 初始化", 3, creates)
        assertTrue("切换页清缓存", src.contains("attrColorCache.clear()"))
        assertTrue(
            "插件主题描边按 palette.outlineWidthDp（E-Ink 即 1dp 黑边）",
            src.contains("strokePaint.strokeWidth = dp(p.outlineWidthDp).toFloat()") &&
                src.contains("p.outlineWidthDp > 0"),
        )
    }

    @Test
    fun aboutRemovedDeprecatedDependenciesAndListsGiac() {
        assertTrue(
            "关于页不再列 NanoHTTPD / Symja",
            AboutInfo.DEPENDENCIES.none { it.name == "NanoHTTPD" || it.name.contains("Symja") },
        )
        assertTrue("关于页列 Giac", AboutInfo.DEPENDENCIES.any { it.name == "Giac" })
    }

    @Test
    fun regressionGuardsAllEqualAndClampsCorrelation() {
        assertEquals(
            "x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）",
            expectInputError { computeRegression(listOf(0.1, 0.1, 0.1), listOf(1.0, 2.0, 3.0)) },
        )
        assertEquals(
            "至少需要两个数据点",
            expectInputError { computeRegression(listOf(1.0), listOf(2.0)) },
        )
        val large = computeRegression(
            listOf(1e150, 2e150, 3e150),
            listOf(1e150, 2e150, 3.1e150),
        )
        assertTrue(
            "分开开方避免 sxx·syy 溢出，r 必须有限且在 [-1,1]：${large.r}",
            large.r.isFinite() && large.r >= -1.0 && large.r <= 1.0,
        )
        assertTrue("r² 必须在 [0,1]：${large.r2}", large.r2 >= 0.0 && large.r2 <= 1.0)
        val normal = computeRegression(listOf(1.0, 2.0, 3.0), listOf(2.0, 4.0, 6.0))
        assertEquals(1.0, normal.r, 1e-12)
        assertTrue("r² 不超过 1: ${normal.r2}", normal.r2 <= 1.0)
    }

    @Test
    fun statisticalChartsRejectsNegativePieAndKeepsZeroTotal() {
        val negative = source("java/com/nonvioce/cal/tools/ToolCores.kt")
        assertTrue(negative.contains("饼图的数值不能为负数"))
        assertEquals(
            "饼图的数值不能为负数（第 1 行：-1）",
            expectInputError {
                computeStatisticalCharts("pie", listOf(listOf("A", "-1"), listOf("B", "2")))
            },
        )
        val pie = computeStatisticalCharts("pie", listOf(listOf("A", "10"), listOf("B", "30")))
        assertEquals(listOf(25.0, 75.0), pie.percentages)
        val zero = computeStatisticalCharts("pie", listOf(listOf("A", "0"), listOf("B", "0")))
        assertEquals(emptyList<Double>(), zero.percentages)
        val barNegative = computeStatisticalCharts("bar", listOf(listOf("A", "-5"), listOf("B", "5")))
        assertEquals(listOf(-5.0, 5.0), barNegative.values)
    }

    @Test
    fun circleConvolutionSymmetryAndVectorBoundaryMatchDart() {
        val far = computeCircleEquation(1e6, 0.0, 1e6, 1.0, 1e6 - 1, 0.0)
        assertTrue("远离原点的三角形不应误判共线：${far.radius}", far.radius.isFinite() && far.radius > 0.0)
        assertEquals(
            "三点共线（没有外接圆）",
            expectInputError { computeCircleEquation(0.0, 0.0, 1.0, 1.0, 2.0, 2.0) },
        )

        val conv = computeConvolution(
            listOf(1e12, 1e12 + 1), listOf(0.5, 0.5),
            listOf(0.0), listOf(1.0),
        )
        assertEquals("大数值下相邻整数取值不应被容差合并", 2, conv.values.size)

        val tiny = computePointAboutLine(1.0, 2.0, 1e-13, 0.0, 0.0)
        assertEquals(-1.0, tiny.x, 1e-12)
        assertEquals(2.0, tiny.y, 1e-12)
        assertEquals(
            "直线系数的绝对值过大（A²+B² 溢出）",
            expectInputError { computePointAboutLine(1.0, 2.0, 1e200, 0.0, 0.0) },
        )

        assertEquals(
            "三点共线（AB × AC 为零向量）",
            expectInputError {
                computeVectorNormal(0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 2.0, 2.0, 0.0)
            },
        )
        assertEquals(
            "B 与 C 不能是同一个点（BC 为零向量）",
            expectInputError {
                computeVectorNormal(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 4.0, 5.0, 6.0)
            },
        )
        val normal = computeVectorNormal(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        assertEquals(1.0, normal.x, 1e-12)
        assertEquals(1.0, normal.y, 1e-12)
        assertEquals(1.0, normal.z, 1e-12)
    }

    @Test
    fun discreteProbabilitiesStayInUnitRangeAndLogGammaGuardsDomain() {
        // N=100000, M=50000, n=1 → 支撑 k=0,1 两个点，各 0.5。
        val h = computeHypergeometric(100000, 50000, 1)
        assertEquals(2, h.probabilities.size)
        for (prob in h.probabilities) {
            assertTrue("概率应在 [0,1]：$prob", prob >= 0.0 && prob <= 1.0)
        }
        assertEquals(1.0, h.probabilities.sum(), 1e-6)
        assertEquals(0.5, h.probabilities[0], 1e-6)
        assertEquals(0.5, h.probabilities[1], 1e-6)
        assertTrue(
            "logGamma 拒绝非正参数",
            runCatching { logGamma(0.0) }.exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun goldenAndCiVersionDerivationWired() {
        val gen = repoFile("parity/bin/generate_golden.dart")
        for (name in listOf(
            "all-equal-float", "large-scale-overflow-guard", "pie-normal", "pie-negative",
            "far-from-origin", "large-values-distinct", "tiny-line-coefficients", "duplicate-bc",
        )) {
            assertTrue("golden 新用例 $name", gen.contains("'$name'"))
        }
        val versionProps = repoFile("native/version.properties")
        assertTrue(versionProps.contains("buildNumber=41"))
        assertTrue(versionProps.contains("versionName=2.1.0-beta.2"))
        val gradle = listOf("build.gradle.kts", "app/build.gradle.kts", "native/app/build.gradle.kts")
            .map(::File)
            .firstOrNull { it.isFile && it.readText().contains("versionProperties") }
            ?.readText()
            ?: error("找不到 native/app/build.gradle.kts")
        assertTrue("gradle 读 version.properties", gradle.contains("version.properties"))
        val nativeCi = repoFile(".github/workflows/native-ci.yml")
        assertTrue("Dart SDK 固定", nativeCi.contains("sdk: '3.13.5'"))
        assertFalse("不再 floating stable", nativeCi.contains("sdk: stable"))
        assertTrue("native-ci 从 version.properties 取预期版本", nativeCi.contains("native/version.properties"))
        val buildApk = repoFile(".github/workflows/build-apk.yml")
        assertTrue("tag 推导版本", buildApk.contains("从 tag 推导版本") && buildApk.contains("GITHUB_REF_NAME"))
        assertTrue("构建传版本属性", buildApk.contains("-PversionName=\${{ steps.version.outputs.version_name }}"))
    }
}
