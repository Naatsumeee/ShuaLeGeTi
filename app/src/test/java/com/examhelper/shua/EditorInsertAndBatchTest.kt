package com.examhelper.shua

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.repo.computeInsertedOrder
import com.examhelper.shua.ui.editor.buildChapterBlocks
import com.examhelper.shua.ui.editor.buildQuestionToListIndex
import com.examhelper.shua.ui.import_.stripChaptersForBatchInsert
import com.examhelper.shua.ui.import_.tryParsePastedJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorInsertAndBatchTest {

    @Test
    fun `computeInsertedOrder inserts at start middle end and clamps out of bounds`() {
        val base = listOf(10L, 20L, 30L)
        val add = listOf(101L, 102L)
        assertEquals(listOf(101L, 102L, 10L, 20L, 30L), computeInsertedOrder(base, add, 0))
        assertEquals(listOf(10L, 101L, 102L, 20L, 30L), computeInsertedOrder(base, add, 1))
        assertEquals(listOf(10L, 20L, 30L, 101L, 102L), computeInsertedOrder(base, add, 3))
        assertEquals(listOf(101L, 102L, 10L, 20L, 30L), computeInsertedOrder(base, add, -5))
        assertEquals(listOf(10L, 20L, 30L, 101L, 102L), computeInsertedOrder(base, add, 99))
    }

    @Test
    fun `stripChaptersForBatchInsert clears all chapters`() {
        val lines = listOf(
            ParsedLine(chunkIndex = 0, indexInChunk = 0, chapter = "第一章", stem = "题1"),
            ParsedLine(chunkIndex = 0, indexInChunk = 1, chapter = "第二章", stem = "题2"),
            ParsedLine(chunkIndex = 1, indexInChunk = 0, chapter = null, stem = "题3")
        )
        val cleaned = stripChaptersForBatchInsert(lines)
        assertEquals(3, cleaned.size)
        assertTrue(cleaned.all { it.chapter == null })
    }

    @Test
    fun `tryParsePastedJson recognizes json, code-fenced json, invalid json, and plain text`() {
        val plain = tryParsePastedJson("1. 下列哪项正确？\nA. 甲\nB. 乙\n答案：A")
        assertNull(plain)

        val arrayJson = tryParsePastedJson(
            """[{"stem":"测试题","options":[{"key":"A","text":"对"},{"key":"B","text":"错"}],"answer":"A"}]"""
        )
        assertNotNull(arrayJson)
        assertTrue(arrayJson!!.isSuccess)
        assertEquals(1, arrayJson.getOrThrow().questions.size)

        val fencedJson = tryParsePastedJson(
            """
            ```json
            {"name":"测试","questions":[{"stem":"围栏JSON","options":[{"key":"A","text":"1"}],"answer":"A"}]}
            ```
            """.trimIndent()
        )
        assertNotNull(fencedJson)
        assertTrue(fencedJson!!.isSuccess)
        assertEquals("围栏JSON", fencedJson.getOrThrow().questions.first().stem)

        val invalidJson = tryParsePastedJson("{bad json")
        assertNotNull(invalidJson)
        assertTrue(invalidJson!!.isFailure)
    }

    @Test
    fun `buildQuestionToListIndex matches activeBlocks size even after insertions`() {
        assertEquals(0, buildQuestionToListIndex(emptyList()).size)
        val qs = listOf(
            Question(id = 1, bankId = 1, orderInBank = 0, chapter = "第一章", type = QuestionType.SINGLE, stem = "1"),
            Question(id = 2, bankId = 1, orderInBank = 1, chapter = "第一章", type = QuestionType.SINGLE, stem = "2"),
            Question(id = 3, bankId = 1, orderInBank = 2, chapter = "第二章", type = QuestionType.SINGLE, stem = "3")
        )
        val blocks = buildChapterBlocks(qs)
        val indices = buildQuestionToListIndex(blocks)
        assertEquals(3, indices.size)
        // item 0=overview, 1=label, 2=block0 header, 3=q0, 4=q1, 5=block1 header, 6=q2
        assertEquals(listOf(3, 4, 6), indices.toList())
    }
}
