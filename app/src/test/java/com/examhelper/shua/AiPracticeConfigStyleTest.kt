package com.examhelper.shua

import com.examhelper.shua.data.knowledge.AiPracticeConfig
import com.examhelper.shua.data.knowledge.AiPracticeGenerateWorker
import com.examhelper.shua.data.model.JsonCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiPracticeConfigStyleTest {

    @Test
    fun `legacy AiPracticeConfig json without practiceStylePrompt decodes cleanly`() {
        val raw = """{"sourceKind":"KB","kbId":3,"count":20,"types":["SINGLE"],"difficulty":"HARD"}"""
        val cfg = JsonCodec.json.decodeFromString<AiPracticeConfig>(raw)
        assertEquals("KB", cfg.sourceKind)
        assertEquals(3L, cfg.kbId)
        assertEquals(20, cfg.count)
        assertNull(cfg.practiceStylePrompt)
    }

    @Test
    fun `formatPracticeStyleDirective outputs highest priority block when non-blank`() {
        assertEquals("", AiPracticeGenerateWorker.formatPracticeStyleDirective("   "))
        val directive = AiPracticeGenerateWorker.formatPracticeStyleDirective("全部使用临床病例导入")
        assertTrue("最高优先级" in directive)
        assertTrue("全部使用临床病例导入" in directive)
    }
}
