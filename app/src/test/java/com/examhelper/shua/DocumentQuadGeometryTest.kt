package com.examhelper.shua

import com.examhelper.shua.data.ingest.DocumentQuadGeometry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentQuadGeometryTest {

    @Test
    fun orderAndClamp_sortsShuffledCornersAndClamps() {
        val shuffled = floatArrayOf(
            0.9f, 0.9f,   // BR
            0.1f, -0.2f,  // TL -> clamped to 0.1, 0.0
            0.1f, 0.85f,  // BL
            1.3f, 0.1f    // TR -> clamped to 1.0, 0.1
        )
        val ordered = DocumentQuadGeometry.orderAndClamp(shuffled)
        assertArrayEquals(
            floatArrayOf(0.1f, 0.0f, 1.0f, 0.1f, 0.9f, 0.9f, 0.1f, 0.85f),
            ordered,
            1e-4f
        )
    }

    @Test
    fun isNearFullFrame_detectsFullAndCroppedQuads() {
        assertTrue(DocumentQuadGeometry.isNearFullFrame(null))
        assertTrue(DocumentQuadGeometry.isNearFullFrame(DocumentQuadGeometry.FULL_QUAD))
        assertFalse(DocumentQuadGeometry.isNearFullFrame(floatArrayOf(0.1f, 0.1f, 0.9f, 0.1f, 0.9f, 0.9f, 0.1f, 0.9f)))
    }

    @Test
    fun targetSize_respectsRotationAndMaxSideCap() {
        val (wRot, hRot) = DocumentQuadGeometry.targetSize(
            srcWidth = 4000,
            srcHeight = 3000,
            rotationDeg = 90,
            quad = null,
            maxSide = 2200
        )
        assertEquals(1650, wRot)
        assertEquals(2200, hRot)

        val quad = floatArrayOf(0.1f, 0.2f, 0.9f, 0.2f, 0.9f, 0.7f, 0.1f, 0.7f)
        val (qw, qh) = DocumentQuadGeometry.targetSize(
            srcWidth = 1000,
            srcHeight = 1000,
            rotationDeg = 0,
            quad = quad,
            maxSide = 2200
        )
        assertEquals(800, qw)
        assertEquals(500, qh)
    }

    @Test
    fun rotate90Cw_fourTimesReturnsOriginalQuad() {
        val original = floatArrayOf(0.1f, 0.2f, 0.8f, 0.2f, 0.8f, 0.6f, 0.1f, 0.6f)
        var cur = original
        repeat(4) { cur = DocumentQuadGeometry.rotate90Cw(cur) }
        assertArrayEquals(original, cur, 1e-4f)
    }

    @Test
    fun computeInSampleSize_keepsAtLeastTargetMaxSide() {
        assertEquals(1, DocumentQuadGeometry.computeInSampleSize(4000, 3000, 3000))
        assertEquals(2, DocumentQuadGeometry.computeInSampleSize(4000, 3000, 1500))
        assertEquals(2, DocumentQuadGeometry.computeInSampleSize(4000, 3000, 2000))
        assertEquals(1, DocumentQuadGeometry.computeInSampleSize(800, 600, 2400))
    }

    @Test
    fun pdfPageSizePt_scalesPortraitAndLandscapeProportionally() {
        assertEquals(595 to 842, DocumentQuadGeometry.pdfPageSizePt(1000, 1415))
        assertEquals(842 to 595, DocumentQuadGeometry.pdfPageSizePt(1415, 1000))
        assertEquals(842 to 200, DocumentQuadGeometry.pdfPageSizePt(1000, 100))
    }
}
