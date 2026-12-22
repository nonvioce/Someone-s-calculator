package com.nonvioce.cal

import com.nonvioce.cal.engine.SymEngineNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 批次 52：SymEngine JNI 与翻译层探针（host linux-x86_64 .so 由 build_symengine_host.sh 生成）。
 *
 * 输出统一带 SYMENGINE_PROBE 前缀，供 CI 报告采集本轮要求的实际返回值。
 */
class SymEngineProbeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun loadNative() {
            val os = System.getProperty("os.name").lowercase()
            val arch = System.getProperty("os.arch").lowercase()
            assumeTrue(
                "SymEngine host 探针只在 linux x86_64 上跑：$os/$arch",
                os.contains("linux") && (arch == "amd64" || arch == "x86_64"),
            )
            val candidates = listOf(
                File("src/test/resources/native/linux-x86_64/libsymengine_jni.so"),
                File("app/src/test/resources/native/linux-x86_64/libsymengine_jni.so"),
                File("native/app/src/test/resources/native/linux-x86_64/libsymengine_jni.so"),
            )
            val lib = candidates.firstOrNull { it.isFile }
                ?: error(
                    "找不到 host libsymengine_jni.so，先运行 native/scripts/build_symengine_host.sh：" +
                        File(".").absolutePath,
                )
            System.load(lib.absolutePath)
            println("SYMENGINE_PROBE loaded=${lib.absolutePath}")
        }
    }

    @Test
    fun evalProbe() {
        val sum = SymEngineNative.nativeEval("2+3")
        println("SYMENGINE_PROBE eval(2+3) = $sum")
        assertEquals("5", sum)

        val twice = SymEngineNative.nativeEval("x+x")
        println("SYMENGINE_PROBE eval(x+x) = $twice")
        assertEquals("2*x", twice)
    }

    @Test
    fun diffProbe() {
        val out = SymEngineNative.nativeDiff("x^3", "x")
        println("SYMENGINE_PROBE diff(x^3, x) = $out")
        assertEquals("3*x^2", out.replace("**", "^").replace(" ", ""))
    }

    @Test
    fun solveProbe() {
        val out = SymEngineNative.nativeSolve("x^2-1", "x")
        println("SYMENGINE_PROBE solve(x^2-1, x) = $out")
        val roots = out.trim()
            .removePrefix("{")
            .removeSuffix("}")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        assertEquals(setOf("-1", "1"), roots)
    }

    @Test
    fun latexProbe() {
        val out = SymEngineNative.nativeLatex("x^2-1")
        println("SYMENGINE_PROBE latex(x^2-1) = $out")
        assertTrue("latex 应含 x^2 与 1：$out", out.contains("x^2") && out.contains("1"))
    }

    @Test
    fun evalfSimplifySubsProbe() {
        val num = SymEngineNative.nativeEvalf("sqrt(2)", 15)
        println("SYMENGINE_PROBE evalf(sqrt(2)) = $num")
        assertEquals(1.4142135623730951, num.toDouble(), 1e-12)

        val simplified = SymEngineNative.nativeSimplify("x+x")
        println("SYMENGINE_PROBE simplify(x+x) = $simplified")
        assertEquals("2*x", simplified)

        val subbed = SymEngineNative.nativeSubs("x^2+1", "x", "3")
        println("SYMENGINE_PROBE subs(x^2+1, x=3) = $subbed")
        assertEquals("10", subbed)

        val err = SymEngineNative.nativeEval("2+")
        println("SYMENGINE_PROBE eval(2+) = $err")
        assertTrue("非法表达式必须返回 ERROR 而不是崩溃：$err", err.startsWith("ERROR:"))
    }

    @Test
    fun translationLayerProbe() {
        val sin0 = SymjaEngine.evaluateSync("Sin[0]")
        println("SYMENGINE_PROBE eval(Sin[0]) = $sin0")
        assertEquals("0", sin0)

        val diff = SymjaEngine.evaluateSync("D[x^3, x]")
        println("SYMENGINE_PROBE eval(D[x^3, x]) = $diff")
        assertEquals("3*x^2", diff.replace("**", "^").replace(" ", ""))

        val solve = SymjaEngine.evaluateSync("Solve[x^2 == 1, x]")
        println("SYMENGINE_PROBE eval(Solve[x^2 == 1, x]) = $solve")
        val roots = solve.trim().removePrefix("{").removeSuffix("}")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        assertEquals(setOf("-1", "1"), roots)

        val exactSqrt = SymjaEngine.evaluateSync("Sqrt[2]")
        println("SYMENGINE_PROBE eval(Sqrt[2]) = $exactSqrt")
        assertTrue("精确模式应保留根式：$exactSqrt", exactSqrt.contains("sqrt(2)"))

        val latch = CountDownLatch(1)
        var approx: SymjaEngine.Result? = null
        SymjaEngine.evaluateAsync(
            "Sqrt[2]",
            approximate = true,
            preview = false,
            approxDigits = 10,
        ) { r ->
            approx = r
            latch.countDown()
        }
        assertTrue("evaluateAsync 应在 15s 内回调", latch.await(15, TimeUnit.SECONDS))
        val r = approx!!
        println("SYMENGINE_PROBE approx(Sqrt[2], 10) ok=${r.ok} text=${r.text} tex=${r.tex} error=${r.error}")
        assertTrue("近似求值应成功：${r.error}", r.ok)
        assertTrue("近似结果应为 1.4142135624：${r.text}", r.text!!.startsWith("1.414213562"))

        val unsupported = SymjaEngine.evaluateSync("With[{x=1}, x]")
        println("SYMENGINE_PROBE eval(With[...]) = $unsupported")
        assertTrue("暂不支持的表达式应返回可读错误：$unsupported", unsupported.startsWith("Error: "))
    }
}
