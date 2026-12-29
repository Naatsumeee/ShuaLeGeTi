package com.examhelper.shua

import com.examhelper.shua.data.ocr.*
import org.junit.Assert.*
import org.junit.Test

class LineReviewTest {
    private fun compare(a:String,b:String) = LineReview.check(a,b,FloatArray(b.length){.98f})

    @Test fun recoversSkippedGlyphsEvenWhenOriginalReadWasConfident() {
        val complete="6.列车每小时行驶38千米，4小时行驶多少千米？"
        val result=compare("6．列每时驶38千，4时驶多少千？",complete)
        assertTrue(result.restored)
        assertEquals(complete,result.text)
        assertFalse(result.uncertain)
    }

    @Test fun neverSubstitutesDigitsOrAnswerLetters() {
        for ((a,b) in listOf("每盒装6笔" to "每盒装8支笔","答案：A" to "答案：B",
            "取走11本" to "取走1本","血红蛋白 Hb" to "血红蛋白 HCT","每盒装6笔" to "每盒装16支笔")) {
            val result=compare(a,b)
            assertEquals(a,result.text)
            assertTrue(result.uncertain)
        }
    }

    @Test fun uncertainInsertionsKeepOriginal() {
        val result=LineReview.check("每盒装6笔","每盒装6支笔",FloatArray(6){if(it==4).4f else .99f})
        assertEquals("每盒装6笔",result.text)
        assertTrue(result.uncertain)
    }

    @Test fun variableNeedsCorroborationAndContext() {
        val a="若x+9=47，则×的值是多少？"
        val b="若x+9=47，则x的值是多少？"
        assertEquals(b,compare(a,b).text)
        assertEquals("计算3×4",compare("计算3×4","计算3x4").text)
        assertEquals(a,compare(a,"").text)
    }

    @Test fun marginalSingleInsertionNeedsStrongAnchorsAndReview() {
        val a="下列哪项符合要求"
        val b="下列哪项不符合要求"
        val scores=FloatArray(b.length){.99f}
        scores[4]=.55f
        assertEquals(LineReview(b,true,true),LineReview.check(a,b,scores))
        scores[3]=.85f
        assertEquals(LineReview(a,false,true),LineReview.check(a,b,scores))
    }

    @Test fun weakCropDoesNotPromoteCleanProseToSevere() {
        assertFalse(compare("整理书架时，清点数量。","整理书架时.清点数量").uncertain)
        assertTrue(compare("温度为3.5度","温度为35度").uncertain)
        fun weak(a:String,b:String) = LineReview.weakAlternative(a,FloatArray(a.length){.99f},b,FloatArray(b.length){.62f})
        assertTrue(weak("所有新收到的图书","所有新收到的图"))
        assertFalse(weak("所有新收到的图书","所有未收到的图书"))
        assertFalse(weak("共有一百件图书21本","共有一百件图书21册"))
        val soft=OcrBlock("图书",null,disputed=true,weakAlternative=true)
        val hard=soft.copy(weakAlternative=false)
        assertFalse(PageRules.conflict(List(10){soft}).startsWith("!"))
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(List(3){hard} + List(7){soft})))
        val notice=PageRules.conflict(List(9){soft} + soft.copy(critical=true))
        assertTrue(notice.startsWith("!"))
        assertFalse(PageRules.pauseDispatch(notice))
    }

    @Test fun crossCheckNeedsSameLineAndExactSensitiveTokens() {
        val row = Box(10,100,510,140)
        val block = OcrBlock("1. 不少于 3.5 毫克",row,disputed=true,critical=true)
        fun match(s:String, box:Box=row) = PageRules.corroborated(block,listOf(OcrBlock(s,box)))
        assertTrue(match("1．不少于3.5毫克"))
        assertFalse(match("1. 少于 3.5 毫克"))
        assertFalse(match("1. 不少于 35 毫克"))
        assertFalse(match("1. 不少于 3.5 克"))
        assertFalse(match(block.text, Box(10,160,510,200)))
        assertFalse(match(block.text, Box(550,100,1050,140)))
        val repaired = block.copy(restored = true)
        assertFalse(PageRules.corroborated(repaired, listOf(block)))
        assertFalse(PageRules.corroborated(repaired, listOf(repaired)))
        assertTrue(PageRules.corroborated(repaired, listOf(OcrBlock(block.text, row))))
        assertFalse(PageRules.corroborated(repaired, listOf(OcrBlock("1. 不少于 35 毫克", row))))
        assertTrue(PageRules.corroborated(block,listOf(
            OcrBlock("3.5 毫克", Box(260,100,510,140)), OcrBlock("1．不少于",Box(10,100,250,140)))))
    }

    @Test fun punctuationDoesNotTriggerRepair() {
        assertEquals(LineReview("1．单选题？"),compare("1．单选题？","1. 单选题?"))
    }
}
