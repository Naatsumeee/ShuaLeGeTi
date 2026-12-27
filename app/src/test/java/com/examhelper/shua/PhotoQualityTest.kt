package com.examhelper.shua

import com.examhelper.shua.ui.import_.PhotoQuality
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PhotoQualityTest {
    private fun page(degrees: Double, lines: Int = 6) = PhotoQuality.inspect(600,400,IntArray(240000) {
        val x = it%600
        val y = it/600 - ((x-300)*tan(Math.toRadians(degrees))).roundToInt()
        if (y in 50 until 50+lines*45 && (y-50)%45 < 9 && x%14 < 8) 0 else 0xffffff
    })
    @Test fun detectsBothDirections() {
        for (d in listOf(-3.0,0.0,2.5)) assertEquals(d,page(d).degrees.toDouble(),.25)
    }
    @Test fun leavesSparseAndWhitePagesAlone() {
        assertEquals(0f,page(3.0,1).degrees)
        assertTrue(page(0.0,0).warning.contains("过曝"))
    }
}
