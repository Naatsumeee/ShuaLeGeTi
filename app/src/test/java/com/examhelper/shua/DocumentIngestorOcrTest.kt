package com.examhelper.shua

import android.graphics.Bitmap
import com.examhelper.shua.data.ocr.OcrPageResult
import com.examhelper.shua.data.ocr.OcrProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DocumentIngestorOcrTest {
    @Test fun buffersAreClearedAndOwnedByOneWorker() {
        val reader = com.examhelper.shua.data.ingest.DocumentIngestor(org.robolectric.RuntimeEnvironment.getApplication())
        val first = reader.pageBuffer(64,90,null)
        first.eraseColor(android.graphics.Color.BLACK)
        val next = reader.pageBuffer(64,90,first)
        org.junit.Assert.assertSame(first,next)
        assertEquals(android.graphics.Color.WHITE,next.getPixel(12,34))
        val rotated = reader.pageBuffer(90,64,next)
        assertTrue(next.isRecycled)
        assertEquals(90,rotated.width)
        rotated.recycle()
    }


    @Test
    fun `OcrProvider 默认 detectOrientation 为 true 且支持显式关闭`() {
        val recorded = mutableListOf<Boolean>()
        val fake = object : OcrProvider {
            override suspend fun recognize(bitmap: Bitmap, detectOrientation: Boolean): OcrPageResult {
                recorded += detectOrientation
                return OcrPageResult(text = "ok", blocks = emptyList(), pageWidth = 100, pageHeight = 100)
            }
        }
        val dummyBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        kotlinx.coroutines.runBlocking {
            fake.recognize(dummyBitmap)
            fake.recognize(dummyBitmap, detectOrientation = false)
        }
        assertEquals(listOf(true, false), recorded)
        assertTrue(recorded.first())
        assertFalse(recorded.last())
    }
}
