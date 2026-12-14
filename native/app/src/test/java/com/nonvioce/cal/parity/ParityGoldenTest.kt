package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 与 Dart 版本的**可执行一致性证据**。
 *
 * golden JSON 由 `parity/bin/generate_golden.dart` 从 lib 目录的 Dart 源码（唯一实现源）生成，
 * 本测试只读同一份文件，逐条断言 Kotlin 实现的结果一致。CI 的顺序是：
 *   1) dart run bin/generate_golden.dart
 *   2) gradle :app:testDebugUnitTest（通过 -Dparity.golden 指向该文件）
 */
class ParityGoldenTest {

    private lateinit var golden: JSONObject

    @Before
    fun loadGolden() {
        val path = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val file = File(path)
        assertTrue(
            "golden 文件不存在：$path（先在 parity/ 下执行 dart run bin/generate_golden.dart）",
            file.isFile,
        )
        golden = JSONObject(file.readText(Charsets.UTF_8))
    }

    @Test
    fun goldenIsVersioned() {
        assertEquals(1, golden.getInt("version"))
        assertTrue(golden.getJSONArray("parse").length() >= 30)
        assertTrue(golden.getJSONArray("solutions").length() >= 15)
    }

    @Test
    fun parseRoundTripMatchesDart() {
        val cases = golden.getJSONArray("parse")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val input = case.getString("input")
            if (case.getBoolean("ok")) {
                val tree = SymjaParser.parse(input)
                assertEquals(
                    "symja 不一致：$input",
                    case.getString("symja"),
                    SymjaSerializer.symjaOf(tree),
                )
                assertEquals(
                    "树结构不一致：$input",
                    case.getJSONArray("kinds").toStringList(),
                    kindsOf(tree),
                )
            } else {
                val expectedPosition = case.getInt("position")
                val failure = runCatching { SymjaParser.parse(input) }.exceptionOrNull()
                assertTrue("应当解析失败：$input", failure is ExprParseException)
                assertEquals(
                    "错误位置不一致：$input",
                    expectedPosition,
                    (failure as ExprParseException).position,
                )
            }
        }
    }

    @Test
    fun solutionRulesMatchDart() {
        val cases = golden.getJSONArray("solutions")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val input = case.getString("input")
            val groups = parseSolutionRules(input)

            if (case.isNull("parsed")) {
                assertNull("应当拒绝：$input", groups)
                continue
            }

            val expected = case.getJSONArray("parsed")
            requireNotNull(groups) { "应当识别：$input" }
            assertEquals("解组数不一致：$input", expected.length(), groups.size)
            for (g in 0 until expected.length()) {
                val eg = expected.getJSONObject(g)
                assertEquals("组序号不一致：$input", eg.getInt("index"), groups[g].index)
                val assigns = eg.getJSONArray("assigns")
                assertEquals("赋值数量不一致：$input", assigns.length(), groups[g].assigns.size)
                for (a in 0 until assigns.length()) {
                    val pair = assigns.getJSONArray(a)
                    assertEquals("变量不一致：$input", pair.getString(0), groups[g].assigns[a].first)
                    assertEquals("值不一致：$input", pair.getString(1), groups[g].assigns[a].second)
                }
            }

            val plain = case.getJSONArray("plain")
            val tex = case.getJSONArray("tex")
            for (g in 0 until expected.length()) {
                assertEquals(
                    "纯文本行不一致：$input #$g",
                    plain.getString(g),
                    solutionPlainLine(groups, g),
                )
                if (tex.isNull(g)) {
                    assertNull("TeX 应生成失败：$input #$g", solutionLineTex(groups, g))
                } else {
                    assertEquals(
                        "TeX 不一致：$input #$g",
                        tex.getString(g),
                        solutionLineTex(groups, g),
                    )
                }
            }
        }
    }

    @Test
    fun valueToTexMatchesDart() {
        val cases = golden.getJSONArray("valueTex")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val input = case.getString("input")
            if (case.isNull("tex")) {
                assertNull("应拒绝：$input", symjaValueToTex(input))
            } else {
                assertEquals("TeX 不一致：$input", case.getString("tex"), symjaValueToTex(input))
            }
        }
    }

    // ------------------------------------------------------------------ 结构快照

    private fun kindsOf(seq: Seq): List<String> {
        val out = mutableListOf<String>()

        fun walk(s: Seq) {
            out.add("Seq")
            for (node in s.children) {
                out.add(kindOf(node))
                for (slot in slotsOf(node)) walk(slot)
            }
        }

        walk(seq)
        return out
    }

    private fun kindOf(node: Node): String = when (node) {
        is Lit -> "Lit"
        is Func -> "Func"
        is Frac -> "Frac"
        is Pow -> "Pow"
        is Group -> "Group"
        is Brace -> "Brace"
        is BigOp -> "BigOp"
        is Postfix -> "Postfix"
    }

    private fun slotsOf(node: Node): List<Seq> = when (node) {
        is Func -> node.args
        is Frac -> listOf(node.num, node.den)
        is Pow -> listOf(node.base, node.exp)
        is Group -> listOf(node.inner)
        is Brace -> listOf(node.inner)
        is BigOp -> listOf(node.body, node.variable, node.lower, node.upper)
        is Postfix -> listOf(node.operand)
        is Lit -> emptyList()
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }
}
