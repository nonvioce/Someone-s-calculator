package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject

/**
 * ExprDoc 的进程内 / 进程重建持久化（onSaveInstanceState 用）。
 * 保存完整 AST、光标与选区，避免 recreate 丢表达式。
 */
object ExprDocCodec {

    fun encode(doc: ExprDoc): String {
        val root = JSONObject()
        root.put("root", encodeSeq(doc.root))
        root.put("cursor", encodePath(doc.cursor))
        doc.selection?.let { sel ->
            root.put(
                "selection",
                JSONObject()
                    .put("path", encodePath(sel.path))
                    .put("start", sel.start)
                    .put("end", sel.end),
            )
        }
        return root.toString()
    }

    fun decodeInto(doc: ExprDoc, raw: String) {
        val obj = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return
        }
        doc.root.children.clear()
        doc.selection = null
        doc.cursor = SlotPath.ROOT
        val rootSeq = obj.optJSONObject("root") ?: return
        doc.root.children.addAll(decodeSeq(rootSeq))
        val rawRestored = decodePath(obj.optJSONObject("cursor") ?: JSONObject())
        val restored = if (doc.isValidSlotPath(rawRestored)) rawRestored else SlotPath.ROOT
        doc.cursor = SlotPath(
            restored.steps,
            rawRestored.offset.coerceIn(0, doc.slotAt(restored).children.size),
        )
        val sel = obj.optJSONObject("selection")
        if (sel != null) {
            val selPath = decodePath(sel.optJSONObject("path") ?: JSONObject())
            if (doc.isValidSlotPath(selPath)) {
                val children = doc.slotAt(selPath).children.size
                val start = sel.optInt("start", 0).coerceIn(0, children)
                val end = sel.optInt("end", 0).coerceIn(start, children)
                doc.selection = SlotRange(selPath, start, end)
            }
        }
    }

    private fun encodeSeq(seq: Seq): JSONObject {
        val arr = JSONArray()
        for (node in seq.children) arr.put(encodeNode(node))
        return JSONObject().put("children", arr)
    }

    private fun decodeSeq(obj: JSONObject): List<Node> {
        val arr = obj.optJSONArray("children") ?: return emptyList()
        val out = ArrayList<Node>(arr.length())
        for (i in 0 until arr.length()) {
            val child = arr.optJSONObject(i) ?: continue
            out.add(decodeNode(child))
        }
        return out
    }

    private fun encodeNode(node: Node): JSONObject = when (node) {
        is Lit -> JSONObject().put("t", "lit").put("text", node.text).apply {
            node.display?.let { put("display", it) }
        }
        is Func -> JSONObject()
            .put("t", "func")
            .put("name", node.name)
            .put("args", JSONArray().apply { for (a in node.args) put(encodeSeq(a)) })
        is Frac -> JSONObject()
            .put("t", "frac")
            .put("num", encodeSeq(node.num))
            .put("den", encodeSeq(node.den))
        is Pow -> JSONObject()
            .put("t", "pow")
            .put("base", encodeSeq(node.base))
            .put("exp", encodeSeq(node.exp))
        is Group -> JSONObject().put("t", "group").put("inner", encodeSeq(node.inner))
        is Brace -> JSONObject().put("t", "brace").put("inner", encodeSeq(node.inner))
        is BigOp -> JSONObject()
            .put("t", "bigop")
            .put("kind", node.kind)
            .put("body", encodeSeq(node.body))
            .put("variable", encodeSeq(node.variable))
            .put("lower", encodeSeq(node.lower))
            .put("upper", encodeSeq(node.upper))
        is Postfix -> JSONObject()
            .put("t", "postfix")
            .put("op", node.op)
            .put("operand", encodeSeq(node.operand))
    }

    private fun decodeNode(obj: JSONObject): Node = when (obj.optString("t")) {
        "lit" -> Lit(
            obj.optString("text"),
            if (obj.has("display") && !obj.isNull("display")) obj.optString("display") else null,
        )
        "func" -> {
            val arr = obj.optJSONArray("args") ?: JSONArray()
            val args = MutableList(arr.length()) { i ->
                Seq(decodeSeq(arr.optJSONObject(i) ?: JSONObject()).toMutableList())
            }
            Func(obj.optString("name"), args)
        }
        "frac" -> Frac(
            Seq(decodeSeq(obj.optJSONObject("num") ?: JSONObject()).toMutableList()),
            Seq(decodeSeq(obj.optJSONObject("den") ?: JSONObject()).toMutableList()),
        )
        "pow" -> Pow(
            Seq(decodeSeq(obj.optJSONObject("base") ?: JSONObject()).toMutableList()),
            Seq(decodeSeq(obj.optJSONObject("exp") ?: JSONObject()).toMutableList()),
        )
        "group" -> Group(
            Seq(decodeSeq(obj.optJSONObject("inner") ?: JSONObject()).toMutableList()),
        )
        "brace" -> Brace(
            Seq(decodeSeq(obj.optJSONObject("inner") ?: JSONObject()).toMutableList()),
        )
        "bigop" -> BigOp(
            obj.optString("kind"),
            Seq(decodeSeq(obj.optJSONObject("body") ?: JSONObject()).toMutableList()),
            Seq(decodeSeq(obj.optJSONObject("variable") ?: JSONObject()).toMutableList()),
            Seq(decodeSeq(obj.optJSONObject("lower") ?: JSONObject()).toMutableList()),
            Seq(decodeSeq(obj.optJSONObject("upper") ?: JSONObject()).toMutableList()),
        )
        "postfix" -> Postfix(
            Seq(decodeSeq(obj.optJSONObject("operand") ?: JSONObject()).toMutableList()),
            obj.optString("op", "!"),
        )
        else -> Lit("")
    }

    private fun encodePath(path: SlotPath): JSONObject {
        val steps = JSONArray()
        for (s in path.steps) steps.put(JSONArray().put(s.child).put(s.slot))
        return JSONObject().put("steps", steps).put("offset", path.offset)
    }

    private fun decodePath(obj: JSONObject): SlotPath {
        val arr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = ArrayList<SlotStep>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i) ?: continue
            if (pair.length() < 2) continue
            steps.add(SlotStep(pair.optInt(0), pair.optInt(1)))
        }
        return SlotPath(steps, obj.optInt("offset", 0))
    }
}
