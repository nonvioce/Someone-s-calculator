package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject

/**
 * 批次 47：函数参数提示的纯 Kotlin 逻辑（无 Android 依赖，JVM 可测）。
 *
 * 数据来自静态资产 `assets/function_signatures.json`（离线从 Symja 文档生成）：
 *  · 计算器：从 [ExprDoc] 的光标槽路径向上找最近的 [Func]，正在填的槽号即参数下标；
 *  · 控制台：按未闭合的 `Name[` 与顶层逗号数算当前参数下标；
 *  · [buildParamHint] 统一拼出「签名 + 第几个参数 + 示例」。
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

/** 光标当前所在的函数与第几个参数（0-based）。 */
data class ActiveFunctionParam(
    val functionName: String,
    val index: Int,
    val argCount: Int = index + 1,
)

/** 拼好的提示数据；UI 用 [signature] 的 params / activeIndex 做局部加粗换色。 */
data class ParamHint(
    val functionName: String,
    val params: List<String>,
    val activeIndex: Int,
    val activeParam: String,
    val signature: String,
    val example: String,
) {
    /** 纯文本提示：`Name(a, b)　← 第 2 个参数 b　例: Name[1, 2]` */
    val text: String
        get() = buildString {
            append(signature)
            append("　← 第 ${activeIndex + 1} 个参数 $activeParam")
            if (example.isNotEmpty()) append("　例: $example")
        }
}

/** 计算器：从 [ExprDoc] 光标路径向上找最近的 [Func] 节点。 */
fun activeFunctionParam(doc: ExprDoc): ActiveFunctionParam? {
    val steps = doc.cursor.steps
    for (d in steps.indices.reversed()) {
        val step = steps[d]
        val prefix = steps.subList(0, d)
        val seq = doc.slotAt(SlotPath(prefix, 0))
        val node = seq.children.getOrNull(step.child) ?: continue
        if (node is Func) {
            return ActiveFunctionParam(
                functionName = node.name,
                index = step.slot.coerceAtLeast(0),
                argCount = node.args.size,
            )
        }
    }
    return null
}

fun buildParamHint(active: ActiveFunctionParam, signature: FunctionSignature?): ParamHint {
    val index = active.index.coerceAtLeast(0)
    val rawParams = signature?.paramsFor(index).orEmpty()
    val params = when {
        rawParams.isEmpty() -> listOf("…")
        rawParams == listOf("...") -> listOf("…")
        else -> rawParams
    }
    val activeParam = when {
        index < params.size -> params[index]
        else -> "参数 ${index + 1}"
    }
    val sigText = "${active.functionName}(${params.joinToString(", ")})"
    return ParamHint(
        functionName = active.functionName,
        params = params,
        activeIndex = index,
        activeParam = activeParam,
        signature = sigText,
        example = signature?.example.orEmpty(),
    )
}

fun paramHintForDoc(doc: ExprDoc, book: FunctionSignatureBook): ParamHint? =
    activeFunctionParam(doc)?.let { buildParamHint(it, book.get(it.functionName)) }

/** 计算器入口：从表达式文档直接生成提示；光标不在函数里返回 null。 */
fun paramHintForCalculator(doc: ExprDoc, book: FunctionSignatureBook): ParamHint? =
    paramHintForDoc(doc, book)

private data class ConsoleCallFrame(
    val name: String,
    val index: Int,
)

/**
 * 控制台：扫描光标之前的输入，找到最内层未闭合的 `Name[` 与顶层逗号数。
 * 无未闭合函数调用（或函数名不合法）返回 null。
 */
fun activeConsoleFunctionParam(text: String, cursor: Int): ActiveFunctionParam? {
    val end = cursor.coerceIn(0, text.length)
    val stack = ArrayDeque<ConsoleCallFrame>()
    var curly = 0
    for (i in 0 until end) {
        when (text[i]) {
            '[' -> {
                var j = i - 1
                while (j >= 0 && text[j].isWhitespace()) j--
                val nameEnd = j + 1
                while (j >= 0 && (text[j].isLetterOrDigit() || text[j] == '_')) j--
                val name = text.substring(j + 1, nameEnd)
                stack.addLast(ConsoleCallFrame(name, 0))
            }
            '{' -> curly++
            '}' -> if (curly > 0) curly--
            ',' -> if (curly == 0 && stack.isNotEmpty()) {
                val top = stack.removeLast()
                stack.addLast(top.copy(index = top.index + 1))
            }
            ']' -> if (stack.isNotEmpty()) stack.removeLast()
            else -> Unit
        }
    }
    val top = stack.lastOrNull() ?: return null
    if (top.name.isEmpty() || !top.name.first().isLetter()) return null
    return ActiveFunctionParam(top.name, top.index, top.index + 1)
}

/** 控制台入口：从输入文本 + 光标生成提示；无未闭合函数调用返回 null。 */
fun consoleParamHint(
    text: String,
    cursor: Int,
    book: FunctionSignatureBook,
): ParamHint? {
    val active = activeConsoleFunctionParam(text, cursor) ?: return null
    return buildParamHint(active, book.get(active.functionName))
}
