package com.examhelper.shua

import com.examhelper.shua.data.ocr.*
import com.examhelper.shua.data.parse.*
import org.junit.Assert.*
import org.junit.Test

class OcrMixedPageTest {
    private fun b(t:String,x:Int,y:Int,w:Int=90) = OcrBlock(t,Box(x,y,x+w,y+18))

    @Test fun twoColumnSectionBetweenFullWidthRows() {
        val blocks = listOf(b("1. 首题",50,20,520),b("A. 甲",50,50),b("B. 乙",280,50),b("C. 丙",510,50),b("D. 丁",740,50),
            b("2. 左上",50,100,340),b("3. 左下",50,160,340),
            b("4. 右上",540,100,340),b("5. 右下",540,160,340),
            b("共用材料",50,240,820),b("6. 底部",50,280,500),
            b("A. 甲",50,310),b("B. 乙",280,310),b("C. 丙",510,310),b("D. 丁",740,310))
        val expected=blocks.joinToString("\n"){it.text}
        for (layout in listOf(PageLayout.NONE,PageLayout.NONE.copy(analyzed=true,columnCuts=listOf(490)),
            PageLayout.NONE.copy(analyzed=true))) {
            assertEquals(expected,MlKitOcrEngine.rebuildReadingOrder(blocks.reversed(),1000,layout))
        }
    }

    @Test fun horizontalAndVerticalGrids() {
        val text="题号 1 2 3 4\n答案 A B CD E\n题号 | 答案\n5 | D\n6 | A"
        assertEquals(listOf(1 to "A",2 to "B",3 to "CD",4 to "E",5 to "D",6 to "A"),AnswerSheet.parse(text))
        assertEquals(listOf(7 to "A",8 to "C",9 to "B"),AnswerSheet.parse("题号：7 8 9\n答案：ACB"))
    }

    @Test fun neverShiftPartialRows() {
        for(text in listOf("题号 1 2 3 4\n答案 A B D","题号 1 3 4\n答案 A B D","题号 答案\n1 A\n3 D"))
            assertEquals(text,AnswerGrid.normalize(text))
    }

    @Test fun gridCellsRemainPairedEvenWithFalseGutter() {
        val blocks=listOf(b("参考答案",50,30),b("题号",50,80),b("1",200,80),b("2",400,80),b("3",600,80),
            b("答案",50,115),b("B",200,115),b("D",400,115),b("C",600,115))
        val text=MlKitOcrEngine.rebuildReadingOrder(blocks.shuffled(),1000,
            PageLayout.NONE.copy(columnCuts=listOf(500),analyzed=true))
        assertEquals(listOf(1 to "B",2 to "D",3 to "C"),AnswerSheet.parseAllRegions(text))
    }
}
