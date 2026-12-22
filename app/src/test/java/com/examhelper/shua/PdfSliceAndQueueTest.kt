package com.examhelper.shua

import com.examhelper.shua.data.ingest.DocumentIngestor
import com.examhelper.shua.data.ingest.OrderedPageAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSliceAndQueueTest {

    @Test
    fun `computePdfPageSlices splits halves below 200 and caps at 80 for 200+`() {
        assertEquals(listOf(1..120), DocumentIngestor.computePdfPageSlices(120))
        assertEquals(listOf(1..61, 62..121), DocumentIngestor.computePdfPageSlices(121))
        assertEquals(listOf(1..75, 76..150), DocumentIngestor.computePdfPageSlices(150))
        assertEquals(listOf(1..100, 101..199), DocumentIngestor.computePdfPageSlices(199))

        val s200 = DocumentIngestor.computePdfPageSlices(200)
        assertEquals(3, s200.size)
        assertTrue(s200.all { it.count() <= 80 })
        assertEquals(1, s200.first().first)
        assertEquals(200, s200.last().last)

        val s400 = DocumentIngestor.computePdfPageSlices(400)
        assertEquals(5, s400.size)
        assertTrue(s400.all { it.count() <= 80 })
        assertEquals(400, s400.sumOf { it.count() })
    }

    @Test
    fun `orderedPageAccumulator emits contiguous incremental deltas without gaps`() {
        val acc = OrderedPageAccumulator(firstPage = 1, prefix = "")
        // Out-of-order page 2 holds until page 1 arrives
        assertNull(acc.putDelta(2, "第二页"))
        val flushed = acc.putDelta(1, "第一页")!!
        assertEquals(2, flushed.first)
        assertTrue(flushed.second.contains("[[PG:1]]"))
        assertTrue(flushed.second.contains("[[PG:2]]"))
        assertTrue(flushed.second.indexOf("[[PG:1]]") < flushed.second.indexOf("[[PG:2]]"))

        val f3 = acc.putDelta(3, "第三页")!!
        assertEquals(3, f3.first)
        // Delta contains only page 3, not pages 1/2 again
        assertTrue(f3.second.contains("[[PG:3]]"))
        assertTrue(!f3.second.contains("[[PG:1]]"))
    }
}
