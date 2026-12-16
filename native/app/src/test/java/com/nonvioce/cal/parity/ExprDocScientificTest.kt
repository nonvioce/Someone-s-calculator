package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator

/** 批次 10：E 键科学计数法的 ExprDoc 行为（纯 JVM，不进 Dart golden）。 */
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
        assertEquals("E", SymjaSerializer.serializeSeq(doc.root))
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
    fun scientificLiteralParsesAsNumberInRealSymja() {
        val doc = ExprDoc()
        doc.insertChar("2")
        doc.insertScientificMarker()
        doc.insertChar("3")
        val raw = SymjaSerializer.serializeSeq(doc.root)
        assertEquals("2E3", raw)
        // Symja 把裸 2E3 当 2*e3；送进内核前必须改写为 Mathematica 科学计数法。
        val normalized = SymjaScientific.normalize(raw)
        assertEquals("2*^3", normalized)
        val evaluator = ExprEvaluator(false, 100.toShort())
        val v1 = evaluator.evaluate(normalized)
        assertEquals("$raw 归一化后应求值为 2000（实际 $v1）", 2000.0, v1.evalf(), 1e-9)

        val doc2 = ExprDoc()
        doc2.insertChar("1.5")
        doc2.insertScientificMarker()
        doc2.insertChar("-")
        doc2.insertChar("4")
        val raw2 = SymjaSerializer.serializeSeq(doc2.root)
        assertEquals("1.5E-4", raw2)
        val normalized2 = SymjaScientific.normalize(raw2)
        assertEquals("1.5*^-4", normalized2)
        val v2 = evaluator.evaluate(normalized2)
        assertEquals("$raw2 归一化后应求值为 0.00015（实际 $v2）", 0.00015, v2.evalf(), 1e-12)

        // 不误伤独立的 E 常量 / 标识符。
        assertEquals("2*E^3", SymjaScientific.normalize("2*E^3"))
        assertEquals("x2E3", SymjaScientific.normalize("x2E3"))
    }
}
