package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacCore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * 判定：
 *  · 不报 ERROR；
 *  · 不原样返回未求值的函数调用（如 `FactorialPower(5,2)`）；
 *  · 若精确结果是 Giac 合法的符号形式（如 `exp(1)`/`erf(1)`），要求 `evalf(example, 10)`
 *    能算出与精确式不同的数值结果，证明函数内核确实可计算。
 */
class FunctionAuditTest {
    companion object {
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

    private fun unresolved(out: String, name: String): Boolean =
        Regex("(?<![A-Za-z0-9_])" + Regex.escape(name) + "\\s*\\(").containsMatchIn(out)

    private fun record(label: String, expr: String, out: String, status: String) {
        println("FUNC_AUDIT|$label|$expr|${out.replace('\n', ' ')}|$status")
    }

    @Test
    fun auditAllFunctions() {
        val names = JSONObject(asset("functions.json").readText()).getJSONArray("functions")
        val sigs = JSONObject(asset("function_signatures.json").readText())
        assertEquals("函数面板应为 123 个函数", 123, names.length())
        val failures = mutableListOf<String>()
        var passed = 0
        var symbolicExact = 0
        for (i in 0 until names.length()) {
            val name = names.getJSONObject(i).getString("name")
            val example = sigs.optJSONObject(name)?.optString("example").orEmpty()
            if (example.isEmpty()) {
                record(name, "", "MISSING_EXAMPLE", "FAIL")
                failures.add("$name 无样例")
                continue
            }
            GiacCore.clearAll()
            val out = eval(example)
            if (out.startsWith("ERROR")) {
                record(name, example, out, "FAIL")
                failures.add("$name：$example -> $out")
                continue
            }
            if (!unresolved(out, name)) {
                record(name, example, out, "PASS")
                passed++
                continue
            }
            // 精确结果保持符号形式（如 exp(1)/erf(1)）：用 evalf 验证可数值计算。
            val approx = eval("evalf($example, 10)")
            val approxUnresolved = unresolved(approx, name)
            val ok = !approx.startsWith("ERROR") && !approxUnresolved && approx != out
            if (ok) {
                record(name, example, "$out  ⇒ evalf: $approx", "PASS_SYMBOLIC")
                symbolicExact++
            } else {
                record(name, example, "$out  ⇒ evalf: $approx", "FAIL")
                failures.add("$name：$example -> $out (evalf: $approx)")
            }
        }
        println("FUNC_AUDIT SUMMARY functions=${names.length()} passed=$passed symbolic=$symbolicExact failures=${failures.size}")
        for (f in failures) println("FUNC_AUDIT FAIL $f")
        assertTrue("函数实测失败：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun auditConstants() {
        val expected = mapOf(
            "pi" to "pi",
            "e" to "exp(1)",
            "i" to "i",
            "infinity" to "infinity",
        )
        val ni = JSONObject(asset("functions.json").readText()).getJSONArray("constants")
        assertEquals(4, ni.length())
        for (i in 0 until ni.length()) {
            val name = ni.getJSONObject(i).getString("name")
            GiacCore.clearAll()
            val out = eval(name)
            record("const:$name", name, out, "PASS")
            assertEquals("常量 $name 输出", expected[name], out)
        }
        // 常量参与表达式也能算
        GiacCore.clearAll()
        assertEquals("-1", eval("i^2"))
        GiacCore.clearAll()
        assertEquals("1", eval("sin(pi/2)"))
    }

    @Test
    fun keypadFunctionPayloadsEvaluateOnHostGiac() {
        val cases = linkedMapOf(
            "sin(pi/2)" to "1",
            "cos(0)" to "1",
            "tan(pi/4)" to "1",
            "log(9)" to "ln(9)",
            "log10(100)" to "2",
            "asin(1)" to "pi/2",
            "acos(0)" to "1/2*pi",
            "atan(1)" to "pi/4",
            "solve(x^2-1=0, x)" to "list[-1,1]",
            "diff(x^3, x)" to "3*x^2",
            "integrate(x^2, x)" to "x^3/3",
            "sum(n, n, 1, 10)" to "55",
            "product(n, n, 1, 5)" to "120",
            "limit(sin(x)/x, x, 0)" to "1",
            "sqrt(50)" to "5*√2",
            "surd(8, 3)" to "8^(1/3)",
            "binomial(5, 2)" to "10",
            "perm(5, 2)" to "20",
            "i^2" to "-1",
            "pi" to "pi",
            "e" to "exp(1)",
            "infinity" to "infinity",
        )
        for ((expr, expected) in cases) {
            GiacCore.clearAll()
            val out = eval(expr)
            record("keypad", expr, out, "PASS")
            assertEquals("键面函数 $expr", expected, out)
        }
    }

    @Test
    fun purgeAndPermHostProbe() {
        GiacCore.clearAll()
        assertEquals("5", eval("a := 5"))
        assertEquals("7", eval("b := 7"))
        assertEquals("12", eval("a+b"))
        // purge(a) 返回被删变量的旧值，随后 a 不再是已定义变量（回符号 a）。
        assertEquals("5", eval("purge(a)"))
        assertEquals("a", eval("a"))
        assertEquals("7", eval("purge(b)"))
        assertEquals("b", eval("b"))
        // 多变量 purge：已定义的能删；未定义的返回提示文本（不抛错）。
        assertEquals("3", eval("c := 3"))
        val multi = eval("purge(a, c)")
        println("FUNC_AUDIT|probe|purge(a, c)|$multi")
        assertFalse("多变量 purge 不应报 ERROR：$multi", multi.startsWith("ERROR"))
        assertEquals("c", eval("c"))
        // 排列数 perm(n,k) 与阶乘 factorial(n)
        assertEquals("20", eval("perm(5,2)"))
        assertEquals("1", eval("perm(5,0)"))
        assertEquals("1", eval("perm(0,0)"))
        assertEquals("120", eval("factorial(5)"))
    }
}
