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

    @Test fun clippedQuestionIdNeedsFullHdEvidence() {
        fun clipped(full: String, short: String) = LocalLineRepair.clippedAlternative(
            full, short, FloatArray(full.length) { .98f }, FloatArray(short.length) { .5f })
        val text = "12.下列哪项不正确"
        assertTrue(clipped(text, text.drop(3)))
        assertFalse(clipped(text, text.replace("不", "")))
        assertFalse(clipped("12.下列剂量为35mg", "下列剂量为3mg"))
        val row = OcrBlock(text, null, critical = true, clippedNumber = true)
        assertTrue(LocalLineRepair.hdConfirms(row, text, FloatArray(text.length) { .96f }))
        assertFalse(LocalLineRepair.hdConfirms(row, text, FloatArray(text.length) { .46f }))
        assertFalse(LocalLineRepair.hdConfirms(row.copy(clippedNumber=false), text, FloatArray(text.length) { .96f }))
    }

    @Test fun independentProseCanDifferOnlyInPunctuation() {
        val box = Box(1,1,300,32)
        val block = OcrBlock("服药后，不能少于3.5mg", box, disputed=true, critical=true)
        fun matches(s:String) = PageRules.corroborated(block,listOf(OcrBlock(s,box)))
        assertTrue(matches("服药后不能少于3.5mg"))
        assertFalse(matches("服药后能少于3.5mg"))
        assertFalse(matches("服药后不能少于35mg"))
    }

    @Test fun onlyNotationWithIntactEvidenceCanSoftenAKey() {
        val a = "3．体温记录为36.8℃，较前升0.5℃，原体温是多少？"
        val b = "3.体温记录为36.8C，较前升高0.5C，原体温是多少"
        assertTrue(LocalLineRepair.notationOnly(a, b))
        for (bad in listOf(b.replace("36.8","368"), b.replace("升高","下降"), b.replace("升高","未升高"),
            b.replace("0.5C","0.5"), b.replace("0.5C","0.5F"))) {
            assertFalse(LocalLineRepair.notationOnly(a, bad))
        }
        assertFalse(LocalLineRepair.notationOnly(b, a))
        assertFalse(LocalLineRepair.notationOnly("A.37℃", "A.37C"))
        assertFalse(LocalLineRepair.notationOnly("若×+6= 38，则×的值是多少？","若x+6=38，则×的值是多少？"))
        assertFalse(LocalLineRepair.notationOnly("若×+6=38，则×的值是多少？","若x-6=38，则×的值是多少？"))
        assertFalse(LocalLineRepair.notationOnly("求3×4的值", "求3x4的值"))
        val block = OcrBlock(a, null, critical=true, disputed=true, notationOnly=true)
        assertTrue(PageRules.needsVerification(listOf(block)))
        assertFalse(PageRules.requiresReview(PageRules.conflict(listOf(block))))
        assertTrue(PageRules.pauseDispatch(PageRules.conflict(List(3) { block })))
        assertTrue(PageRules.requiresReview(PageRules.conflict(listOf(block, block.copy(notationOnly=false)))))
    }

    @Test fun variableNeedsAnActualReadAndMatchingEquation() {
        val raw = "4.若×+6= 42，则×的值是多少？"
        val alt = "4.若x+6=42，则×的值是多少？"
        assertEquals("4.若x+6= 42，则x的值是多少？", compare(raw, alt).text)
        assertEquals("若x+7=42，则x的值是多少？", compare("若x+7=42，则×的值是多少？",
            "若×+7=42，则×的值是多少？").text)
        for (other in listOf(raw, "", alt.replace("+", "-"), alt.replace("42", "43"),
            alt.replace("42", "4.2"), alt.replace("则", "则不"))) {
            assertEquals(raw, compare(raw, other).text)
        }
        assertEquals(raw, LineReview.check(raw, alt, FloatArray(alt.length) { .1f }).text)
        val risk = PageRules.conflict(listOf(OcrBlock(raw, null, restored=true, notationOnly=true)))
        assertTrue(PageRules.requiresReview(risk))
        assertFalse(PageRules.pauseDispatch(risk))
        assertFalse(LineReview.incompleteVariable("若3×4=12，则3×4的值是多少？"))
        assertFalse(LineReview.incompleteVariable("若x+6=42，则x的值是多少？"))
    }

    @Test fun headerPageNumberNeverHidesBodyNumbers() {
        val label = OcrBlock("模拟试卷 / exam_3 / 2",Box(120,90,350,116),critical=true,disputed=true)
        fun key(b:OcrBlock) = PageRules.requiresReview(PageRules.conflict(listOf(b),pageHeight=1500))
        assertFalse(key(label))
        assertTrue(key(label.copy(box=Box(120,700,350,726))))
        assertTrue(key(label.copy(text="答案 / exam_3 / 2")))
        assertTrue(key(label.copy(text="每日剂量 2mg / 3")))
    }

    @Test fun temperaturePunctuationOnlyAfterCompleteRetainedUnits() {
        val alt = "3.体温记录为36.8C，较前升高0.5C.原体温是多少？"
        val raw = "3.体温记录为36.8C，较前升0.5℃，原体温是多少？"
        assertFalse(LocalLineRepair.notationOnly(raw, alt))
        assertTrue(LocalLineRepair.notationOnly(FormulaGuard.normalize(raw), alt))
        assertFalse(LocalLineRepair.notationOnly(FormulaGuard.normalize(raw), alt.replace("0.5","05")))
        assertFalse(LocalLineRepair.notationOnly(FormulaGuard.normalize(raw), alt.replace("升","未升")))
    }

    @Test fun lostVerbInProhibitionStillWarnsWhenFooterIsDiscounted() {
        fun note(text:String) = PageRules.conflict(listOf(OcrBlock(text, null)))
        val risk = note("核对用药记录：不能于该患者的常规剂量范围。")
        assertTrue(PageRules.requiresReview(risk))
        assertFalse(PageRules.pauseDispatch(risk))
        assertFalse(PageRules.requiresReview(note("不能用于该患者")))
        assertFalse(PageRules.requiresReview(note("不得于今日提前交卷")))
    }

    @Test fun imprintNeedsGeometryAndMustNotMaskQuestionText() {
        val footer = OcrBlock("课程材料（非公开） / notes_1", Box(50,1920,580,1950), critical=true, disputed=true)
        fun priority(b:OcrBlock) = PageRules.requiresReview(PageRules.conflict(listOf(b), pageHeight=2000))
        assertFalse(priority(footer))
        assertTrue(priority(footer.copy(box=Box(50,300,580,330))))
        for (s in listOf("1.下列哪项不正确（单选） / test", "A.药物禁用（非处方） / test", "参考答案（多选） / ABC",
            "剂量为1.5mg（禁用） / note", "不能与食物同服")) assertTrue(priority(footer.copy(text=s)))
    }

    @Test fun punctuationDoesNotTriggerRepair() {
        assertEquals(LineReview("1．单选题？"),compare("1．单选题？","1. 单选题?"))
    }
}
