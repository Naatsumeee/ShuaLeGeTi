package com.examhelper.shua

import com.examhelper.shua.data.ocr.*
import org.junit.Assert.*
import org.junit.Test

class LocalLineRepairTest {
    private fun review(a:String,b:String)=LineReview.check(a,b,FloatArray(b.length){.97f})

    @Test fun unitAndRestorationBoundaries() {
        assertEquals("36.8℃ / 37℃ / 38℃", FormulaGuard.normalize("36.8°℃ / 37°°C / 38°C"))
        assertEquals("37C 37°F 37°Ca", FormulaGuard.normalize("37C 37°F 37°Ca"))
        assertFalse(LocalLineRepair.critical("37°℃", "37℃"))
        assertTrue(LocalLineRepair.critical("37℃", "37C"))
        assertTrue(LocalLineRepair.critical("1μg", "1mg"))
        assertTrue(LocalLineRepair.hasDisagreement("剂量3mg","剂量5mg",1))
        assertTrue(LocalLineRepair.hasDisagreement("可用","禁用",2))
        val old = "若×+7=42，则×的值"
        val fixed = "若x+7=42，则x的值"
        assertFalse(LocalLineRepair.unresolvedKey(old, fixed, review(old, fixed)))
        assertTrue(LocalLineRepair.unresolvedKey("若可用", "若不可用", review("若可用","若不可用")))
        assertTrue(LocalLineRepair.unresolvedKey("3×4", "3x4", review("3×4","3x4")))
    }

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

    @Test fun pairedSuffixesNeedPixelConfirmation() {
        val group="A.45厘米\nB.48厘\nC.50厘米\nD.51厘"
        assertEquals(setOf("B.48厘","D.51厘"),LocalLineRepair.missingUnits(group).keys)
        assertTrue(LocalLineRepair.missingUnits(group.replace("51厘","51米")).isEmpty())
    }

    @Test fun repeatedDigitIsOnlyAWarning() {
        val risk=mutableSetOf<String>()
        assertTrue(LocalLineRepair.missingUnits("A.112支\nB.115支\nC.11支\nD.113支",risk).isEmpty())
        assertEquals(setOf("C.11支"),risk)
        assertTrue(LocalLineRepair.critical("正确","不正确"))
        assertTrue(LocalLineRepair.critical("0.01","0.1"))
        assertFalse(LocalLineRepair.critical("２厘米","2厘"))
        assertFalse(LocalLineRepair.critical("11支",""))
    }
}
