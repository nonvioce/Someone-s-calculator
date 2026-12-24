package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacCore
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * 批次 76：函数面板 123 个函数 + 4 个常量逐一实测（host Giac 探针）。
 *
 * 每个函数按 function_signatures.json 里的真实样例调用，走用户实际求值链
 * （GiacCore.evaluateExact → GiacNative.nativeEval）；输出带 FUNC_AUDIT 前缀供 CI 采集。
 * 判定：不报 ERROR、不原样返回未求值的函数名。
 */
class FunctionAuditTest {
    companion object {
        private val results = mutableListOf<String>()

        @JvmStatic
        @BeforeClass
        fun loadNative() {
            val os = System.getProperty("os.name").lowercase()
            val arch = System.getProperty("os.arch").lowercase()
            assumeTrue(
                "FunctionAuditTest 只在 linux x86_64 host Giac 上跑：$os/$arch",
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
            println("FUNC_AUDIT loaded=${lib.absolutePath}")
        }

        private fun asset(relative: String): File = listOf(
            File("src/main/assets/$relative"),
            File("app/src/main/assets/$relative"),
            File("native/app/src/main/assets/$relative"),
        ).firstOrNull { it.isFile } ?: error("找不到 assets/$relative：${File(".").absolutePath}")
    }

    private fun eval(expr: String): String = try {
        GiacCore.evaluateExact(expr)
    } catch (t: Throwable) {
        "ERROR: ${t.javaClass.simpleName}: ${t.message}"
    }

    private fun record(label: String, expr: String, out: String) {
        val line = "FUNC_AUDIT|$label|$expr|${out.replace('\n', ' ')}"
        results.add(line)
        println(line)
    }

    @Test
    fun auditAllFunctionsAndConstants() {
        val names = JSONObject(asset("functions.json").readText()).getJSONArray("functions")
        val sigs = JSONObject(asset("function_signatures.json").readText())
        val failures = mutableListOf<String>()
        for (i in 0 until names.length()) {
            val name = names.getJSONObject(i).getString("name")
            val example = sigs.optJSONObject(name)?.optString("example").orEmpty()
            if (example.isEmpty()) {
                record("$name (no example)", "", "MISSING_EXAMPLE")
                failures.add("$name 无样例")
                continue
            }
            GiacCore.clearAll()
            val out = eval(example)
            record(name, example, out)
            val bad = out.startsWith("ERROR") ||
                Regex("(?<![A-Za-z0-9_])" + Regex.escape(name) + "\\s*\\(").containsMatchIn(out)
            if (bad) failures.add("$name：$example -> $out")
        }
        println("FUNC_AUDIT SUMMARY functions=${names.length()} failures=${failures.size}")
        for (f in failures) println("FUNC_AUDIT FAIL $f")
        assertTrue("函数实测失败：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun auditConstants() {
        val consts = listOf("pi", "e", "i", "infinity")
        val failures = mutableListOf<String>()
        for (name in consts) {
            GiacCore.clearAll()
            val out = eval(name)
            record("const:$name", name, out)
            if (out.startsWith("ERROR") || out == name) failures.add("常量 $name -> $out")
        }
        assertTrue("常量实测失败：$failures", failures.isEmpty())
    }

    @Test
    fun probePurgeAndPerm() {
        GiacCore.clearAll()
        val lines = mutableListOf<String>()
        fun p(expr: String): String {
            val out = eval(expr)
            val line = "FUNC_AUDIT|probe|$expr|${out.replace('\n', ' ')}"
            lines.add(line)
            println(line)
            return out
        }
        p("a := 5")
        p("b := 7")
        p("a+b")
        p("purge(a)")
        p("a")
        p("b")
        p("purge(a, b)")
        p("b")
        p("perm(5,2)")
        p("perm(5,0)")
        p("perm(0,0)")
        p("factorial(5)")
        p("purge(a,b)")
        p("purge(x)")
        // 键面函数键实测
        p("sin(pi/2)")
        p("cos(0)")
        p("tan(pi/4)")
        p("log(9)")
        p("log10(100)")
        p("asin(1)")
        p("acos(0)")
        p("atan(1)")
        p("solve(x^2-1=0, x)")
        p("diff(x^3, x)")
        p("integrate(x^2, x)")
        p("sum(n, n, 1, 10)")
        p("product(n, n, 1, 5)")
        p("limit(sin(x)/x, x, 0)")
        p("sqrt(50)")
        p("surd(8, 3)")
        p("binomial(5, 2)")
        p("i^2")
        p("pi")
        p("e")
        p("infinity")
        println("FUNC_AUDIT PROBE_LINES=${lines.size}")
    }

    @Test
    fun probeVariants() {
        val cases = listOf(
            "rsolve(u(n+1)=u(n)+1,u(n),u)",
            "rsolve(u(n+1)=u(n)+1,u(n))",
            "rsolve(u(n+1)-u(n)=1,u(n))",
            "rsolve(u(n+1)=u(n)+1,u,u(0)=0)",
            "rsolve(u(n+1)=u(n)+1,u(n),u(0)=0)",
            "rsolve(u(n+1)=u(n)+1,u(n),u,1)",
            "prepend([1,2],0)",
            "prepend(0,[1,2])",
            "insert([1,2],0)",
            "insert([1,2],0,0)",
            "concat([0],[1,2])",
            "intersect([1,2,3],[2,3,4])",
            "intersection([1,2,3],[2,3,4])",
            "setinter([1,2,3],[2,3,4])",
            "inter(set[1,2,3],set[2,3,4])",
            "common([1,2,3],[2,3,4])",
            "union([1,2,3],[2,3,4])",
            "iquorem(17,5)",
            "iquorem(x^2+1,x-1)",
            "quorem(x^2+1,x-1)",
            "quo(x^2+1,x-1)",
            "rem(x^2+1,x-1)",
            "evalf(exp(1), 10)",
            "evalf(erf(1), 10)",
            "evalf(BesselI(0,1), 10)",
            "evalf(BesselK(0,1), 10)",
            "evalf(surd(8,3), 10)",
            "evalf(sqrt(50), 10)",
            "exp(0)",
            "erf(0)",
            "BesselI(1,0)",
            "BesselK(1,0)",
        )
        for (expr in cases) {
            GiacCore.clearAll()
            println("FUNC_AUDIT|variant|$expr|${eval(expr).replace('\n', ' ')}")
        }
    }

    @Test
    fun probeVariants2() {
        val cases = listOf(
            "BesselI(0,1.0)",
            "besseli(0,1)",
            "besselI(0,1)",
            "BesselI(1,1)",
            "evalf(BesselI(1,1), 10)",
            "BesselK(1,1)",
            "evalf(BesselK(1,1), 10)",
            "evalf(BesselJ(0,1), 10)",
            "evalf(BesselY(0,1), 10)",
            "inter({1,2,3},{2,3,4})",
            "intersect({1,2,3},{2,3,4})",
            "setdiff([1,2,3],[2])",
            "member(2,[1,2,3])",
            "contains(2,[1,2,3])",
            "subset([1,2],[1,2,3])",
            "remove(2,[1,2,3])",
            "unique([1,2,2,3])",
            "select(x->x>1,[1,2,3])",
            "quorem(x^2+1,x-1)",
            "iquorem(17,5)"
        )
        for (expr in cases) {
            GiacCore.clearAll()
            println("FUNC_AUDIT|variant2|$expr|${eval(expr).replace('\n', ' ')}")
        }
    }

    @Test
    fun probeVariants3() {
        val cases = listOf(
            "Psi(1)",
            "evalf(Psi(1), 10)",
            "polylog(2,1)",
            "evalf(polylog(2,1), 10)",
            "LambertW(1)",
            "evalf(LambertW(1), 10)",
            "Ei(1)",
            "evalf(Ei(1), 10)",
            "Si(1)",
            "evalf(Si(1), 10)",
            "dilog(1/2)",
            "evalf(dilog(1/2), 10)",
            "inter(list[1,2,3],list[2,3,4])",
            "select(x->x>1,[1,2,3])",
            "remove(2,[1,2,3])",
            "member(2,[1,2,3])"
        )
        for (expr in cases) {
            GiacCore.clearAll()
            println("FUNC_AUDIT|variant3|$expr|${eval(expr).replace('\n', ' ')}")
        }
    }
}
