package com.nonvioce.cal.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批次 11b：老板确认的单页科学键面逐格断言。
 *
 * 覆盖：单页/无分页、次级 3×5、主区 4×7、↵ 跨列、删除键不存在、新增键与长按表、
 * 变量长按循环、四层配色角色、网格完整性与 id 唯一。
 */
class CalcKeypadTest {

    private fun labels(section: KeypadSection): List<List<String>> =
        (0 until section.rows).map { r -> section.rowKeys(r).map { it.label } }

    private fun key(page: KeypadPage, label: String): CalcKey =
        page.sections.flatMap { it.slots }.map { it.key }.first { it.label == label }

    private fun allKeys(): List<CalcKey> =
        CalcKeypad.pages.flatMap { page -> page.sections.flatMap { it.slots.map { it.key } } }

    @Test
    fun validateHasNoProblems() {
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    @Test
    fun singleScientificPageWithoutPaginationOrShift() {
        assertEquals("必须是单页", 1, CalcKeypad.pages.size)
        assertEquals("scientific", CalcKeypad.pages.single().id)
        assertEquals("科学", CalcKeypad.pages.single().title)
        assertEquals(2, CalcKeypad.pages.single().sections.size)
        assertFalse("不应再有 ⇧", allKeys().any { it.action == KeyAction.SHIFT })
        assertTrue("不应再有分页标题基本/键盘",
            CalcKeypad.pages.none { it.id == "basic" || it.id == "keyboard" })
    }

    @Test
    fun secondarySectionMatchesBossGrid() {
        val section = CalcKeypad.secondarySection
        assertEquals(3, section.rows)
        assertEquals(5, section.cols)
        assertEquals(
            listOf(
                listOf("x", "solve", ":=", "←", "→"),
                listOf("n", "dx", "Σ", "lim", "i"),
                listOf("sin", "cos", "tan", "ln", "∞"),
            ),
            labels(section),
        )
    }

    @Test
    fun primarySectionMatchesBossGrid() {
        val section = CalcKeypad.primarySection
        assertEquals(4, section.rows)
        assertEquals(7, section.cols)
        assertEquals(
            listOf(
                listOf("C", "π", "7", "8", "9", "⌫", "CLR"),
                listOf("√", "^", "4", "5", "6", "×", "÷"),
                listOf("(", "[", "1", "2", "3", "+", "−"),
                listOf("ANS", "]", ",", "0", ".", "↵"),
            ),
            labels(section),
        )
    }

    @Test
    fun returnSpansColumnsSixAndSeven() {
        val ret = CalcKeypad.primarySection.slots.first { it.key.action == KeyAction.COMMIT }
        assertEquals(KeyPosition(3, 5, 1, 2), ret.position)
    }

    @Test
    fun bracketKeysAndBottomRowOrder() {
        val section = CalcKeypad.primarySection
        // 批次 78：R6C2/R7C2 短按 [ ]，长按 { }。
        val open = section.keyAt(2, 1)!!
        assertEquals("[", open.label)
        assertEquals("[", open.payload)
        assertEquals(KeyAction.CHAR, open.action)
        assertEquals("{", open.longPress?.label)
        assertEquals("{", open.longPress?.payload)
        assertEquals(KeyAction.CHAR, open.longPress?.action)
        val close = section.keyAt(3, 1)!!
        assertEquals("]", close.label)
        assertEquals("]", close.payload)
        assertEquals(KeyAction.CHAR, close.action)
        assertEquals("}", close.longPress?.label)
        assertEquals("}", close.longPress?.payload)
        assertEquals(KeyAction.CHAR, close.longPress?.action)
        // 底行顺序：ANS ] , 0 . ↵(跨 2 列)
        assertEquals(",", section.keyAt(3, 2)?.label)
        assertEquals(KeyAction.COMMA, section.keyAt(3, 2)?.action)
        assertEquals("0", section.keyAt(3, 3)?.label)
        assertEquals("0", section.keyAt(3, 3)?.payload)
        assertEquals(".", section.keyAt(3, 4)?.label)
        assertEquals(".", section.keyAt(3, 4)?.payload)
    }

    @Test
    fun removedKeysAreGone() {
        val keys = allKeys()
        val removed = listOf(
            "Giga", "Ampere", "Kilo", "Meter", "E", ")", "%", "_", "=",
            "⇧", "±", "x⁻¹", "!",
        )
        for (label in removed) {
            assertFalse("删除键仍然存在：$label", keys.any { it.label == label })
        }
        assertFalse("不应再有单位/前缀选择键", keys.any { it.choices.any { c ->
            c.label in setOf("Giga", "Mega", "Kilo", "Ampere", "Meter", "Gram")
        } })
        assertNull("∞ 不应再挂 ! 长按", key(CalcKeypad.scientificPage, "∞").longPress)
    }

    @Test
    fun newKeysAndLongPressTableMatchBossDesign() {
        val page = CalcKeypad.scientificPage
        val solve = key(page, "solve")
        assertEquals(KeyAction.FUNCTION_PREFIXED, solve.action)
        assertEquals("solve", solve.payload)
        assertEquals("=", solve.longPress?.label)
        assertEquals("=", solve.longPress?.payload)

        val subst = key(page, ":=")
        assertEquals(KeyAction.SUBST, subst.action)
        assertEquals("purge", subst.longPress?.label)
        assertEquals(KeyAction.FUNCTION_PREFIXED, subst.longPress?.action)
        assertEquals("purge", subst.longPress?.payload)
        assertEquals(listOf(""), subst.longPress?.prefill)

        val c = key(page, "C")
        assertEquals(KeyAction.FUNCTION_PREFIXED, c.action)
        assertEquals("binomial", c.payload)
        assertEquals("P", c.longPress?.label)
        assertEquals("perm", c.longPress?.payload)
        assertEquals(listOf("", ""), c.longPress?.prefill)

        assertEquals(KeyAction.CHAR, key(page, "[").action)
        assertEquals("[", key(page, "[").payload)
        assertEquals("{", key(page, "[").longPress?.payload)
        assertEquals(KeyAction.CHAR, key(page, "]").action)
        assertEquals("]", key(page, "]").payload)
        assertEquals("}", key(page, "]").longPress?.payload)
        assertEquals(KeyAction.LEFT, key(page, "←").action)
        assertEquals(KeyAction.RIGHT, key(page, "→").action)
        assertEquals(KeyAction.ANS, key(page, "ANS").action)
        assertEquals("infinity", key(page, "∞").payload)

        assertEquals("asin", key(page, "sin").longPress?.label)
        assertEquals("asin", key(page, "sin").longPress?.payload)
        assertEquals("acos", key(page, "cos").longPress?.label)
        assertEquals("acos", key(page, "cos").longPress?.payload)
        assertEquals("atan", key(page, "tan").longPress?.label)
        assertEquals("atan", key(page, "tan").longPress?.payload)
        assertEquals("lg", key(page, "ln").longPress?.label)
        assertEquals("log10", key(page, "ln").longPress?.payload)
        assertEquals("ⁿ√", key(page, "√").longPress?.label)
        assertEquals("surd", key(page, "√").longPress?.payload)
        assertEquals("e", key(page, "π").longPress?.label)
        assertEquals("e", key(page, "π").longPress?.payload)
        assertEquals("∏", key(page, "Σ").longPress?.label)
        assertEquals("product", key(page, "Σ").longPress?.payload)
    }

    @Test
    fun matrixAndStandaloneEKeysRemovedBracesAdded() {
        val keys = allKeys()
        assertFalse("矩阵键必须删除", keys.any { it.label == "矩阵" })
        assertFalse("独立 e 键必须删除", keys.any { it.label == "e" && it.action == KeyAction.CHAR })
        assertTrue("[ 键必须存在", keys.any { it.label == "[" && it.payload == "[" && it.longPress?.payload == "{" })
        assertTrue("] 键必须存在", keys.any { it.label == "]" && it.payload == "]" && it.longPress?.payload == "}" })
        val pi = key(CalcKeypad.scientificPage, "π")
        assertEquals("π 长按仍是 e", "e", pi.longPress?.label)
        assertEquals("e", pi.longPress?.payload)
        assertEquals(KeyAction.CHAR, pi.longPress?.action)
    }

    @Test
    fun variableKeyCyclesXToYToZ() {
        val variable = key(CalcKeypad.scientificPage, "x")
        assertEquals(listOf("x", "y", "z"), variable.choices.map { it.label })
        assertEquals(listOf("x", "y", "z"), variable.choices.map { it.payload })
        assertTrue(variable.mathVar)
        assertEquals(1, CalcKeypad.nextCycleIndex(0, 3))
        assertEquals(2, CalcKeypad.nextCycleIndex(1, 3))
        assertEquals(0, CalcKeypad.nextCycleIndex(2, 3))
        assertEquals(0, CalcKeypad.nextCycleIndex(0, 0))
    }

    @Test
    fun variableNKeyCyclesNToSToT() {
        val variable = key(CalcKeypad.scientificPage, "n")
        assertEquals(listOf("n", "s", "t"), variable.choices.map { it.label })
        assertEquals(listOf("n", "s", "t"), variable.choices.map { it.payload })
        assertTrue(variable.mathVar)
        assertEquals(KeyAction.CHAR, variable.action)
    }

    @Test
    fun actionPayloadMappingMatchesDesign() {
        val page = CalcKeypad.scientificPage
        assertEquals("diff", key(page, "dx").payload)
        assertEquals("integrate", key(page, "dx").longPress?.payload)
        assertEquals("sum", key(page, "Σ").payload)
        assertEquals("limit", key(page, "lim").payload)
        assertEquals("n", key(page, "n").payload)
        assertEquals("i", key(page, "i").payload)
        assertEquals("pi", key(page, "π").payload)
        assertEquals("*", key(page, "×").payload)
        assertEquals("-", key(page, "−").payload)
        assertEquals(KeyAction.FRAC, key(page, "÷").action)
        assertEquals(KeyAction.POWER, key(page, "^").action)
        assertEquals(KeyAction.SQRT, key(page, "√").action)
        assertEquals(KeyAction.GROUP, key(page, "(").action)
        assertEquals(KeyAction.COMMIT, key(page, "↵").action)
        assertEquals(KeyAction.BACKSPACE, key(page, "⌫").action)
        assertEquals(KeyAction.CLEAR, key(page, "CLR").action)
    }

    @Test
    fun everySectionCoversItsWholeGridExactlyOnce() {
        for (page in CalcKeypad.pages) {
            for (section in page.sections) {
                val cells = mutableSetOf<Pair<Int, Int>>()
                for (slot in section.slots) {
                    val p = slot.position
                    for (r in p.row until p.row + p.rowSpan) {
                        for (c in p.col until p.col + p.colSpan) {
                            assertTrue("页 ${page.id} 格子 ($r,$c) 重叠", cells.add(r to c))
                        }
                    }
                }
                assertEquals(
                    "页 ${page.id} section 应铺满 ${section.rows}×${section.cols}",
                    section.rows * section.cols,
                    cells.size,
                )
            }
        }
    }

    @Test
    fun eachPageHasUniqueKeyIdsAndAllFourRoles() {
        for (page in CalcKeypad.pages) {
            val keys = page.sections.flatMap { it.slots }.map { it.key }
            val ids = keys.map { it.id }
            assertEquals("页 ${page.id} 键 id 不能重复", ids.size, ids.toSet().size)
            assertTrue(keys.all { it.label.isNotBlank() })
        }
        assertEquals(
            setOf(KeyRole.NUMBER, KeyRole.OPERATOR, KeyRole.FUNCTION, KeyRole.ACCENT),
            allKeys().map { it.role }.toSet(),
        )
    }

    @Test
    fun divisionIsSingleFractionEntry() {
        val fracKeys = allKeys().filter { it.action == KeyAction.FRAC }
        assertEquals("只能有一个分式/除号入口", 1, fracKeys.size)
        assertEquals("÷", fracKeys.single().label)
    }

    @Test
    fun batch26SecondaryRowPositionsAndLongPresses() {
        val section = CalcKeypad.secondarySection
        // 行首到行尾：n、dx(长按 ∫)、Σ(长按 ∏)、lim、i。
        val expected = listOf("n", "dx", "Σ", "lim", "i")
        assertEquals(expected, (0 until 5).map { section.keyAt(1, it)?.label })
        assertEquals(KeyPosition(1, 0), section.slots.first { it.key.label == "n" }.position)
        assertEquals(KeyPosition(1, 1), section.slots.first { it.key.label == "dx" }.position)
        assertEquals(KeyPosition(1, 2), section.slots.first { it.key.label == "Σ" }.position)
        assertEquals(KeyPosition(1, 3), section.slots.first { it.key.label == "lim" }.position)
        assertEquals(KeyPosition(1, 4), section.slots.first { it.key.label == "i" }.position)

        val n = section.keyAt(1, 0)!!
        assertEquals(KeyAction.CHAR, n.action)
        assertEquals("n", n.payload)
        assertTrue("n 要与变量 x 一样用斜体衬线", n.mathVar)
        assertEquals(KeyRole.OPERATOR, n.role)

        val dx = section.keyAt(1, 1)!!
        assertEquals(KeyAction.FUNCTION_PREFIXED, dx.action)
        assertEquals("diff", dx.payload)
        assertEquals(listOf("", "x"), dx.prefill)
        val integral = dx.longPress
        assertTrue("dx 必须长按出 ∫", integral != null)
        assertEquals("∫", integral!!.label)
        assertEquals(KeyAction.BIG_OP, integral.action)
        assertEquals("integrate", integral.payload)
        assertEquals(listOf("x"), integral.prefill)

        val sum = section.keyAt(1, 2)!!
        assertEquals(KeyAction.BIG_OP, sum.action)
        assertEquals("sum", sum.payload)
        assertEquals(listOf("n", "1", "infinity"), sum.prefill)
        assertEquals("∏", sum.longPress?.label)
        assertEquals("product", sum.longPress?.payload)

        val lim = section.keyAt(1, 3)!!
        assertEquals(KeyAction.BIG_OP, lim.action)
        assertEquals("limit", lim.payload)
        assertEquals(listOf("x", "0"), lim.prefill)
        assertEquals(KeyRole.FUNCTION, lim.role)

        val imag = section.keyAt(1, 4)!!
        assertEquals(KeyAction.CHAR, imag.action)
        assertEquals("i", imag.payload)

        // ∫ 不再单独占格；Abs. 已删除（含其 payload）。
        val keys = allKeys()
        assertFalse("∫ 不应再作为独立键存在", keys.any { it.label == "∫" })
        assertFalse("Abs. 键应删除", keys.any { it.label == "Abs." })
        assertFalse("Abs payload 不应再挂在任何键上", keys.any {
            it.action == KeyAction.FUNCTION && it.payload.lowercase() == "abs"
        })
    }

    @Test
    fun batch26ClrLongPressResetsAndShortPressStaysClear() {
        val section = CalcKeypad.primarySection
        val clr = section.keyAt(0, 6)!!
        assertEquals("CLR", clr.label)
        assertEquals(KeyAction.CLEAR, clr.action)
        val reset = clr.longPress
        assertTrue("CLR 必须有长按 reset", reset != null)
        assertEquals("reset", reset!!.label)
        assertEquals(KeyAction.RESET, reset.action)
        assertEquals("reset", reset.payload)
        assertEquals(KeyPosition(0, 6), section.slots.first { it.key.label == "CLR" }.position)
        // 仅 CLR 长按携带 RESET 动作，短按 CLEAR 仍是唯一清输入键。
        assertEquals(1, allKeys().count { it.action == KeyAction.CLEAR })
        assertEquals(1, allKeys().count { it.longPress?.action == KeyAction.RESET })
    }

    @Test
    fun keypadMetricsMatchSpec() {
        assertEquals(6, KeypadSpec.KEY_CORNER_DP)
        assertEquals(3, KeypadSpec.KEY_GAP_DP)
        assertEquals(3, KeypadSpec.OUTER_PADDING_DP)
        assertEquals(1, KeypadSpec.KEY_STROKE_DP)
        assertEquals(48, KeypadSpec.KEY_MIN_TOUCH_DP)
    }
}
