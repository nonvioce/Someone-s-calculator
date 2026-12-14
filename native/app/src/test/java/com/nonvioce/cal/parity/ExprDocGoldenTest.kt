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
 * 结构化编辑器的可执行一致性证据。
 *
 * golden 里的 `exprDoc` 是「操作脚本 + 每一步快照」，由
 * `parity/bin/generate_golden.dart` 用 Dart 版 `ExprDoc` 现场跑出来。
 * 这里用 Kotlin 版重放同一份脚本，逐步比对 symja / 光标 / 选区 /
 * 上下限错误 —— 两边实现任何一处漂移都会在这里炸出来。
 */
class ExprDocGoldenTest {

    private lateinit var golden: JSONObject

    @Before
    fun loadGolden() {
        val path = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val file = File(path)
        assertTrue("golden 文件不存在：$path", file.isFile)
        golden = JSONObject(file.readText(Charsets.UTF_8))
    }

    @Test
    fun exprDocMatchesDart() {
        val cases = golden.getJSONArray("exprDoc")
        assertTrue("exprDoc 用例太少：${cases.length()}", cases.length() >= 60)

        var steps = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val name = case.getString("name")
            val doc = ExprDoc()
            val ops = case.getJSONArray("ops")
            val snaps = case.getJSONArray("snapshots")
            assertEquals("ops/snapshots 长度不一致：$name", ops.length(), snaps.length())
            for (j in 0 until ops.length()) {
                apply(doc, ops.getJSONObject(j), name)
                assertSnapshot(doc, snaps.getJSONObject(j), "$name #$j")
                steps++
            }
        }
        assertTrue("快照步数太少：$steps", steps >= 100)
    }

    @Test
    fun slotPathSemanticsMatchDart() {
        val cases = golden.getJSONArray("slotPath")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val a = pathOf(c.getJSONObject("a"))
            val b = pathOf(c.getJSONObject("b"))
            assertEquals("sameSlotAs 不一致 #$i", c.getBoolean("sameSlot"), a.sameSlotAs(b))
            assertEquals("equals 不一致 #$i", c.getBoolean("equal"), a == b)
        }
    }

    // ------------------------------------------------------------------ 断言

    private fun assertSnapshot(doc: ExprDoc, snap: JSONObject, where: String) {
        assertEquals("symja 不一致：$where", snap.getString("symja"), doc.toSymja())

        if (snap.isNull("bounds")) {
            assertNull("上下限错误应为空：$where", doc.incompleteBoundsError)
        } else {
            assertEquals(
                "上下限错误不一致：$where",
                snap.getString("bounds"),
                doc.incompleteBoundsError,
            )
        }

        val cursor = snap.getJSONObject("cursor")
        assertEquals("光标路径不一致：$where", cursor.getJSONArray("steps").toStringList(), stepsOf(doc.cursor))
        assertEquals("光标偏移不一致：$where", cursor.getInt("offset"), doc.cursor.offset)

        assertEquals(
            "根槽聚焦判断不一致：$where",
            snap.getBoolean("rootFocused"),
            doc.cursor.sameSlotAs(SlotPath.ROOT),
        )

        val sel = doc.selection
        if (snap.isNull("selection")) {
            assertNull("选区应为空：$where", sel)
        } else {
            val s = snap.getJSONObject("selection")
            requireNotNull(sel) { "选区不应为空：$where" }
            assertEquals("选区起点不一致：$where", s.getInt("start"), sel.start)
            assertEquals("选区终点不一致：$where", s.getInt("end"), sel.end)
            assertEquals(
                "选区路径不一致：$where",
                s.getJSONArray("steps").toStringList(),
                stepsOf(sel.path),
            )
        }

        assertEquals(
            "选区文本不一致：$where",
            snap.getString("selectionText"),
            doc.selectionText,
        )
    }

    private fun stepsOf(path: SlotPath): List<String> =
        path.steps.map { "${it.child}:${it.slot}" }

    private fun JSONArray.toStringList(): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until length()) {
            val pair = getJSONArray(i)
            out.add("${pair.getInt(0)}:${pair.getInt(1)}")
        }
        return out
    }

    private fun stepsOfJson(j: JSONObject): List<SlotStep> {
        val steps = mutableListOf<SlotStep>()
        val js = j.getJSONArray("steps")
        for (i in 0 until js.length()) {
            val pair = js.getJSONArray(i)
            steps.add(SlotStep(pair.getInt(0), pair.getInt(1)))
        }
        return steps
    }

    private fun pathOf(j: JSONObject): SlotPath = SlotPath(stepsOfJson(j), j.getInt("offset"))

    /**
     * 选区操作（selectNodeAt / extendSelectionTo）只用到槽路径，golden 里不写 offset。
     * 用 0 补上，但**不**放宽 setCursor 的 offset 断言。
     */
    private fun selectionPathOf(j: JSONObject): SlotPath = SlotPath(stepsOfJson(j), 0)

    private fun litList(arr: JSONArray): MutableList<Node> {
        val out = mutableListOf<Node>()
        for (i in 0 until arr.length()) out.add(Lit(arr.getString(i)))
        return out
    }

    private fun prefill(arr: JSONArray): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) out.add(arr.getString(i))
        return out
    }

    // ------------------------------------------------------------------ 重放

    private fun apply(doc: ExprDoc, op: JSONObject, where: String) {
        when (val kind = op.getString("op")) {
            "insertChar" -> doc.insertChar(op.getString("arg"))
            "insertLit" -> doc.insert(Lit(op.getString("text")))
            "insertPow" -> doc.insert(
                Pow(
                    Seq(litList(op.getJSONArray("base"))),
                    Seq(litList(op.getJSONArray("exp"))),
                ),
            )

            "makePower" -> doc.makePower()
            "makeFraction" -> doc.makeFraction()
            "makeGroup" -> doc.makeGroup()
            "makeBrace" -> doc.makeBrace()
            "makeFunction" -> doc.makeFunction(
                op.getString("name"),
                prefill(op.getJSONArray("prefill")),
            )

            "makeBigOp" -> doc.makeBigOp(
                op.getString("kind"),
                variable = op.getString("variable"),
                lower = op.getString("lower"),
                upper = op.getString("upper"),
            )

            "moveCursor" -> doc.moveCursor(op.getInt("dir"))
            "backspace" -> doc.backspace()
            "nextArgument" -> doc.nextArgument()
            "setCursor" -> doc.cursor = pathOf(op)
            "selectNodeAt" -> doc.selectNodeAt(selectionPathOf(op), op.getInt("index"))
            "extendSelectionTo" -> doc.extendSelectionTo(selectionPathOf(op), op.getInt("index"))
            "deleteSelection" -> doc.deleteSelection()
            "insertNodesAtCursor" ->
                doc.insertNodesAtCursor(litList(op.getJSONArray("texts")))

            "clear" -> doc.clear()
            else -> throw IllegalStateException("未知 op：$kind（$where）")
        }
    }
}
