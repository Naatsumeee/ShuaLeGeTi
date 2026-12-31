package com.examhelper.shua

import com.examhelper.shua.data.importjob.ReviewStore
import com.examhelper.shua.data.ocr.PageRules
import com.examhelper.shua.data.storage.AppStorage
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class OcrReviewTest {
    private val ctx=RuntimeEnvironment.getApplication()
    private val store=ReviewStore(ctx,"audit-test")
    @After fun clean() = AppStorage.deleteImportArtifacts(ctx,store.id)

    @Test fun autoRetryOnceAndRejectRegression() {
        var calls=0
        val fake=object:com.examhelper.shua.data.ocr.OcrProvider {
            override suspend fun recognize(bitmap:android.graphics.Bitmap,detectOrientation:Boolean):com.examhelper.shua.data.ocr.OcrPageResult {
                calls++
                return com.examhelper.shua.data.ocr.OcrPageResult(if(calls==1)"识别到的原始题干文字" else "少",emptyList(),64,64,poor=calls==1)
            }
        }
        val b=android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888)
        val audit=com.examhelper.shua.data.ocr.PageAudit().apply { enabled=true }
        val text=kotlinx.coroutines.runBlocking { audit.page(1,b,fake,false){_,res->res.text} }
        assertEquals(2,calls)
        assertEquals("识别到的原始题干文字",text)
    }

    @Test fun remapOnlyUnchangedChunks() {
        val text=(1..500).joinToString("\n"){ "$it. 题干内容测试".plus("测试".repeat(20))+"\nA. 一\nB. 二" }
        store.raw.writeText(text)
        store.profile.writeText("test")
        val chunks=store.plan(text)
        assertTrue(chunks.size>3)
        store.original.writeText(com.examhelper.shua.data.model.JsonCodec.encodeParsedLines(chunks.indices.map {
            com.examhelper.shua.data.model.ParsedLine(it,0,stem="题干$it")
        }))
        val same=store.mapping(text)
        assertEquals(chunks.size,same.size)
        val changed=store.mapping(text.replace("\n2. 题干内容测试","\n2. 修改内容测试"))
        assertFalse(0 in changed)
        assertTrue(changed.isNotEmpty())
        assertTrue(store.mapping(text+"\n参考答案 1A 2B").isEmpty())
    }

    @Test fun detectsLateAndMissingOptions() {
        val stem="1. 题干\nA. 甲\nB. 乙\nC. 丙\n"
        assertTrue(PageRules.structure(stem+"答案：D").isNotBlank())
        assertTrue(PageRules.structure(stem+"答案：A\nD. 丁\nD. 末项").isNotBlank())
        assertTrue(PageRules.structure(stem+"D. 丁\n答案：D").isBlank())
        assertTrue(PageRules.structure("1. 判断题\n答案：对").isBlank())
    }
    @Test fun checkConflictingAnswersEvenWhenBodyMatches() {
        val body = "题干".repeat(100)
        val visible = body+"答案：B\n答案：D"
        assertTrue(PageRules.compareLayer(body+"答案：C\n答案：A",visible).startsWith("+"))
        assertTrue(PageRules.compareLayer(body+"答案：C\n答案：D",visible).contains("核对"))
        assertTrue(PageRules.compareLayer(visible,visible).isEmpty())
        assertTrue(PageRules.compareLayer(visible,"").startsWith("!"))
        assertTrue(PageRules.compareLayer("仅保留页眉",visible).startsWith("+"))
    }
    @Test fun sparseLayer() {
        assertFalse(PageRules.trust("页眉".repeat(25),0,true,1000))
        assertFalse(PageRules.trust("水印".repeat(25),40,true,1000))
        assertTrue(PageRules.trust("正文".repeat(300),500,true,600))
    }
    @Test fun blankIsNotAutomaticallySevere() {
        assertEquals("",PageRules.suspect("",false,false))
        assertTrue(PageRules.suspect("",true,false).startsWith("!"))
    }
    @Test fun weakTextOnlyWarns() {
        assertFalse(PageRules.suspect("A. 测试",false,true).startsWith("!"))
        assertTrue(PageRules.suspect("�乱码",false,false).isNotEmpty())
    }
    @Test fun resetNumberingAllowed() {
        assertEquals("",PageRules.structure("9. x\n1. y"))
        assertTrue(PageRules.structure("1. x\n4. y").isNotEmpty())
    }
    @Test fun partialDocument() {
        assertEquals(mapOf(47 to "",48 to "[[IMG:a]]"),PageRules.split("[[PG:47]]\n\n[[PG:48]]\n[[IMG:a]]\n"))
    }
    @Test fun reviewPolicy() {
        store.options.writeText("0")
        store.note(1).writeText("建议检查|12ms")
        assertFalse(store.assess("测试"))
        store.note(1).writeText("!严重|20ms")
        assertFalse(store.assess("测试"))
        assertTrue(PageRules.pauseDispatch(store.notes().getValue(1)))
        store.options.writeText("10")
        assertTrue(store.assess("正常"))
    }
    @Test fun replaceThenRestore() {
        store.raw.writeText("旧文本")
        store.parsed.writeText("原有题目")
        store.prepare("校正文本", emptyMap())
        assertTrue(store.rollback())
        assertEquals("旧文本",store.raw.readText())
        assertEquals("原有题目",store.parsed.readText())
        assertFalse(store.rollback())
    }
    @Test fun unchangedApprovalDoesNotRewrite() {
        store.raw.writeText("原文")
        store.prepare("原文",emptyMap())
        assertTrue(store.ready.exists())
        assertFalse(store.parsed.exists())
    }
}
