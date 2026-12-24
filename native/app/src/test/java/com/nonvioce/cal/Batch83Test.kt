package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.ExprLayout
import com.nonvioce.cal.parity.GlyphMeasurer
import com.nonvioce.cal.parity.HitKind
import com.nonvioce.cal.parity.Ink
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.MathBox
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.MathLayoutResult
import com.nonvioce.cal.parity.MathMetrics
import com.nonvioce.cal.parity.NodeTag
import com.nonvioce.cal.parity.SessionHistoryEntry
import com.nonvioce.cal.parity.SlotPath
import com.nonvioce.cal.parity.SlotStep
import com.nonvioce.cal.parity.SlotTag
import com.nonvioce.cal.parity.applyHit
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.parity.historyExprToTex
import com.nonvioce.cal.parity.recentHistoryForPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 83：ⁿ√（surd）「按不出来」修复回归。
 *
 * 根因：
 *  · 长按 √ 的模板预置了根指数 `2`，`ExprDoc.nextArgument()` 只把光标放到该槽 offset 0，
 *    不选中已有内容；`insertChar` 又从不替换选区，于是 `,` 后打 3 变成 `32`、点 2 后打 3
 *    变成 `23`/`32`，根指数改不了（n 次根号按不出来）。
 *  · 空槽最小可点尺寸写死 26/30px（按 20px 测试字号定的），真机 28sp 下根指数/被开方数槽
 *    只有约 5dp 宽，点不中；根号钩子（dx=0.55*idx）还压在指数数字上。
 *  · 历史预览的 `symjaValueToTex` 只认大写 `Sqrt`，Giac 小写 `sqrt/surd` 显示成 `\mathrm{...}`。
 *  · `KeypadView` 的键面在 ScrollView 里，长按期间未禁父容器拦截，轻微漂移会 CANCEL 长按。
 */
class Batch83Test {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    private fun inkTexts(box: MathBox): List<String> {
        val out = mutableListOf<String>()
        fun walk(b: MathBox) {
            (b.ink as? Ink.Text)?.let { out.add(it.text) }
            for (p in b.children) walk(p.box)
        }
        walk(box)
        return out
    }

    private fun hasStroke(box: MathBox): Boolean {
        if (box.ink is Ink.StrokePath) return true
        return box.children.any { hasStroke(it.box) }
    }

    private fun layoutOf(doc: ExprDoc, size: Float = 20f): MathLayoutResult {
        val layout = ExprLayout(doc, measurer, size, colors)
        return layout.flatten(layout.layout())
    }

    private fun slotHit(result: MathLayoutResult, steps: List<Pair<Int, Int>>): com.nonvioce.cal.parity.HitRegion {
        val want = steps.map { SlotStep(it.first, it.second) }
        return result.hits.firstOrNull {
            it.kind == HitKind.SLOT && (it.tag as? SlotTag)?.path?.steps == want
        } ?: error("找不到槽命中区 $steps")
    }

