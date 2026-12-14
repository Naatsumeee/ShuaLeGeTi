package com.examhelper.shua

import com.examhelper.shua.ui.theme.Markdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownImageParseTest {

    @Test
    fun parsesStandaloneImageLine() {
        val text = "![心电图原理](shua://asset/0193aabb)"
        assertEquals(listOf("心电图原理" to "shua://asset/0193aabb"), Markdown.debugImageBlocks(text))
        // 图片行不应再落到普通段落里（否则源码会暴露给用户）
        assertEquals(emptyList(), Markdown.debugParaBlocks(text))
        assertTrue(Markdown.looksLikeMarkdown(text))
    }

    @Test
    fun parsesImageWithTitleAndRelativePath() {
        val text = "![示意图](assets/demo.png \"title\")"
        assertEquals(listOf("示意图" to "assets/demo.png"), Markdown.debugImageBlocks(text))
        assertEquals(emptyList(), Markdown.debugParaBlocks(text))
        assertTrue(Markdown.looksLikeMarkdown(text))
    }

    @Test
    fun parsesImageMixedWithHeadingsAndText() {
        val text = buildString {
            appendLine("## 原理")
            appendLine("先用文字说明。")
            appendLine("![电路图](https://example.com/a.png)")
            appendLine("图后补充一句。")
            appendLine("![心跳](shua://asset/abc)")
        }.trimEnd()
        assertEquals(
            listOf(
                "电路图" to "https://example.com/a.png",
                "心跳" to "shua://asset/abc"
            ),
            Markdown.debugImageBlocks(text)
        )
        val paras = Markdown.debugParaBlocks(text).map { it.first }
        assertTrue("先用文字说明。" in paras)
        assertTrue("图后补充一句。" in paras)
        // 图片源码不应混进段落文本
        assertTrue(paras.none { "![" in it })
        assertTrue(Markdown.looksLikeMarkdown(text))
    }

    @Test
    fun imageSyntaxIsDetectedByLooksLikeMarkdown() {
        // 单行、非常见标记：仅依赖 "![" 与 "](" 也要判为 Markdown
        assertTrue(Markdown.looksLikeMarkdown("看这个 ![a](b)"))
        assertFalse(Markdown.looksLikeMarkdown("只是普通的一句话"))
    }

    @Test
    fun altIsTrimmedAndOptional() {
        val text = "![  ](shua://asset/x)"
        assertEquals(listOf("" to "shua://asset/x"), Markdown.debugImageBlocks(text))
    }
}
