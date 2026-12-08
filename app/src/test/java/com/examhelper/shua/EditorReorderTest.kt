package com.examhelper.shua

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.ui.editor.computeDragReorderQuestion
import com.examhelper.shua.ui.editor.computeMoveQuestionsAfterBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorReorderTest {

    private fun q(id: Long, chapter: String?): Question = Question(
        id = id,
        bankId = 1L,
        orderInBank = id.toInt() - 1,
        chapter = chapter,
        type = QuestionType.SINGLE,
        stem = "题$id"
    )

    @Test
    fun moveQuestionsAfterBlock_renameToTarget_mergesIntoTargetChapter() {
        val list = listOf(
            q(1, "第一章"),
            q(2, "第一章"),
            q(3, "第二章"),
            q(4, "第一章(补充)")
        )
        val result = computeMoveQuestionsAfterBlock(
            questions = list,
            selectedIds = setOf(4L),
            targetBlockIndex = 0,
            renameToTarget = true
        )
        assertEquals(listOf(1L, 2L, 4L, 3L), result.map { it.id })
        assertEquals(listOf("第一章", "第一章", "第一章", "第二章"), result.map { it.chapter })
    }

    @Test
    fun moveQuestionsAfterBlock_keepOriginalChapter_preservesChapterName() {
        val list = listOf(
            q(1, "第一章"),
            q(2, "第二章"),
            q(3, "第三章")
        )
        val result = computeMoveQuestionsAfterBlock(
            questions = list,
            selectedIds = setOf(3L),
            targetBlockIndex = 0,
            renameToTarget = false
        )
        assertEquals(listOf(1L, 3L, 2L), result.map { it.id })
        assertEquals(listOf("第一章", "第三章", "第二章"), result.map { it.chapter })
    }

    @Test
    fun moveQuestionsAfterBlock_toFront_placesSelectedFirst() {
        val list = listOf(
            q(1, "第一章"),
            q(2, "第二章"),
            q(3, "第二章")
        )
        val result = computeMoveQuestionsAfterBlock(
            questions = list,
            selectedIds = setOf(2L, 3L),
            targetBlockIndex = null,
            renameToTarget = true
        )
        assertEquals(listOf(2L, 3L, 1L), result.map { it.id })
    }

    @Test
    fun dragReorderQuestion_crossChapter_adoptsDestinationChapter() {
        val list = listOf(
            q(1, "第一章"),
            q(2, "第一章"),
            q(3, "第二章")
        )
        val movedDown = computeDragReorderQuestion(list, fromIndex = 1, toIndex = 2)
        assertEquals(listOf(1L, 3L, 2L), movedDown.map { it.id })
        assertEquals("第二章", movedDown[2].chapter)

        val movedToTop = computeDragReorderQuestion(movedDown, fromIndex = 2, toIndex = 0)
        assertEquals(listOf(2L, 1L, 3L), movedToTop.map { it.id })
        assertEquals("第一章", movedToTop[0].chapter)
    }
}
