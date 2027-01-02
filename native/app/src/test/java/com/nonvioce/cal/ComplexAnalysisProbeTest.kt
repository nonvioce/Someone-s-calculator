package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacNative
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * 批次 101/102：复变函数插件 Giac 能力探针（host linux-x86_64 .so）。
 *
 * 只打印 `GIAC_PROBE` 行供 CI 日志采集，不做严格断言。
 * 每个表达式在独立子 JVM 中求值并带超时：单个表达式卡死/吃内存时强杀子进程，
 * 不会拖挂测试 worker、也不会让 CI 日志丢失。
 */
class ComplexAnalysisProbeTest {
    companion object {
        private var libPath = ""
        private var javaBin = ""
        private var childClasspath = ""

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
                ?: error("找不到 host libgiac_jni.so")
            libPath = lib.absolutePath
            javaBin = File(System.getProperty("java.home"), "bin/java").absolutePath

            val entries = linkedSetOf<String>()
            System.getProperty("java.class.path")
                ?.split(File.pathSeparator)
                ?.filter { it.isNotBlank() }
                ?.let { entries.addAll(it) }
            val codeSources = listOf(
                ComplexProbeChild::class.java,
                GiacNative::class.java,
                KotlinVersion::class.java,
            )
            for (cls in codeSources) {
                val loc = runCatching {
                    cls.protectionDomain?.codeSource?.location?.toURI()?.let { File(it).absolutePath }
                }.getOrNull()
                if (!loc.isNullOrBlank()) entries.add(loc)
            }
            childClasspath = entries.joinToString(File.pathSeparator)
            println("GIAC_PROBE loaded=$libPath classpath_entries=${entries.size}")
            System.out.flush()
        }
    }

    private fun probe(label: String, expr: String, timeoutMs: Long = 6000): String {
        val t0 = System.nanoTime()
        val out = runChild(expr, timeoutMs)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("GIAC_PROBE $label (${ms}ms) :: $expr => $out")
        System.out.flush()
        return out
    }

    private fun runChild(expr: String, timeoutMs: Long): String {
        val pb = ProcessBuilder(
            javaBin,
            "-Xmx512m",
            "-cp",
            childClasspath,
            "com.nonvioce.cal.ComplexProbeChild",
            libPath,
        )
        pb.redirectErrorStream(true)
        val proc = pb.start()
        proc.outputStream.use { it.write(expr.toByteArray(Charsets.UTF_8)) }
        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            proc.waitFor(5, TimeUnit.SECONDS)
            return "TIMEOUT>${timeoutMs}ms"
        }
        val text = proc.inputStream.bufferedReader().use { it.readText() }.trim()
        return if (text.isEmpty()) "EXIT:${proc.exitValue()}" else text
    }

    /** 与插件 ComplexCore.numericIntegral 相同口径的圆围道 Simpson 展开式（逐节点 evalf）。 */
    private fun simpsonCircle(f: String, z0: String, r: String, n: Int, prec: Int = 15): String {
        val zExpr = "($z0)+($r)*exp(i*t)"
        val dzExpr = "i*($r)*exp(i*t)"
        val g = "subst(($f), z, ($zExpr))*($dzExpr)"
        val a = "(0)"
        val b = "(2*pi)"
        val h = "(($b)-($a))/$n"
        fun node(j: Int) = "$a+($j)*($h)"
        fun valueAt(j: Int) = "evalf(subst(($g), t, ${node(j)}), $prec)"
        val parts = mutableListOf<String>()
        parts.add(valueAt(0))
        parts.add(valueAt(n))
        for (j in 1 until n step 2) parts.add("4*(${valueAt(j)})")
        for (j in 2 until n step 2) parts.add("2*(${valueAt(j)})")
        return "evalf(($h)/3*(${parts.joinToString("+")}), $prec)"
    }

    @Test
    fun residueProbe() {
        probe("residue 1/(z^2+1) at i", "residue(1/(z^2+1), z, i)")
        probe("evalf residue 1/(z^2+1) at i", "evalf(residue(1/(z^2+1), z, i), 12)")
        probe("residue exp(z)/z^5 at 0", "residue(exp(z)/z^5, z, 0)")
        probe("evalf residue exp(z)/z^5 at 0", "evalf(residue(exp(z)/z^5, z, 0), 12)")
        probe("residue 1/(z-1)^2 at 1", "residue(1/(z-1)^2, z, 1)")
        probe("residue sin(z)/z at 0", "residue(sin(z)/z, z, 0)")
        probe("residue 1/(z(z-1)) at 0", "residue(1/(z*(z-1)), z, 0)")
        probe("residue 1/(z(z-1)) at 1", "residue(1/(z*(z-1)), z, 1)")
        probe("residue exp(z)/(z-1) at 1", "residue(exp(z)/(z-1), z, 1)")
        probe("residue 1/(z^2+1) at 0", "residue(1/(z^2+1), z, 0)")
        probe("residue 1/(z^2+1) at 2i", "residue(1/(z^2+1), z, 2*i)")
        probe("residue 1/z^2 at 0", "residue(1/z^2, z, 0)")
    }

    @Test
    fun solveDenomNumerProbe() {
        probe("solve z^2+1=0", "solve(z^2+1=0, z)")
        probe("solve z^2+1", "solve(z^2+1, z)")
        probe("solve z^5=0", "solve(z^5=0, z)")
        probe("solve z^2+2z+5=0", "solve(z^2+2*z+5=0, z)")
        probe("solve (z-1)^2(z+2)=0", "solve((z-1)^2*(z+2)=0, z)")
        probe("cSolve z^2+1=0", "cSolve(z^2+1=0, z)")
        probe("cSolve z^2+1", "cSolve(z^2+1, z)")
        probe("cSolve z^2+2z+5=0", "cSolve(z^2+2*z+5=0, z)")
        probe("cSolve z^5=0", "cSolve(z^5=0, z)")
        probe("cSolve (z-1)^2(z+2)=0", "cSolve((z-1)^2*(z+2)=0, z)")
        probe("cZeros z^2+1", "cZeros(z^2+1, z)")
        probe("proots [1,0,1]", "proots([1,0,1])")
        probe("denom 1/(z^2+1)", "denom(1/(z^2+1))")
        probe("denom exp(z)/z^5", "denom(exp(z)/z^5)")
        probe("denom tan(z)", "denom(tan(z))")
        probe("numer 1/(z^2+1)", "numer(1/(z^2+1))")
        probe("numer exp(z)/z^5", "numer(exp(z)/z^5)")
        probe("numer tan(z)", "numer(tan(z))")
        probe("numer (z^2-1)/(z^2+1)", "numer((z^2-1)/(z^2+1))")
        probe("denom sin(z)/z", "denom(sin(z)/z)")
        probe("factor z^2+1", "factor(z^2+1)")
        // 批次 103：核对超越函数说明，判断哪些可用作极点检测依据
        probe("cSolve cos(z)=0", "cSolve(cos(z)=0, z)")
        probe("denom tan2sincos tan(z)", "denom(tan2sincos(tan(z)))")
        probe("denom exp(1/z)", "denom(exp(1/z))")
        probe("numer exp(1/z)", "numer(exp(1/z))")
        probe("denom sin(1/z)", "denom(sin(1/z))")
    }

    @Test
    fun limitAndFormatProbe() {
        probe("limit (z-i)/(z^2+1) at i", "limit((z-i)/(z^2+1), z, i)")
        probe("limit (z-1)^2*(1/(z-1)^2)", "limit((z-1)^2*(1/(z-1)^2), z, 1)")
        probe("limit sin(z)/z at 0", "limit(sin(z)/z, z, 0)")
        probe("limit z^2/(z^2+1) at i", "limit(z^2/(z^2+1), z, i)")
        probe("limit 1/(z-1)^2 at 1", "limit((1/(z-1)^2), z, 1)")
        probe("limit (1/(z^2+1)) at i", "limit((1/(z^2+1)), z, i)")
        probe("limit exp(z)/z^5 at 0", "limit((exp(z)/z^5), z, 0)")
        probe("limit z^5*exp(z)/z^5 at 0", "limit((z-(0))^5*((exp(z)/z^5)), z, (0))")
        probe("limit (z-1)^2/(z-1)^2 at 1", "limit((z-(1))^2*((1/(z-1)^2)), z, (1))")
        probe("evalbool abs", "abs(1+i)<2")
        probe("evalf abs diff inside", "evalf(abs((i)-(0))-abs(2), 12)")
        probe("evalf pi*i/2", "evalf(pi*i/2, 12)")
        probe("evalf 2pii*(-i/2)", "evalf(2*pi*i*(-i/2), 12)")
        probe("evalf 2pii*(1/24)", "evalf(2*pi*i*(1/24), 12)")
        probe("evalf coord i", "evalf([re((i)), im((i))], 12)")
        probe("evalf coord -i", "evalf([re((-i)), im((-i))], 12)")
        probe("residue 1/(z^2+1) at -i", "residue(1/(z^2+1), z, -i)")
        probe("evalf coord 1/(2*i)", "evalf([re((1/(2*i))), im((1/(2*i)))], 12)")
        probe("evalf coord 2*pi*i/(2*i)", "evalf(2*pi*i/(2*i), 12)")
    }

    @Test
    fun residueTheoremAndSimpsonProbe() {
        probe(
            "residue theorem full |z|=2",
            "2*pi*i*(residue(1/(z^2+1), z, i)+residue(1/(z^2+1), z, -i))",
        )
        probe(
            "evalf residue theorem full |z|=2",
            "evalf(2*pi*i*(residue(1/(z^2+1), z, i)+residue(1/(z^2+1), z, -i)), 12)",
        )
        probe(
            "residue theorem single pole i",
            "2*pi*i*residue(1/(z^2+1), z, i)",
        )
        probe(
            "evalf residue theorem single pole i",
            "evalf(2*pi*i*residue(1/(z^2+1), z, i), 12)",
        )
        probe(
            "2*pi*i*sum residue k=1..1",
            "evalf(2*pi*i*sum(residue(1/(z^2+1), z, k*i), k=1..1), 12)",
        )
        probe("sum 0..1 of subst", "evalf(sum(subst(1/(z^2+1), z, k), k=0..1), 12)")
        probe(
            "symbolic sum simpson n=16 R=2",
            "evalf(sum(subst(1/((2*exp(i*t))^2+1)*(2*i*exp(i*t)), t, k*2*pi/16), k=0..15)*2*pi/16, 12)",
        )
        probe(
            "concrete simpson n=16 |z|=2",
            simpsonCircle("1/(z^2+1)", "0", "2", 16),
        )
        probe(
            "concrete simpson n=16 |z-i|=1",
            simpsonCircle("1/(z^2+1)", "i", "1", 16),
        )
    }
}
