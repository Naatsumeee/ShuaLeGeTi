package com.examhelper.shua

import com.examhelper.shua.data.parse.ChunkPlanner
import com.examhelper.shua.data.parse.HeadingClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeBankChapterRegressionTest {

    @Test
    fun unifyChapterNames_doesNotMergeNonAdjacentChaptersWithSharedKeyword() {
        val chapters = listOf(
            "第二章 资本主义",
            "第六章 资本主义的发展及其趋势",
            "第三章 流行病学",
            "第十四章 传染病流行病学"
        )
        assertTrue(HeadingClassifier.unifyChapterNames(chapters).isEmpty())
    }

    @Test
    fun sectionOf_doesNotLoseContextWhenSingleChapterExceeds200Lines() {
        val text = buildString {
            appendLine("第十章 社会主义建设")
            repeat(80) { i ->
                appendLine("${i + 1}. 关于第十章的第 ${i + 1} 道题目题干，长度足够触发多个分块。")
                appendLine("A. 选项甲")
                appendLine("B. 选项乙")
                appendLine("C. 选项丙")
            }
        }
        val chunks = ChunkPlanner.plan(text, size = 1200)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.section == "第十章 社会主义建设" })
    }

    @Test
    fun resolveChapter_preservesUnnumberedNewChapterInsteadOfOverwritingWithPrevious() {
        val resolved = ChunkPlanner.resolveChapter(
            section = "第五章 队列研究",
            parsed = "生态学研究"
        )
        assertEquals("生态学研究", resolved)
    }
}
