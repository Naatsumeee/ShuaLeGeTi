package com.examhelper.shua

import com.examhelper.shua.data.importjob.ImportPipelineWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportFallbackPolicyTest {

    @Test
    fun `无模型时请求 AI 解析自动回退到离线正则并返回提示`() {
        val (mode, notice) = ImportPipelineWorker.resolveEffectiveParseMode("ai", hasProvider = false)
        assertEquals("offline", mode)
        assertEquals(ImportPipelineWorker.NO_MODEL_FALLBACK_NOTICE, notice)
    }

    @Test
    fun `有模型时请求 AI 解析保持 ai 且无回退提示`() {
        val (mode, notice) = ImportPipelineWorker.resolveEffectiveParseMode("ai", hasProvider = true)
        assertEquals("ai", mode)
        assertNull(notice)
    }

    @Test
    fun `显式请求离线解析时不触发提示`() {
        val (mode, notice) = ImportPipelineWorker.resolveEffectiveParseMode("offline", hasProvider = false)
        assertEquals("offline", mode)
        assertNull(notice)
    }
}
