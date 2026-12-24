package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacNative
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * 批次 59：Giac JNI 探针（host linux-x86_64 .so 由 build_giac_host.sh 生成）。
 *
 * 输出统一带 GIAC_PROBE 前缀，供 CI 报告采集 5 个例子的真实返回值。
 * 断言保持宽松：能算出结果、不返回 ERROR 即可。
 */
class GiacProbeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun loadNative() {
            val os = System.getProperty("os.name").lowercase()
            val arch = System.getProperty("os.arch").lowercase()
            assumeTrue(
                "Giac host 探针只在 linux x86_64 上跑：$os/$arch",
                os.contains("linux") && (arch == "amd64" || arch == "x86_64"),
            )
            val candidates = listOf(
                File("src/test/resources/native/linux-x86_64/libgiac_jni.so"),
                File("app/src/test/resources/native/linux-x86_64/libgiac_jni.so"),
                File("native/app/src/test/resources/native/linux-x86_64/libgiac_jni.so"),
            )
            val lib = candidates.firstOrNull { it.isFile }
                ?: error(
                    "找不到 host libgiac_jni.so，先运行 native/scripts/build_giac_host.sh：" +
                        File(".").absolutePath,
                )
            System.load(lib.absolutePath)
            println("GIAC_PROBE loaded=${lib.absolutePath}")
        }
    }

    @Test
    fun integrateProbe() {
        val out = GiacNative.nativeEval("integrate(x^2, x)")
        println("GIAC_PROBE integrate(x^2, x) = $out")
        assertTrue("integrate 应返回含 x^3 的结果：$out", out.contains("3") && out.contains("x"))
        assertTrue("integrate 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }

    @Test
    fun limitProbe() {
        val out = GiacNative.nativeEval("limit(sin(x)/x, x, 0)")
        println("GIAC_PROBE limit(sin(x)/x, x, 0) = $out")
        assertTrue("limit(sin(x)/x, x, 0) 应为 1：$out", out.trim() == "1")
    }

    @Test
    fun solveProbe() {
        val out = GiacNative.nativeEval("solve(x^2-1, x)")
        println("GIAC_PROBE solve(x^2-1, x) = $out")
        assertTrue("solve 应包含两个根 -1 与 1：$out", out.contains("-1") && out.contains("1"))
        assertTrue("solve 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }

    @Test
    fun solveEquationProbe() {
        val out = GiacNative.nativeEval("solve(x^2-1=0, x)")
        println("GIAC_PROBE solve(x^2-1=0, x) = $out")
        assertTrue("solve(x^2-1=0, x) 应包含两个根 -1 与 1：$out", out.contains("-1") && out.contains("1"))
        assertTrue("solve 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }

    @Test
    fun assignmentProbe() {
        val out = GiacNative.nativeEval("probe_x := 5")
        println("GIAC_PROBE probe_x := 5 = $out")
        val next = GiacNative.nativeEval("probe_x+1")
        println("GIAC_PROBE probe_x+1 = $next")
        assertTrue(":= 赋值后 probe_x+1 应为 6：$next", next.trim() == "6")
    }

    @Test
    fun diffProbe() {
        val out = GiacNative.nativeEval("diff(x^3, x)")
        println("GIAC_PROBE diff(x^3, x) = $out")
        assertTrue("diff(x^3, x) 应含 3 与 x：$out", out.contains("3") && out.contains("x"))
        assertTrue("diff 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }

    @Test
    fun laplaceProbe() {
        val out = GiacNative.nativeEval("laplace(e^(a*t), t, s)")
        println("GIAC_PROBE laplace(e^(a*t), t, s) = $out")
        assertTrue("laplace 应含 s 与 a：$out", out.contains("s") && out.contains("a"))
        assertTrue("laplace 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }

    @Test
    fun latexProbe() {
        val out = GiacNative.nativeLatex("x^2-1")
        println("GIAC_PROBE latex(x^2-1) = $out")
        assertTrue("latex 应含 x 与 2：$out", out.contains("x") && out.contains("2"))
        assertTrue("latex 不应返回 ERROR：$out", !out.startsWith("ERROR:"))
    }
}
