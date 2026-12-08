package com.examhelper.shua

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.generate.AnswerGenerator
import com.examhelper.shua.ui.study.isQuestionAnswerVerified
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JudgeAnswerMatchTest {

    private val judgeQuestion = Question(
        id = 1L,
        bankId = 1L,
        orderInBank = 0,
        type = QuestionType.JUDGE,
        stem = "地球是圆的。"
    )

    @Test
    fun answersMatch_judgeEquivalents_matchCorrectly() {
        assertTrue(AnswerGenerator.answersMatch("A", "对", QuestionType.JUDGE))
        assertTrue(AnswerGenerator.answersMatch("A", "正确", QuestionType.JUDGE))
        assertTrue(AnswerGenerator.answersMatch("A", "√", QuestionType.JUDGE))
        assertTrue(AnswerGenerator.answersMatch("B", "错", QuestionType.JUDGE))
        assertTrue(AnswerGenerator.answersMatch("B", "错误", QuestionType.JUDGE))
        assertTrue(AnswerGenerator.answersMatch("B", "×", QuestionType.JUDGE))
        assertFalse(AnswerGenerator.answersMatch("A", "错", QuestionType.JUDGE))
        assertFalse(AnswerGenerator.answersMatch("B", "正确", QuestionType.JUDGE))
    }

    @Test
    fun answersMatch_singleChoice_doesNotTreatAAndTrueAsEqual() {
        assertFalse(AnswerGenerator.answersMatch("A", "对", QuestionType.SINGLE))
        assertTrue(AnswerGenerator.answersMatch("AB", "BA", QuestionType.MULTIPLE))
    }

    @Test
    fun answerText_judgeNormalizesPrimitiveAndArrayToLetters() {
        assertEquals("A", AnswerGenerator.answerText(JsonPrimitive("对"), judgeQuestion))
        assertEquals("A", AnswerGenerator.answerText(JsonPrimitive("正确"), judgeQuestion))
        assertEquals("B", AnswerGenerator.answerText(JsonPrimitive("错"), judgeQuestion))
        assertEquals("B", AnswerGenerator.answerText(JsonArray(listOf(JsonPrimitive("错误"))), judgeQuestion))
    }

    @Test
    fun isQuestionAnswerVerified_handlesLegacyFalseConflictAndTrueConflict() {
        val noBankAnswer = judgeQuestion.copy(answer = "A", aiAnswer = "A", aiGenerated = true, answerVerified = false)
        assertFalse(isQuestionAnswerVerified(noBankAnswer))

        val legacyEquivalent = judgeQuestion.copy(
            answer = "A", originalAnswer = "A", aiAnswer = "对", aiGenerated = true, answerVerified = false
        )
        assertTrue(isQuestionAnswerVerified(legacyEquivalent))

        val realConflict = judgeQuestion.copy(
            answer = "A", originalAnswer = "A", aiAnswer = "错", aiGenerated = true, answerVerified = false
        )
        assertFalse(isQuestionAnswerVerified(realConflict))
    }
}
