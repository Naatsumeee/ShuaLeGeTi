package com.examhelper.shua

import com.examhelper.shua.data.analysis.PdfAnalysisWorker
import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.llm.LlmClient
import com.examhelper.shua.data.llm.LlmException
import com.examhelper.shua.data.llm.Prompts
import com.examhelper.shua.data.model.ChatTurn
import com.examhelper.shua.ui.study.StudyViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmCacheOptimizationTest {

    @Test
    fun `shouldFallbackOptionalParams only triggers on 400-422 or parameter errors`() {
        assertTrue(LlmClient.shouldFallbackOptionalParams(LlmException("HTTP 400: bad request", httpCode = 400)))
        assertTrue(LlmClient.shouldFallbackOptionalParams(LlmException("HTTP 422: unprocessable", httpCode = 422)))
        assertTrue(LlmClient.shouldFallbackOptionalParams(LlmException("unsupported parameter: reasoning_effort")))

        assertFalse(LlmClient.shouldFallbackOptionalParams(LlmException("HTTP 429: rate limit", httpCode = 429)))
        assertFalse(LlmClient.shouldFallbackOptionalParams(LlmException("HTTP 502: bad gateway", httpCode = 502)))
        assertFalse(LlmClient.shouldFallbackOptionalParams(LlmException("HTTP 401: invalid api key", httpCode = 401)))
        assertFalse(LlmClient.shouldFallbackOptionalParams(LlmException("模型未返回内容")))
        assertFalse(LlmClient.shouldFallbackOptionalParams(LlmException("网络请求失败：timeout")))
    }

    @Test
    fun `secondary answer prompt shares prefix with primary default prompt`() {
        val primaryPrefix = Prompts.ANSWER_DEFAULT.substringBefore("4. analysis")
        val secondaryPrefix = Prompts.ANSWER_SECONDARY.substringBefore("4. analysis")
        assertEquals(primaryPrefix, secondaryPrefix)
        assertTrue(Prompts.ANSWER_SECONDARY.contains("25 字以内"))
    }

    @Test
    fun `pdf analysis prompt includes sharedStem for A3 questions`() {
        val q = Question(
            bankId = 1,
            orderInBank = 0,
            type = QuestionType.SINGLE,
            subtype = "A3",
            sharedStem = "患者男，65岁，咳嗽咳痰20年。",
            stem = "最可能的诊断是？"
        )
        val prompt = PdfAnalysisWorker.buildQuestionPrompt(q)
        assertTrue(prompt.contains("共用题干：患者男，65岁，咳嗽咳痰20年。"))
        assertTrue(prompt.contains("题干：最可能的诊断是？"))
    }

    @Test
    fun `ask ai freezes first turn prefix and avoids consecutive user messages`() {
        val baseContext = "【当前题目】\n题型：单选题\n题干：心衰首选药？"
        val turn1 = listOf(ChatTurn(role = "user", text = "为什么选A？"))
        val turn2 = listOf(
            ChatTurn(role = "user", text = "为什么选A？"),
            ChatTurn(role = "assistant", text = "因为A是ACEI。"),
            ChatTurn(role = "user", text = "那B为什么错？")
        )

        val m1 = StudyViewModel.buildAskMessages(baseContext, turn1, statusDelta = null)
        val m2 = StudyViewModel.buildAskMessages(baseContext, turn2, statusDelta = "学生的作答：B\n作答结果：错误")

        // system + first user merged with baseContext (no consecutive user messages)
        assertEquals(listOf("system", "user"), m1.map { it.role })
        assertEquals(listOf("system", "user", "assistant", "user"), m2.map { it.role })

        // First two messages remain byte-for-byte identical across turns for prefix cache hit
        assertEquals(m1[0], m2[0])
        assertEquals(m1[1], m2[1])
        assertTrue(m2.last().content.contains("作答结果：错误"))
    }
}
