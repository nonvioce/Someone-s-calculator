package com.nonvioce.cal

import com.nonvioce.cal.engine.SymEngineNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * 批次 51：SymEngine JNI 探针（host linux-x86_64 .so 由 build_symengine_host.sh 生成）。
 *
 * 只验证「能编、能跑」：eval / diff / solve / latex 各一条；真实输出打到 stdout，
 * 以 SYMENGINE_PROBE 前缀供 CI 报告采集。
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
        // SymEngine 的 str 用 ** 表示幂；接受 3*x**2 / 3*x^2 / 3x^2 等等价写法。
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
}
