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
                listOf("x", "solve", "/.→", "←", "→"),
                listOf("∫", "dx", "Σ", "i", "Abs."),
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
                listOf("(", "{", "1", "2", "3", "+", "−"),
                listOf("ANS", "}", "0", ".", ",", "↵"),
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
    fun braceAndCommaSwappedPositions() {
        val section = CalcKeypad.primarySection
        assertEquals("R6C2 仍是 {", "{", section.keyAt(2, 1)?.label)
        assertEquals("{", section.keyAt(2, 1)?.payload)
        assertEquals("R7C2 改为 }", "}", section.keyAt(3, 1)?.label)
        assertEquals("}", section.keyAt(3, 1)?.payload)
        assertEquals("R7C5 改为 ,", ",", section.keyAt(3, 4)?.label)
        assertEquals(KeyAction.COMMA, section.keyAt(3, 4)?.action)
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
        assertEquals("Solve", solve.payload)
        assertEquals("==", solve.longPress?.label)
        assertEquals("==", solve.longPress?.payload)

        val subst = key(page, "/.→")
        assertEquals(KeyAction.SUBST, subst.action)
        assertEquals("=", subst.longPress?.label)

        val c = key(page, "C")
        assertEquals(KeyAction.FUNCTION_PREFIXED, c.action)
        assertEquals("Binomial", c.payload)
        assertEquals("P", c.longPress?.label)
        assertEquals("FactorialPower", c.longPress?.payload)

        assertEquals(KeyAction.CHAR, key(page, "{").action)
        assertEquals("{", key(page, "{").payload)
        assertEquals(KeyAction.CHAR, key(page, "}").action)
        assertEquals("}", key(page, "}").payload)
        assertEquals(KeyAction.LEFT, key(page, "←").action)
        assertEquals(KeyAction.RIGHT, key(page, "→").action)
        assertEquals(KeyAction.ANS, key(page, "ANS").action)
        assertEquals("Infinity", key(page, "∞").payload)

        assertEquals("asin", key(page, "sin").longPress?.label)
        assertEquals("ArcSin", key(page, "sin").longPress?.payload)
        assertEquals("acos", key(page, "cos").longPress?.label)
        assertEquals("atan", key(page, "tan").longPress?.label)
        assertEquals("lg", key(page, "ln").longPress?.label)
        assertEquals("Log10", key(page, "ln").longPress?.payload)
        assertEquals("ⁿ√", key(page, "√").longPress?.label)
        assertEquals("e", key(page, "π").longPress?.label)
        assertEquals("Π", key(page, "Σ").longPress?.label)
    }

    @Test
    fun matrixAndStandaloneEKeysRemovedBracesAdded() {
        val keys = allKeys()
        assertFalse("矩阵键必须删除", keys.any { it.label == "矩阵" })
        assertFalse("独立 e 键必须删除", keys.any { it.label == "e" && it.action == KeyAction.CHAR })
        assertTrue("{ 键必须存在", keys.any { it.label == "{" && it.payload == "{" })
        assertTrue("} 键必须存在", keys.any { it.label == "}" && it.payload == "}" })
        val pi = key(CalcKeypad.scientificPage, "π")
        assertEquals("π 长按仍是 e", "e", pi.longPress?.label)
        assertEquals("E", pi.longPress?.payload)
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
    fun actionPayloadMappingMatchesDesign() {
        val page = CalcKeypad.scientificPage
        assertEquals("Integrate", key(page, "∫").payload)
        assertEquals(KeyAction.BIG_OP, key(page, "∫").action)
        assertEquals("D", key(page, "dx").payload)
        assertEquals("Sum", key(page, "Σ").payload)
        assertEquals("Abs", key(page, "Abs.").payload)
        assertEquals("I", key(page, "i").payload)
        assertEquals("Pi", key(page, "π").payload)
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
    fun keypadMetricsMatchSpec() {
        assertEquals(6, KeypadSpec.KEY_CORNER_DP)
        assertEquals(3, KeypadSpec.KEY_GAP_DP)
        assertEquals(3, KeypadSpec.OUTER_PADDING_DP)
        assertEquals(1, KeypadSpec.KEY_STROKE_DP)
        assertEquals(48, KeypadSpec.KEY_MIN_TOUCH_DP)
    }
}
