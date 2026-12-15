package com.nonvioce.cal.tools

import android.content.Context
import org.json.JSONObject

/**
 * 函数面板目录（批次 5 全量）。
 *
 * 数据来自 Dart 源码 `lib/symja_functions.dart`，由
 * `parity/bin/generate_functions.dart` / `generate_golden.dart` 生成同一份 JSON：
 *  · 名字：218 个函数 + 8 个常量；
 *  · 说明：每个名字一句中文；
 *  · 分组：18 个函数分组 + 1 个常量组。
 *
 * Android 运行时读 `assets/functions.json`；JVM 单测 `FunctionCatalogTest`
 * 直接读同一份文件，并与 Dart 现场生成的 golden `functions` 段做数量、
 * 名称集合、分组与说明的逐项全等断言。
 */
data class FunctionEntry(
    val name: String,
    val help: String,
    val group: String,
)

data class FunctionGroup(
    val id: String,
    val title: String,
    val names: List<String>,
)

class FunctionCatalog(
    val functions: List<FunctionEntry>,
    val constants: List<FunctionEntry>,
    val groups: List<FunctionGroup>,
    val constantGroup: FunctionGroup,
) {
    private val byName: Map<String, FunctionEntry> =
        functions.associateBy { it.name } + constants.associateBy { it.name }

    fun entry(name: String): FunctionEntry? = byName[name]

    /** 与 Dart `_FunctionPalette._matches` 同口径：名字大小写不敏感包含，或中文说明包含。 */
    fun search(query: String): List<FunctionEntry> {
        val q = query.trim()
        if (q.isEmpty()) return functions
        return functions.filter {
            it.name.contains(q, ignoreCase = true) || it.help.contains(q)
        }
    }

    /** 搜索结果按分组归拢，组序与 Dart 侧分组表一致；空组不返回。 */
    fun groupedSearch(query: String): List<Pair<FunctionGroup, List<FunctionEntry>>> {
        val hits = search(query)
        if (hits.isEmpty()) return emptyList()
        val byGroup = hits.groupBy { it.group }
        return groups.mapNotNull { group ->
            val entries = byGroup[group.id].orEmpty()
            if (entries.isEmpty()) null else group to entries
        }
    }

    companion object {
        @Volatile
        private var cached: FunctionCatalog? = null

        fun parse(json: String): FunctionCatalog {
            val root = JSONObject(json)
            fun entry(obj: JSONObject, withGroup: Boolean): FunctionEntry =
                FunctionEntry(
                    name = obj.getString("name"),
                    help = obj.getString("help"),
                    group = if (withGroup) obj.getString("group") else "constants",
                )

            val functions = root.getJSONArray("functions")
            val constants = root.getJSONArray("constants")
            val groups = root.getJSONArray("groups")
            val constantGroupObj = root.getJSONObject("constantGroup")

            fun group(obj: JSONObject): FunctionGroup {
                val names = obj.getJSONArray("names")
                return FunctionGroup(
                    id = obj.getString("id"),
                    title = obj.getString("title"),
                    names = List(names.length()) { names.getString(it) },
                )
            }

            return FunctionCatalog(
                functions = List(functions.length()) {
                    entry(functions.getJSONObject(it), withGroup = true)
                },
                constants = List(constants.length()) {
                    entry(constants.getJSONObject(it), withGroup = false)
                },
                groups = List(groups.length()) { group(groups.getJSONObject(it)) },
                constantGroup = group(constantGroupObj),
            )
        }

        fun fromAssets(context: Context): FunctionCatalog {
            cached?.let { return it }
            return synchronized(this) {
                cached ?: run {
                    val json = context.assets.open("functions.json")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    parse(json).also { cached = it }
                }
            }
        }
    }
}
