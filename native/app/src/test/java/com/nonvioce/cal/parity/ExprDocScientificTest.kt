package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Test

/** 批次 10/60：E 键科学计数法 ExprDoc 行为（纯逻辑，不依赖求值内核）。 */
class ExprDocScientificTest {

    @Test
    fun scientificMarkerJoinsNumberLiteral() {
        val doc = ExprDoc()
        doc.insertChar("2")
        doc.insertScientificMarker()
        doc.insertChar("3")
        assertEquals("2E3", SymjaSerializer.serializeSeq(doc.root))
    }

    @Test
    fun negativeExponentAndBackspaceStayInLiteral() {
        val doc = ExprDoc()
        doc.insertChar("1")
        doc.insertChar(".")
        doc.insertChar("5")
        doc.insertScientificMarker()
        doc.insertChar("-")
        doc.insertChar("4")
        assertEquals("1.5E-4", SymjaSerializer.serializeSeq(doc.root))
        doc.backspace()
        assertEquals("1.5E-", SymjaSerializer.serializeSeq(doc.root))
    }

    @Test
    fun scientificMarkerWithoutNumberStandsAlone() {
        val doc = ExprDoc()
        doc.insertScientificMarker()
        assertEquals("e", SymjaSerializer.serializeSeq(doc.root))
    }

    @Test
    fun matrixKeyInsertsTwoByTwoTemplateAtFirstElement() {
        val doc = ExprDoc()
        doc.makeMatrix2x2()
        assertEquals("{{1,2},{3,4}}", SymjaSerializer.serializeSeq(doc.root))
        assertEquals(listOf(SlotStep(0, 0), SlotStep(0, 0)), doc.cursor.steps)
        assertEquals(0, doc.cursor.offset)
    }

    @Test
    fun scientificLiteralNormalizesToGiacPowerOfTen() {
        assertEquals("2*10^(3)", SymjaScientific.normalize("2E3"))
        assertEquals("1.5*10^(-4)", SymjaScientific.normalize("1.5E-4"))
        // 不误伤独立的 E 常量 / 标识符。
        assertEquals("2*E^3", SymjaScientific.normalize("2*E^3"))
        assertEquals("x2E3", SymjaScientific.normalize("x2E3"))
    }
}
