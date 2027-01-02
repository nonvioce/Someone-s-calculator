package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacNative
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * 批次 101：复变函数插件 Giac 能力探针（host linux-x86_64 .so）。
 *
 * 只打印 `GIAC_PROBE` 行供 CI 日志采集，不做严格断言；据此确定插件实现方案。
 * 探针只放快速表达式（符号积分避免复杂/嵌套超越函数，防止 Giac 长时间不返回）。
 */
class ComplexAnalysisProbeTest {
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
                ?: error("找不到 host libgiac_jni.so")
            System.load(lib.absolutePath)
            println("GIAC_PROBE loaded=${lib.absolutePath}")
        }
    }

    private fun probe(label: String, expr: String) {
        val out = try {
            GiacNative.nativeEval(expr)
        } catch (e: Throwable) {
            "EXCEPTION:${e.javaClass.simpleName}:${e.message}"
        }
        println("GIAC_PROBE $label :: $expr => $out")
    }

    private fun probeEvalf(label: String, expr: String, digits: Int = 12) {
        val out = try {
            GiacNative.nativeEvalf(expr, digits)
        } catch (e: Throwable) {
            "EXCEPTION:${e.javaClass.simpleName}:${e.message}"
        }
        println("GIAC_PROBE $label :: evalf($expr, $digits) => $out")
    }

    @Test
    fun residueProbe() {
        probe("residue z2+1 at i", "residue(1/(z^2+1), z, i)")
        probe("residue z2+1 at i approx", "evalf(residue(1/(z^2+1), z, i), 12)")
        probe("residue exp/z5 at 0", "residue(exp(z)/z^5, z, 0)")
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
    fun integrateProbe() {
        probe("int exp(it) 0..2pi", "integrate(exp(i*t), t, 0, 2*pi)")
        probeEvalf("int exp(it) 0..2pi", "integrate(exp(i*t), t, 0, 2*pi)")
        probe("int t real", "integrate(t, t, 0, 1)")
        probe("int i*t", "integrate(i*t, t, 0, 1)")
        probe("int segment z 0..1+i", "integrate((t*(1+i))*(1+i), t, 0, 1)")
        probe("int segment z^2 0..i", "integrate((i*t)^2*i, t, 0, 1)")
        probe("evalf subst complex", "evalf(subst(1/(2*exp(i*t)+1), t, 1.0), 12)")
        probe("re exp(it)", "re(exp(i*t))")
        probe("im exp(it)", "im(exp(i*t))")
        probe("re 1/(2exp(it)+1)", "re(1/(2*exp(i*t)+1))")
        probe("re subst numeric", "evalf(re(subst(1/(2*exp(i*t)+1), t, 1.0)), 12)")
        probe("im subst numeric", "evalf(im(subst(1/(2*exp(i*t)+1), t, 1.0)), 12)")
        probe("complex subst numeric", "evalf(subst(2*i*exp(i*t)/(4*exp(2*i*t)+1), t, 0.3), 12)")
        probe("sum numeric complex", "evalf(sum(subst(exp(i*t), t, k*2*pi/64), k=0..63), 12)")
        probe("sum numeric complex 2", "evalf(sum(subst(2*i*exp(i*t)/(4*exp(2*i*t)+1), t, k*2*pi/64), k=0..63)*2*pi/64, 12)")
        probe("sum numeric nodes", "evalf(sum(subst(exp(i*t), t, 0.1*k), k=0..3), 12)")
    }

    @Test
    fun numericIntegrationProbe() {
        probe("evalf sum real", "evalf(sum(subst(t^2, t, k/100), k=1..100)/100, 12)")
        probe("evalf sum complex circle", "evalf(sum(subst((1/((2*exp(i*t))^2+1))*(2*i*exp(i*t)), t, 2*pi*k/128), k=0..127)*2*pi/128, 12)")
        probe("evalf sum complex circle2", "evalf(sum(subst((1/((2*exp(i*t))^2+1))*(2*i*exp(i*t)), t, (k+0.5)*2*pi/128), k=0..127)*2*pi/128, 12)")
        probe("evalf sum complex 1/z", "evalf(sum(subst((1/exp(i*t))*(i*exp(i*t)), t, k*2*pi/64), k=0..63)*2*pi/64, 12)")
    }

    @Test
    fun poleDetectionProbe() {
        probe("solve z^2+1=0", "solve(z^2+1=0, z)")
        probe("solve z^2+1", "solve(z^2+1, z)")
        probe("solve z^5=0", "solve(z^5=0, z)")
        probe("solve z^2+2z+5=0", "solve(z^2+2*z+5=0, z)")
        probe("solve z^4+1=0", "solve(z^4+1=0, z)")
        probe("solve (z-1)^2(z+2)=0", "solve((z-1)^2*(z+2)=0, z)")
        probe("solve z^3-1=0", "solve(z^3-1=0, z)")
        probe("cZeros z^2+1", "cZeros(z^2+1, z)")
        probe("zeros z^2+1", "zeros(z^2+1, z)")
        probe("proots list", "proots([1, 0, 1])")
        probe("proots z^2+1", "proots(z^2+1)")
        probe("denom 1/(z^2+1)", "denom(1/(z^2+1))")
        probe("denom exp(z)/z^5", "denom(exp(z)/z^5)")
        probe("denom sin(z)/z", "denom(sin(z)/z)")
        probe("numer (z^2-1)/(z^2+1)", "numer((z^2-1)/(z^2+1))")
        probe("factor z^2+1", "factor(z^2+1)")
        probe("factor z^2+1 over i", "factor(z^2+1, i)")
        probe("factor z^5", "factor(z^5)")
    }

    @Test
    fun classificationAndFormatProbe() {
        probe("limit (z-i)/(z^2+1) at i", "limit((z-i)/(z^2+1), z, i)")
        probe("limit (z-1)^2*(1/(z-1)^2)", "limit((z-1)^2*(1/(z-1)^2), z, 1)")
        probe("limit sin(z)/z at 0", "limit(sin(z)/z, z, 0)")
        probe("limit exp(1/z) at 0", "limit(exp(1/z), z, 0)")
        probe("limit z^2/(z^2+1) at i", "limit(z^2/(z^2+1), z, i)")
        probe("evalbool abs", "abs(1+i)<2")
        probe("evalb abs", "evalb(abs(1+i)<2)")
        probe("evalf abs", "evalf(abs(1+i), 12)")
        probe("evalf pi*i/2", "evalf(pi*i/2, 12)")
        probe("evalf 2pii*(-i/2)", "evalf(2*pi*i*(-i/2), 12)")
        probe("evalf 2pii*(1/24)", "evalf(2*pi*i*(1/24), 12)")
        probe("re float", "evalf(re(1+i), 12)")
        probe("complex number literal", "evalf(1+2*i, 12)")
        probe("re of sum", "re(1+2*i)")
        probe("im of sum", "im(1+2*i)")
        probe("conj", "conj(1+2*i)")
        probe("abs of complex", "abs(1+2*i)")
        probe("arg", "arg(1+i)")
        probe("simplify residue expr", "simplify(residue(1/(z^2+1), z, i))")
        probe("latex residue", "latex(residue(1/(z^2+1), z, i))")
        probe("approxDigits evalf pi", "evalf(pi, 10)")
    }
}
