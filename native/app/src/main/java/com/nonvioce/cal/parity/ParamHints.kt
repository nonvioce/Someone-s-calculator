package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject

/**
 * 批次 47/49：静态函数签名资产（`assets/function_signatures.json`）的纯 Kotlin 模型。
 *
 * 批次 49 起不再显示常驻文字提示，签名只用来算模板的空槽个数：
 *  · 计算器：[functionTemplatePrefill] 给 [ExprDoc.makeFunction] 生成 n 个空槽；
 *  · 控制台：[consoleFunctionTemplate] 生成 Giac 圆括号模板 `name(, , )`，光标停到 `(` 后第一个参数位。
 */
data class FunctionSignature(
    val params: List<String>,
    /** 多签名（`|` 分隔）时逐条存放；单签名时为空。 */
    val signatures: List<List<String>> = emptyList(),
    val example: String = "",
) {
    /** 选能容纳当前参数下标的签名，否则退回最后一条。 */
    fun paramsFor(activeIndex: Int): List<String> {
        if (signatures.isNotEmpty()) {
            return signatures.firstOrNull { activeIndex < it.size } ?: signatures.last()
        }
        return params
    }
}

class FunctionSignatureBook(private val entries: Map<String, FunctionSignature>) {
    private val byLower: Map<String, FunctionSignature> =
        entries.entries.associate { it.key.lowercase() to it.value }

    val size: Int get() = entries.size

    fun get(name: String): FunctionSignature? =
        entries[name] ?: byLower[name.lowercase()]

    companion object {
        val EMPTY = FunctionSignatureBook(emptyMap())

        fun parse(json: String): FunctionSignatureBook {
            if (json.isBlank()) return EMPTY
            val root = JSONObject(json)
            val map = mutableMapOf<String, FunctionSignature>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val obj = root.optJSONObject(name) ?: continue
                val params = stringList(obj.optJSONArray("params"))
                val signatures = mutableListOf<List<String>>()
                obj.optJSONArray("signatures")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        stringList(arr.optJSONArray(i)).takeIf { it.isNotEmpty() }
                            ?.let { signatures.add(it) }
                    }
                }
                map[name] = FunctionSignature(
                    params = params,
                    signatures = signatures,
                    example = obj.optString("example", ""),
                )
            }
            return FunctionSignatureBook(map)
        }

        private fun stringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            return List(arr.length()) { arr.optString(it, "") }.filter { it.isNotEmpty() }
        }
    }
}

/** 该签名的参数个数（多签名取第一条）；无签名返回 0。 */
fun functionParamCount(name: String, book: FunctionSignatureBook): Int =
    book.get(name)?.paramsFor(0)?.size ?: 0

/**
 * 按签名参数个数生成 [ExprDoc.makeFunction] 的 prefill：n 个空串 = n 个空槽。
 * 查不到签名或参数为空返回 null，调用方保持默认（1 个空槽）。
 */
fun functionTemplatePrefill(name: String, book: FunctionSignatureBook): List<String>? {
    val n = functionParamCount(name, book)
    return if (n > 0) List(n) { "" } else null
}

/** 控制台补全模板（Giac 语法）：`name(, , )`，n 个参数留 n 个空槽（n-1 个逗号）。 */
fun consoleFunctionTemplate(name: String, book: FunctionSignatureBook): String {
    val n = functionParamCount(name, book).takeIf { it > 0 } ?: 1
    return name + "(" + List(n) { "" }.joinToString(", ") + ")"
}

/** 控制台模板插入后的光标偏移：落在 `(` 后第一个参数位置。 */
fun consoleFunctionTemplateCursorOffset(name: String): Int = name.length + 1
