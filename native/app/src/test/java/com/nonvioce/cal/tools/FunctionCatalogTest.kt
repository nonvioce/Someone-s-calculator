package com.nonvioce.cal.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 批次 5：函数面板全量目录一致性。
 *
 * Dart 侧 golden `functions` 段由 `parity/lib/function_catalog.dart` 从
 * `lib/symja_functions.dart` 现场生成；Android 侧读取 `assets/functions.json`
 * （由 `parity/bin/generate_functions.dart` 从同一 Dart 源码生成）。
 * 这里断言：数量、名称集合（全等）、中文说明、分组数与分组内容全部一致。
 */
class FunctionCatalogTest {

    private lateinit var dart: JSONObject
    private lateinit var catalog: FunctionCatalog
    private lateinit var assetJson: JSONObject

    @Before
    fun load() {
        val goldenPath = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val goldenFile = File(goldenPath)
        assertTrue("golden 文件不存在：$goldenPath", goldenFile.isFile)
        dart = JSONObject(goldenFile.readText(Charsets.UTF_8))
            .getJSONObject("functions")

        val asset = listOf(
            File("src/main/assets/functions.json"),
            File("app/src/main/assets/functions.json"),
            File("native/app/src/main/assets/functions.json"),
        ).firstOrNull { it.isFile }
            ?: error("找不到 assets/functions.json：${File(".").absolutePath}")
        val text = asset.readText(Charsets.UTF_8)
        assetJson = JSONObject(text)
        catalog = FunctionCatalog.parse(text)
    }

    @Test
    fun countsMatchDart() {
        val counts = dart.getJSONObject("counts")
        assertEquals(counts.getInt("functions"), catalog.functions.size)
        assertEquals(counts.getInt("constants"), catalog.constants.size)
        assertEquals(counts.getInt("groups"), catalog.groups.size)
        assertEquals(218, catalog.functions.size)
        assertEquals(8, catalog.constants.size)
        assertEquals(18, catalog.groups.size)

        val assetCounts = assetJson.getJSONObject("counts")
        assertEquals(counts.getInt("functions"), assetCounts.getInt("functions"))
        assertEquals(counts.getInt("constants"), assetCounts.getInt("constants"))
        assertEquals(counts.getInt("groups"), assetCounts.getInt("groups"))
    }

    @Test
    fun namesAndHelpSetsAreExactlyEqual() {
        val dartFns = dart.getJSONArray("functions")
        val dartNames = mutableListOf<String>()
        for (i in 0 until dartFns.length()) {
            val o = dartFns.getJSONObject(i)
            val name = o.getString("name")
            dartNames.add(name)
            val actual = catalog.entry(name)
            assertNotNull("Kotlin 目录缺少函数：$name", actual)
            assertEquals("$name 说明不一致", o.getString("help"), actual!!.help)
            assertEquals("$name 分组不一致", o.getString("group"), actual.group)
        }
        assertEquals(
            "函数名称集合必须完全一致",
            dartNames.toSet(),
            catalog.functions.map { it.name }.toSet(),
        )
        assertEquals("函数顺序也应与 Dart 源码一致", dartNames, catalog.functions.map { it.name })
        assertEquals(
            "函数条目不重复",
            catalog.functions.size,
            catalog.functions.map { it.name }.toSet().size,
        )
    }

    @Test
    fun constantsMatchDart() {
        val dartConsts = dart.getJSONArray("constants")
        assertEquals(dartConsts.length(), catalog.constants.size)
        val dartNames = mutableListOf<String>()
        for (i in 0 until dartConsts.length()) {
            val o = dartConsts.getJSONObject(i)
            dartNames.add(o.getString("name"))
            val actual = catalog.entry(o.getString("name"))
            assertNotNull("Kotlin 目录缺少常量：${o.getString("name")}", actual)
            assertEquals(o.getString("help"), actual!!.help)
        }
        assertEquals(dartNames, catalog.constants.map { it.name })
    }

    @Test
    fun groupsMatchDart() {
        val dartGroups = dart.getJSONArray("groups")
        assertEquals(dartGroups.length(), catalog.groups.size)
        val covered = mutableSetOf<String>()
        for (i in 0 until dartGroups.length()) {
            val g = dartGroups.getJSONObject(i)
            val actual = catalog.groups[i]
            assertEquals("group[$i].id", g.getString("id"), actual.id)
            assertEquals("group[$i].title", g.getString("title"), actual.title)
            val names = g.getJSONArray("names").let { a ->
                List(a.length()) { a.getString(it) }
            }
            assertEquals("group[$i].names", names, actual.names)
            for (n in actual.names) {
                assertTrue("分组内函数重复：$n", covered.add(n))
                assertNotNull("分组里有未知函数：$n", catalog.entry(n))
            }
        }
        assertEquals("分组必须覆盖全部函数", 218, covered.size)
        val dartConstantGroup = dart.getJSONObject("constantGroup")
        assertEquals(dartConstantGroup.getString("id"), catalog.constantGroup.id)
        assertEquals(dartConstantGroup.getString("title"), catalog.constantGroup.title)
        assertEquals(
            dartConstantGroup.getJSONArray("names").let { a ->
                List(a.length()) { a.getString(it) }
            },
            catalog.constantGroup.names,
        )
    }

    @Test
    fun searchMatchesNameAndChineseHelp() {
        assertTrue(catalog.search("sin").map { it.name }.contains("Sin"))
        assertTrue(catalog.search("sin").map { it.name }.contains("ArcSin"))
        assertTrue(catalog.search("方差").map { it.name }.contains("Variance"))
        assertTrue(catalog.search("SIN").map { it.name }.contains("Sin"))
        assertTrue(catalog.search("zzz").isEmpty())
        assertEquals(218, catalog.search("").size)

        val grouped = catalog.groupedSearch("sin")
        assertTrue(grouped.isNotEmpty())
        assertTrue(grouped.any { (g, entries) ->
            g.id == "trig" && entries.any { it.name == "Sin" }
        })
        // 空组不出现；每组内条目都属于该组。
        for ((group, entries) in grouped) {
            assertTrue(group.id != "constants")
            assertTrue(entries.isNotEmpty())
            assertTrue(entries.all { it.group == group.id })
        }
    }
}
