package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 9c：工具导航页目录与 Flutter `lib/plugins.dart` 的 `kTools` 逐项对齐（17 项）。
 */
class ToolCatalogTest {

    @Test
    fun catalogHasSeventeenUniqueEntriesWithDrawableIcons() {
        val entries = ToolCatalog.entries
        assertEquals("工具数量应与 Dart kTools 一致", 17, entries.size)
        assertEquals("工具索引应连续 0..16", (0..16).toList(), entries.map { it.index })
        assertEquals("工具名称不能重复", entries.size, entries.map { it.name }.toSet().size)
        val res = resDir()
        for (entry in entries) {
            val icon = File(res, "drawable/ic_tool_${entry.iconKey}.xml")
            assertTrue("缺少工具图标 ${icon.path}", icon.isFile)
            assertTrue("工具 ${entry.name} 缺少搜索关键词", entry.keywords.isNotEmpty())
        }
    }

    @Test
    fun catalogMatchesDartKToolsNamesAndKeywords() {
        val dart = findDartPlugins()
        val text = dart.readText(Charsets.UTF_8)
        val section = text.substringAfter("final List<ToolPlugin> kTools = [")
        val blocks = section.split("ToolPlugin(").drop(1)
            .map { it.substringBefore("\n  ),") }
        val names = blocks.mapNotNull { Regex("name:\\s*'([^']+)'").find(it)?.groupValues?.get(1) }
        val keywords = blocks.map { block ->
            val raw = Regex("keywords:\\s*\\[([^\\]]*)\\]").find(block)?.groupValues?.get(1).orEmpty()
            Regex("'([^']+)'").findAll(raw).map { it.groupValues[1] }.toList()
        }
        assertEquals("应从 Dart kTools 解析出 17 项", 17, names.size)
        assertEquals("ToolCatalog 名称/顺序必须与 Dart kTools 完全一致", names, ToolCatalog.entries.map { it.name })
        assertEquals("ToolCatalog 关键词必须与 Dart kTools 完全一致", keywords, ToolCatalog.entries.map { it.keywords })
        // Activity 侧表单清单也必须有同名工具，否则导航页点卡片找不到对应表单。
        val activity = source("java/com/nonvioce/cal/ToolsActivity.kt").readText(Charsets.UTF_8)
        for (name in names) {
            assertTrue("ToolsActivity 缺少工具表单：$name", activity.contains("\"$name\""))
        }
    }

    @Test
    fun searchMatchesNameAndPinyinInitialsCaseInsensitively() {
        assertEquals(17, ToolCatalog.search("").size)
        assertEquals(17, ToolCatalog.search("   ").size)
        assertEquals(listOf("错位相减法"), ToolCatalog.search("cwxj").map { it.name })
        assertEquals(listOf("二项分布"), ToolCatalog.search("BINOMIAL").map { it.name })
        assertEquals(listOf("二项分布", "超几何分布"), ToolCatalog.search("概率").map { it.name })
        assertEquals(listOf("参数方程绘图"), ToolCatalog.search("csfc").map { it.name })
        assertTrue(ToolCatalog.search("不存在的工具").isEmpty())
        assertEquals("三点法向量", ToolCatalog.byName("三点法向量")?.name)
    }

    private fun findDartPlugins(): File {
        val candidates = listOf(
            File("../../lib/plugins.dart"),
            File("../lib/plugins.dart"),
            File("lib/plugins.dart"),
            File("../../../lib/plugins.dart"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("找不到 lib/plugins.dart（cwd=${File(".").absolutePath}）")
    }

    private fun resDir(): File = listOf(
        "src/main/res",
        "app/src/main/res",
        "native/app/src/main/res",
    ).map(::File).firstOrNull { it.isDirectory }
        ?: error("找不到 res 目录：${File(".").absolutePath}")

    private fun source(relative: String): File = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")
}
