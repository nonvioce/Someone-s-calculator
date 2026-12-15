package com.nonvioce.cal.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键面结构的纯 JVM 回归（批次 9b 更新）：
 * 8 行 × 5 列、分页（基本/科学）、右侧运算符列、shift 层不跨键错位、四层角色都有键。
 * 说明：批次 0 的既有断言全部保留；行/列断言现在通过 [CalcKeypad.validate] 覆盖所有页，
 * shift 层断言扩展到所有页，新增分页集合、键 id 唯一、⇧ 一次生效等断言。
 * 手感（长按/滑选）仍在 instrumentation / 人工验收。
 */
class CalcKeypadTest {

    @Test
    fun rowsAreEightByFive() {
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    @Test
    fun everyShiftedKeyKeepsItsOwner() {
        for (page in CalcKeypad.pages) {
            for ((r, row) in page.rows.withIndex()) {
                for ((c, key) in row.withIndex()) {
                    key.shifted?.let {
                        assertTrue(
                            "页 ${page.id} 第 ${r + 1} 行第 ${c + 1} 列 ${key.label} 的 shift 层不应有自己的 shift",
                            it.shifted == null,
                        )
                        assertTrue(
                            "页 ${page.id} 第 ${r + 1} 行第 ${c + 1} 列 ${key.label} 的 shift 层标签不能为空",
                            it.label.isNotBlank(),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun roleTiersAreAllPresent() {
        val roles = CalcKeypad.rows.flatten().map { it.role }.toSet()
        assertEquals(
            setOf(KeyRole.NUMBER, KeyRole.OPERATOR, KeyRole.FUNCTION, KeyRole.ACCENT),
            roles,
        )
    }

    @Test
    fun commitIsTheOnlyAccentKey() {
        val accents = CalcKeypad.rows.flatten().filter { it.role == KeyRole.ACCENT }
        assertEquals(1, accents.size)
        assertEquals(KeyAction.COMMIT, accents.single().action)
    }

    @Test
    fun numericPadIsNineDigitsPlusDecimal() {
        val labels = CalcKeypad.rows.flatten().map { it.label }
        for (d in 0..9) assertTrue("缺少数字 $d", labels.contains(d.toString()))
        assertTrue(labels.contains("."))
        assertTrue(labels.contains("⇧"))
        assertTrue(labels.contains("⌫"))
        assertTrue(labels.contains("CLR"))
    }

    @Test
    fun pagesAreAtLeastTwoAndNonEmpty() {
        assertTrue("至少需要基本/科学两个键面", CalcKeypad.pages.size >= 2)
        assertTrue(CalcKeypad.pages.all { it.id.isNotBlank() && it.title.isNotBlank() })
        assertTrue(CalcKeypad.pages.all { page -> page.rows.flatten().isNotEmpty() })
        assertEquals(listOf("基本", "科学"), CalcKeypad.pages.map { it.title })
    }

    @Test
    fun everyPageIsEightByFiveWithUniqueKeyIds() {
        for (page in CalcKeypad.pages) {
            assertEquals("页 ${page.id} 行数", KeypadSpec.ROWS, page.rows.size)
            assertTrue("页 ${page.id} 每行都应是 ${KeypadSpec.COLUMNS} 列", page.rows.all { it.size == KeypadSpec.COLUMNS })
            val keys = page.rows.flatten()
            assertEquals(KeypadSpec.ROWS * KeypadSpec.COLUMNS, keys.size)
            val ids = keys.map { it.id }
            assertEquals("页 ${page.id} 键 id 不能重复", ids.size, ids.toSet().size)
            assertEquals("页 ${page.id} 键标签不能重复", keys.size, keys.map { it.label }.toSet().size)
        }
    }

    @Test
    fun everyPageHasSingleCommitAccent() {
        for (page in CalcKeypad.pages) {
            val accents = page.rows.flatten().filter { it.role == KeyRole.ACCENT }
            assertEquals("页 ${page.id} 只能有一个强调键", 1, accents.size)
            assertEquals(KeyAction.COMMIT, accents.single().action)
            assertEquals("✓", accents.single().label)
        }
    }

    @Test
    fun basicPageSplitsNumericPadAndRightOperatorColumn() {
        val rows = CalcKeypad.basicRows
        // 右侧第 5 列：R1 ⌫、R2 CLR、R3–R6 ÷ × − +、R8 ✓（学 HiPER）。
        assertEquals("⌫", rows[0][4].label)
        assertEquals("CLR", rows[1][4].label)
        assertEquals(listOf("÷", "×", "−", "+"), listOf(rows[2][4].label, rows[3][4].label, rows[4][4].label, rows[5][4].label))
        assertEquals("✓", rows[7][4].label)
        // 左侧 3 列数字区 7-8-9 / 4-5-6 / 1-2-3，底行 0 与小数点。
        assertEquals(listOf("7", "8", "9"), rows[2].take(3).map { it.label })
        assertEquals(listOf("4", "5", "6"), rows[3].take(3).map { it.label })
        assertEquals(listOf("1", "2", "3"), rows[4].take(3).map { it.label })
        assertEquals(listOf("0", "."), rows[5].take(2).map { it.label })
        // 数字键全部是 NUMBER 角色，运算符列是 OPERATOR 角色。
        for (r in 2..5) for (c in 0..2) assertEquals(KeyRole.NUMBER, rows[r][c].role)
        for (r in 2..5) assertEquals(KeyRole.OPERATOR, rows[r][4].role)
    }

    @Test
    fun scientificPageCarriesScientificFunctions() {
        val labels = CalcKeypad.scientificRows.flatten().map { it.label }
        for (label in listOf("Σ", "d/dx", "lim", "solve", "sin", "cos", "tan", "ln", "C", "Sinh", "Cosh", "Tanh", "Exp", "|x|")) {
            assertTrue("科学页缺少 $label", labels.contains(label))
        }
        val shifted = CalcKeypad.scientificRows.flatten().mapNotNull { it.shifted?.label }
        for (label in listOf("∏", "∫", "nsolve", "asin", "acos", "atan", "lg", "P")) {
            assertTrue("科学页 shift 层缺少 $label", shifted.contains(label))
        }
    }

    @Test
    fun shiftLayerIsOneShot() {
        val state = KeypadState(CalcKeypad.pages)
        val sin = CalcKeypad.scientificRows[1][0]
        assertEquals("sin", state.effective(sin).label)
        state.toggleShift()
        assertTrue(state.shiftOn)
        assertEquals("asin", state.effective(sin).label)
        state.consumeShift()
        assertFalse(state.shiftOn)
        assertEquals("sin", state.effective(sin).label)
    }

    @Test
    fun pageSwitchResetsShiftAndClampsIndex() {
        val state = KeypadState(CalcKeypad.pages)
        assertEquals(0, state.pageIndex)
        state.toggleShift()
        assertTrue(state.shiftOn)
        state.selectPage(1)
        assertEquals(1, state.pageIndex)
        assertEquals("scientific", state.page.id)
        assertFalse("切页必须清掉 ⇧，避免跨页错层", state.shiftOn)
        state.selectPage(99)
        assertEquals(CalcKeypad.pages.lastIndex, state.pageIndex)
        state.selectPage(-5)
        assertEquals(0, state.pageIndex)
    }

    @Test
    fun keypadMetricsMeetTouchTargetAndReferenceSpacing() {
        assertTrue("键帽触控目标必须 ≥48dp", KeypadSpec.KEY_MIN_TOUCH_DP >= 48)
        assertTrue("分页标签高度必须 ≥48dp", KeypadSpec.TAB_HEIGHT_DP >= 48)
        assertEquals(6, KeypadSpec.KEY_CORNER_DP)
        assertEquals(6, KeypadSpec.KEY_GAP_DP)
        assertEquals(5, KeypadSpec.COLUMNS)
        assertEquals(8, KeypadSpec.ROWS)
    }
}
