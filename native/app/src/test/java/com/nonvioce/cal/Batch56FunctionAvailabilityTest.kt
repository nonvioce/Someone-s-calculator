package com.nonvioce.cal

import com.nonvioce.cal.tools.FunctionAvailability
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 56：218 个函数在 SymEngine 引擎下的可用性盘点（盘点而非门槛）。
 *
 * 对 `assets/functions.json` 的每个函数取 `function_signatures.json` 的示例表达式
 * （缺签名的 8 个函数用 `Name[1]`），经 `SymjaEngine.evaluateSync` 求值一次：
 *  · 结果非 `Error:`/「暂不支持」/`ERROR:`、非 `Hold(...)`、且不是原样未求值返回 → 可算；
 *  · 其余 → 不支持。
 * 只断言总数 = 218，不要求 0 失败；输出带 `SYMENGINE_PROBE` 前缀便于 CI 探针分支采集。
 */
class Batch56FunctionAvailabilityTest {

    private fun assetFile(name: String): File =
        listOf(
            File("src/main/assets/$name"),
            File("app/src/main/assets/$name"),
            File("native/app/src/main/assets/$name"),
        ).firstOrNull { it.isFile }
            ?: error("找不到 assets/$name：${File(".").absolutePath}")

    /** 判断一次求值是否算「不支持」。 */
    private fun isUnsupported(name: String, input: String, result: String): Boolean {
        val trimmed = result.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.startsWith("Error:") || trimmed.contains("暂不支持") || trimmed.contains("ERROR:")) {
            return true
        }
        if (trimmed.contains("Hold(") || trimmed.startsWith("Hold[")) return true
        if (trimmed == input.trim()) return true
        // 未求值原样返回：结果里仍带着同名函数调用（如 ztrans(...) / fouriertransform(...)）。
        val head = Regex(
            "(?i)(?<![A-Za-z0-9_])${Regex.escape(name)}\\s*[\\[(]",
        )
        if (head.containsMatchIn(trimmed)) return true
        return false
    }

    @Test
    fun auditAll218Functions() {
        val catalogJson = JSONObject(assetFile("functions.json").readText(Charsets.UTF_8))
        val functions = catalogJson.getJSONArray("functions")
        val names = List(functions.length()) { functions.getJSONObject(it).getString("name") }
        val signatures = JSONObject(assetFile("function_signatures.json").readText(Charsets.UTF_8))

        val unsupported = mutableListOf<String>()
        val details = mutableListOf<String>()
        val supported = mutableListOf<String>()
        for (name in names) {
            val sig = signatures.optJSONObject(name)
            val example = sig?.optString("example")?.takeIf { it.isNotBlank() } ?: "$name[1]"
            val result = SymjaEngine.evaluateSync(example, timeoutMs = 3_000)
            val bad = isUnsupported(name, example, result)
            if (bad) {
                unsupported.add(name)
                details.add("$name :: $example => ${result.replace('\n', ' ').take(120)}")
            } else {
                supported.add(name)
            }
        }

        println("SYMENGINE_PROBE BATCH56 total=${names.size} supported=${supported.size} unsupported=${unsupported.size}")
        println("SYMENGINE_PROBE BATCH56_UNSUPPORTED " + unsupported.joinToString(","))
        for (line in details) println("SYMENGINE_PROBE BATCH56_FAIL $line")

        assertEquals("函数目录总数应为 218", 218, names.size)
        assertEquals("可算 + 不支持 应覆盖全部函数", names.size, supported.size + unsupported.size)
        assertTrue("函数名不重复", names.toSet().size == names.size)
        // 面板/控制台标注用的静态清单必须与本次实测一致。
        assertEquals("FunctionAvailability 清单应与实测一致", unsupported.toSet(), FunctionAvailability.unsupported)
    }
}
