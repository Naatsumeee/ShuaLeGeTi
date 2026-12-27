package com.examhelper.shua

import com.examhelper.shua.data.ocr.*
import org.junit.Assert.*
import org.junit.Test

class LocalLineRepairTest {
    private fun review(a:String,b:String)=LineReview.check(a,b,FloatArray(b.length){.97f})

    @Test fun preservePunctuation() {
        assertEquals("每盒装十支笔，共有多少支笔？",review("每盒装十笔，共有多少笔？","每盒装十支笔.共有多少支笔").text)
        assertFalse(review("成本3，5元？","成本3.5元钱").restored)
        assertFalse(review("答案：B，正确？","答案：C.正确的").restored)
    }

    @Test fun requireVariableEvidence() {
        assertTrue(review("若×+7=95，则×的值","若x+7=95，则x的值").restored)
        assertFalse(review("3×4+7=95，则×的值","3x4+7=95，则x的值").restored)
    }

    @Test fun onlyUniqueUnambiguousGroups() {
        val group="A.11毫米\nB.9毫米\nC.10毫\nD.8毫米"
        assertEquals(mapOf("C.10毫" to "毫米"),LocalLineRepair.missingUnits(group))
        assertTrue(LocalLineRepair.missingUnits(group+"\nC.10毫").isEmpty())
        assertTrue(LocalLineRepair.missingUnits(group.replace("8毫米","8厘米")).isEmpty())
        assertTrue(LocalLineRepair.missingUnits(group.replace("B.","A.")).isEmpty())
    }

    @Test fun requireMatchingPixelsAndNumbers() {
        fun read(b:String,score:Float=.99f)=LocalLineRepair.confirm("C.10毫",b,FloatArray(b.length){score},"毫米")
        assertEquals("C.10毫米",read("C.10毫米")?.text)
        assertNull(read("C.10毫"))
        assertNull(read("C.11毫米"))
        assertNull(read("D.10毫米"))
        assertNull(read("C.10毫米",.4f))
    }
}
