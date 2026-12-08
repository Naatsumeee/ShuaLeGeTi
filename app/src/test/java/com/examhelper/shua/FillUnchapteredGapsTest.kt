package com.examhelper.shua

import com.examhelper.shua.data.parse.HeadingClassifier
import org.junit.Assert.assertEquals
import org.junit.Test

class FillUnchapteredGapsTest {

    @Test
    fun consecutiveChapters_mergesGapIntoPreviousChapter() {
        val input = listOf("第五章 呼吸", null, null, "第六章 消化")
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf("第五章 呼吸", "第五章 呼吸", "第五章 呼吸", "第六章 消化"), actual)
    }

    @Test
    fun nonConsecutiveChapters_createsNextSequentialChapter() {
        val input = listOf("第五章 呼吸", null, "第七章 循环")
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf("第五章 呼吸", "第六章", "第七章 循环"), actual)
    }

    @Test
    fun multiChapterGap_createsSequentialNextChapter() {
        val input = listOf("第五章 呼吸", null, null, "第八章 泌尿")
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf("第五章 呼吸", "第六章", "第六章", "第八章 泌尿"), actual)
    }

    @Test
    fun leadingAndTrailingGaps_mergeIntoAdjacentChapters() {
        val input = listOf(null, "第一章 绪论", "第二章 细胞", null)
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf("第一章 绪论", "第一章 绪论", "第二章 细胞", "第二章 细胞"), actual)
    }

    @Test
    fun allUnchaptered_staysUnchanged() {
        val input = listOf<String?>(null, "  ", null)
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf<String?>(null, null, null), actual)
    }

    @Test
    fun unnumberedChapters_mergesGapIntoPrevious() {
        val input = listOf("绪论", null, "细胞生物学")
        val actual = HeadingClassifier.fillUnchapteredGaps(input)
        assertEquals(listOf("绪论", "绪论", "细胞生物学"), actual)
    }
}