    private fun nodeHit(result: MathLayoutResult, steps: List<Pair<Int, Int>>, index: Int): com.nonvioce.cal.parity.HitRegion {
        val want = steps.map { SlotStep(it.first, it.second) }
        return result.hits.firstOrNull {
            it.kind == HitKind.NODE &&
                (it.tag as? NodeTag)?.let { t -> t.parent.steps == want && t.index == index } == true
        } ?: error("找不到节点命中区 $steps#$index")
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    // ------------------------------------------------------------------ 键面 → 模板 → 填数

    @Test
    fun longPressSqrtInsertsSurdTemplateAndBothArgumentsAreFillable() {
        assertEquals("√", CalcKeypad.SQRT.label)
        assertEquals(KeyAction.SQRT, CalcKeypad.SQRT.action)
        val long = CalcKeypad.SQRT.longPress
        assertNotNull("√ 必须有长按 ⁿ√", long)
        assertEquals("ⁿ√", long!!.label)
        assertEquals(KeyAction.FUNCTION_PREFIXED, long.action)
        assertEquals("surd", long.payload)
        assertEquals(listOf("", "2"), long.prefill)

        // 走 KeypadView.dispatchChoice → CalculatorActivity.FUNCTION_PREFIXED 同一路径。
        val doc = ExprDoc()
        doc.makeFunction(long.payload, long.prefill)
        assertEquals("空模板：被开方数空、根指数预置 2", "surd(Null, 2)", doc.toGiac())

        // 空被开方数槽的布局：根号折线在、不露函数名、光标落在根号内、根号体/根指数两个槽都能命中。
        val emptyLayout = layoutOf(doc)
        assertTrue("空模板也要画出根号：${inkTexts(emptyLayout.root)}", hasStroke(emptyLayout.root))
        assertTrue("空模板必须看到根指数 2", inkTexts(emptyLayout.root).contains("2"))
        assertFalse(inkTexts(emptyLayout.root).any { it.contains("surd", ignoreCase = true) })
        assertNotNull("光标必须在根号内的被开方数槽", emptyLayout.caret)
        assertNotNull("被开方数槽必须聚焦（有可点区域）", emptyLayout.focusedSlot)
        assertTrue(emptyLayout.root.metrics.width > 0f && emptyLayout.root.metrics.ascent > 0f)
        slotHit(emptyLayout, listOf(0 to 0))
        slotHit(emptyLayout, listOf(0 to 1))

        // 填被开方数 8 → 光标在根号内。
        doc.insertChar("8")
        assertEquals("surd(8, 2)", doc.toGiac())
        val bodyLayout = layoutOf(doc)
        assertTrue("被开方数 8 要出现在根号里：${inkTexts(bodyLayout.root)}", inkTexts(bodyLayout.root).contains("8"))
        assertNotNull("填完被开方数光标仍在槽内", bodyLayout.caret)

        // 逗号进入根指数槽：预置 2 被整段选中，直接打 3 得到立方根而不是 32。
        assertTrue(doc.nextArgument())
        assertEquals("光标进根指数槽", SlotPath(listOf(SlotStep(0, 1)), 0), doc.cursor)
        val sel = requireNotNull(doc.selection) { "预置根指数应选中" }
        assertEquals("选中起点", 0, sel.start)
        assertEquals("选中终点", 1, sel.end)
        assertEquals("选区路径在根指数槽", listOf(SlotStep(0, 1)), sel.path.steps)
        assertEquals("2", doc.selectionText)
        doc.insertChar("3")
        assertEquals("surd(8, 3)", doc.toGiac())
        assertNull("键入后选区清空", doc.selection)

        val finalLayout = layoutOf(doc)
        val texts = inkTexts(finalLayout.root)
        assertTrue("根指数 3 要显示：$texts", texts.contains("3"))
        assertTrue("被开方数 8 要显示：$texts", texts.contains("8"))
        assertTrue("根号折线要画出来", hasStroke(finalLayout.root))
        assertEquals("³√8", displayMathText(doc.toGiac()))
        assertEquals("\\sqrt[3]{8}", historyExprToTex(doc.toGiac()))
    }

    @Test
    fun tappingPrefilledRootIndexSelectsItAndTypingReplaces() {
        val doc = ExprDoc()
        doc.makeFunction("surd", CalcKeypad.SQRT.longPress!!.prefill)
        doc.insertChar("8")
        val result = layoutOf(doc)

        val lit = nodeHit(result, listOf(0 to 1), 0)
        // 点根指数数字本身（EditView 走 hitAt）。
        val hit = result.hitAt(lit.rect.x + lit.rect.w * 0.25f, lit.rect.y + lit.rect.h * 0.5f)
        assertNotNull("点根指数 2 必须命中节点", hit)
        applyHit(doc, hit!!, lit.rect.x + lit.rect.w * 0.25f)
        assertNotNull("点单字面量槽应整段选中", doc.selection)
        assertEquals("2", doc.selectionText)
        doc.insertChar("3")
        assertEquals("surd(8, 3)", doc.toGiac())
    }

    @Test
    fun tappingEmptyRootIndexPlaceholderPlacesCursorAndTypingFillsIt() {
        val doc = ExprDoc()
        doc.makeFunction("surd", listOf("", ""))
        doc.insertChar("8")
        val result = layoutOf(doc)
        val idxSlot = slotHit(result, listOf(0 to 1))
        applyHit(doc, idxSlot, idxSlot.rect.x + 1f)
        assertEquals("点空根指数槽光标落入槽内", SlotPath(listOf(SlotStep(0, 1)), 0), doc.cursor)
        doc.insertChar("3")
        assertEquals("surd(8, 3)", doc.toGiac())
    }

    @Test
    fun surdLayoutKeepsRootIndexClearOfRadicalHook() {
        val doc = ExprDoc()
        doc.makeFunction("surd", listOf("8", "3"))
        val result = layoutOf(doc)
        val body = slotHit(result, listOf(0 to 0))
        val idx = slotHit(result, listOf(0 to 1))
        assertTrue("根指数宽度必须为正", idx.rect.w > 0f)
        assertTrue("根指数高度必须为正", idx.rect.h > 0f)
        assertTrue(
            "根指数右边缘不能压进被开方数槽/根号钩子：idx=${idx.rect.right} body=${body.rect.x}",
            idx.rect.right <= body.rect.x,
        )
        assertTrue("整体盒子要包住根指数与被开方数", result.root.metrics.width >= idx.rect.right)
    }

    @Test
    fun incompleteSurdTemplateShowsReadableErrorInsteadOfNull() {
        val doc = ExprDoc()
        doc.makeFunction("surd", listOf("", "2"))
        assertEquals("ⁿ√ 的被开方数还没填", doc.incompleteBoundsError)
        doc.insertChar("8")
        assertNull("被开方数与预置根指数都齐了", doc.incompleteBoundsError)
        doc.nextArgument()
        doc.backspace()
        assertEquals("删掉根指数后提示根指数未填", "ⁿ√ 的根指数还没填", doc.incompleteBoundsError)
        doc.insertChar("3")
        assertNull("两槽都填完后不再报错", doc.incompleteBoundsError)
        assertEquals("surd(8, 3)", doc.toGiac())
    }

    // ------------------------------------------------------------------ 选区 / 预置参数通用行为

    @Test
    fun nextArgumentSelectsExistingArgumentContentForReplaceOnType() {
        val solve = ExprDoc()
        solve.makeFunction("solve", listOf("", "x"))
        solve.insertChar("1")
        solve.insert(Lit("="))
        solve.insertChar("2")
        assertEquals("solve(1=2, x)", solve.toGiac())
        assertTrue(solve.nextArgument())
        assertEquals("预置变量 x 被选中", "x", solve.selectionText)
        solve.insertChar("t")
        assertEquals("solve(1=2, t)", solve.toGiac())

        // 新加的（空）参数槽不产生选区，保持 golden 行为。
        val fresh = ExprDoc()
        fresh.makeFunction("f")
        fresh.insertChar("1")
        assertTrue(fresh.nextArgument())
        assertNull(fresh.selection)
        fresh.insertChar("2")
        assertEquals("f(1, 2)", fresh.toGiac())
    }

    @Test
    fun typingWithSelectionReplacesSelection() {
        val doc = ExprDoc()
        doc.insertChar("2")
        doc.insertChar("x")
        doc.selectNodeAt(SlotPath.ROOT, 0)
        assertEquals("2", doc.selectionText)
        doc.insertChar("5")
        assertNull(doc.selection)
        assertEquals("5x", doc.toGiac())
    }

    // ------------------------------------------------------------------ 真机可点性

    @Test
    fun emptySlotTapTargetScalesWithFontSize() {
        val small = ExprDoc()
        val smallLayout = layoutOf(small, 20f)
        val smallSlot = slotHit(smallLayout, emptyList())
        assertTrue("20px 基准：宽 >= 26", smallSlot.rect.w >= 26f)
        assertTrue("20px 基准：高 >= 30", smallSlot.rect.h >= 30f)

        // 真机 28sp≈80px：空槽最小可点尺寸跟着字号放大（不再固定 26/30px）。
        val large = ExprDoc()
        val largeLayout = layoutOf(large, 80f)
        val largeSlot = slotHit(largeLayout, emptyList())
        assertTrue("80px 字号下空槽宽应 >= 104：${largeSlot.rect.w}", largeSlot.rect.w >= 103f)
        assertTrue("80px 字号下空槽高应 >= 120：${largeSlot.rect.h}", largeSlot.rect.h >= 119f)
    }

    // ------------------------------------------------------------------ 历史/纯文本显示层

    @Test
    fun historyPreviewRendersLowercaseGiacSqrtSurdAbsAsMath() {
        assertEquals("\\sqrt{2}", historyExprToTex("sqrt(2)"))
        assertEquals("\\sqrt{2}", historyExprToTex("Sqrt[2]"))
        assertEquals("\\sqrt[3]{8}", historyExprToTex("surd(8, 3)"))
        assertEquals("\\sqrt[2]{8}", historyExprToTex("surd(8, 2)"))
        assertEquals("\\left|-3\\right|", historyExprToTex("abs(-3)"))

        val entries = listOf(SessionHistoryEntry("surd(8, 3)", "8^(1/3)", 1, null))
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals("³√8", lines[0].input)
        assertEquals("\\sqrt[3]{8}", lines[0].inputTex)
    }

    // ------------------------------------------------------------------ KeypadView 长按触发

    @Test
    fun keypadLongPressHoldsParentInterceptAndDispatchesLongPressChoice() {
        val view = source("java/com/nonvioce/cal/keypad/KeypadView.kt")
        assertTrue("长按要挂起父容器拦截", view.contains("requestDisallowInterceptTouchEvent(true)"))
        assertTrue("长按结束恢复父容器拦截", view.contains("requestDisallowInterceptTouchEvent(false)"))
        assertTrue("长按分发第二功能", view.contains("key.longPress?.let { dispatchChoice(key, it) }"))
        assertTrue("长按只在 choices/longPress 键上触发", view.contains(
            "key.choices.isNotEmpty() || key.longPress != null",
        ))
        assertTrue("dispatchChoice 传递 prefill", view.contains("prefill = choice.prefill"))
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("FUNCTION_PREFIXED 走 makeFunction(payload, prefill)", calc.contains(
            "KeyAction.FUNCTION_PREFIXED -> input.makeFunction(key.payload, key.prefill)",
        ))
    }
}
