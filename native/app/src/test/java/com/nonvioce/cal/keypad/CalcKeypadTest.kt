package com.nonvioce.cal.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键位结构的纯 JVM 回归：8 行 × 5 列、shift 层不跨键错位、四层角色都有键。
 * 手感（长按/滑选）不在本批，交给后续批次的 instrumentation / 人工验收。
 */
class CalcKeypadTest {

    @Test
    fun rowsAreEightByFive() {
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    @Test
    fun everyShiftedKeyKeepsItsOwner() {
        for ((r, row) in CalcKeypad.rows.withIndex()) {
            for ((c, key) in row.withIndex()) {
                key.shifted?.let {
                    assertTrue(
                        "第 ${r + 1} 行第 ${c + 1} 列的 shift 层不应有自己的 shift",
                        it.shifted == null,
                    )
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
}
