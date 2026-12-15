package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Test

class ExprDocCodecTest {

    @Test
    fun roundTripsTreeCursorAndSelection() {
        val doc = ExprDoc()
        doc.insertChar("x")
        doc.insertChar("+")
        doc.makeFraction()
        doc.insertChar("1")
        doc.moveCursor(1)
        doc.insertChar("2")
        doc.selectNodeAt(SlotPath.ROOT, 0)
        val raw = ExprDocCodec.encode(doc)

        val restored = ExprDoc()
        ExprDocCodec.decodeInto(restored, raw)
        assertEquals(doc.toSymja(), restored.toSymja())
        assertEquals(doc.cursor, restored.cursor)
        assertEquals(doc.selection?.start, restored.selection?.start)
        assertEquals(doc.selection?.end, restored.selection?.end)
        assertEquals(doc.selection?.path, restored.selection?.path)
    }
}
