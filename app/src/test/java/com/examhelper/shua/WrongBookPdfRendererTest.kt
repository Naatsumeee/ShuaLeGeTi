package com.examhelper.shua

import com.examhelper.shua.data.model.PdfAnswerMode
import com.examhelper.shua.data.model.PdfAnswerPlacement
import com.examhelper.shua.data.model.PdfExportOptions
import com.examhelper.shua.data.model.PdfExportSource
import com.examhelper.shua.data.model.PdfQuestion
import com.examhelper.shua.data.model.WrongBookExport
import com.examhelper.shua.data.pdf.WrongBookPdfRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.text.Normalizer

@RunWith(RobolectricTestRunner::class)
class WrongBookPdfRendererTest {

    @Before
    fun initPdfBox() {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())
    }

    @Test
    fun `PDF 使用 A4 尺寸并为集中答案单独分页`() {
        val export = WrongBookExport(
            source = PdfExportSource.UNMASTERED,
            questions = listOf(
                PdfQuestion(1, 1, "第一章", "SINGLE", "题干一", listOf("A. 甲", "B. 乙"), "A", "解析一", true),
                PdfQuestion(2, 1, "第一章", "SINGLE", "题干二", listOf("A. 丙", "B. 丁"), "B", null, false)
            )
        )

        val bytes = WrongBookPdfRenderer.render(
            title = "题库-第一章",
            bankName = "题库",
            export = export,
            options = PdfExportOptions(
                includeAnswers = true,
                mode = PdfAnswerMode.DEEP,
                placement = PdfAnswerPlacement.AT_END
            ),
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )

        assertTrue(bytes.size > 1000)
        PDDocument.load(bytes).use { doc ->
            assertEquals(2, doc.numberOfPages)
            val box = doc.getPage(0).mediaBox
            assertEquals(595.28f, box.width, 0.1f)
            assertEquals(841.89f, box.height, 0.1f)
            assertEquals(76.34647f, WrongBookPdfRenderer.TOP_MARGIN, 0.01f)
            val firstPage = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(doc)
                .let { Normalizer.normalize(it, Normalizer.Form.NFKC) }
            val secondPage = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(doc)
                .let { Normalizer.normalize(it, Normalizer.Form.NFKC) }
            assertTrue(firstPage.contains("题库-第一章"))
            assertTrue(secondPage.contains("题库"))
            assertTrue(!secondPage.contains("题库-第一章"))
            assertTrue("second=[$secondPage]", Regex("""(?m)^2$""").containsMatchIn(secondPage))
        }
    }

    @Test
    fun `没有题目时不生成空 PDF`() {
        val error = runCatching {
            WrongBookPdfRenderer.render(
                title = "题库",
                bankName = "题库",
                export = WrongBookExport(PdfExportSource.UNMASTERED, emptyList()),
                options = PdfExportOptions(includeAnswers = false),
                sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
                serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
            )
        }.exceptionOrNull()

        assertEquals("没有可导出的错题", error?.message)
    }

    @Test
    fun `字库未覆盖字符与多行题干自动降级占位而不阻断 PDF 生成`() {
        val export = WrongBookExport(
            source = PdfExportSource.UNMASTERED,
            questions = listOf(
                PdfQuestion(
                    id = 1,
                    bankId = 1,
                    chapter = "特殊符号",
                    type = "SINGLE",
                    stem = "第一行题干 🚀🧠\n第二行含集合符号 ∀x ∈ S, x ≠ ∞\u200B",
                    options = listOf("A. 选项含冷僻符号 𝄞 和表情 😀", "B. 常规选项"),
                    answer = "A",
                    analysis = "• 解析含项目符号 ✓ 与罕见字 𠀀",
                    deepSolved = true
                )
            )
        )

        val bytes = WrongBookPdfRenderer.render(
            title = "AI 练习 🧪",
            bankName = "测试题库",
            export = export,
            options = PdfExportOptions(includeAnswers = true, mode = PdfAnswerMode.DEEP, placement = PdfAnswerPlacement.AFTER_EACH),
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )

        assertTrue(bytes.size > 1000)
        PDDocument.load(bytes).use { doc ->
            assertTrue(doc.numberOfPages >= 1)
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("第一行题干"))
            assertTrue(text.contains("第二行含集合符号"))
            assertTrue(text.contains("常规选项"))
        }
    }

    @Test
    fun `知识库大纲导出 PDF 支持多级树与缺字兜底`() {
        val kb = com.examhelper.shua.data.db.KnowledgeBase(
            id = 1L,
            name = "内科学核心笔记",
            description = "含特殊符号 🧬 与公式",
            styleKey = "EXAM_CRAM,CASE_MINDMAP"
        )
        val nodes = listOf(
            com.examhelper.shua.data.db.KnowledgeNode(
                id = 10L, kbId = 1L, parentId = null, orderIndex = 0,
                title = "第一章 循环系统", summary = "核心机制总览", contentMarkdown = "心衰机制要点"
            ),
            com.examhelper.shua.data.db.KnowledgeNode(
                id = 11L, kbId = 1L, parentId = 10L, orderIndex = 0,
                title = "左心衰竭：肺循环淤血",
                summary = "劳力性呼吸困难最早出现 🚀",
                contentMarkdown = "- 端坐呼吸\n- 粉红色泡沫痰 ∀x ∈ R",
                keywordsJson = "[\"呼吸困难\",\"肺淤血\"]"
            )
        )
        val links = listOf(
            com.examhelper.shua.data.db.KnowledgeLink(
                id = 1L, kbId = 1L, fromNodeId = 11L, toNodeId = 10L, relationLabel = "属于"
            )
        )

        val bytes = WrongBookPdfRenderer.renderKnowledgeOutline(
            kb = kb,
            nodes = nodes,
            links = links,
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )

        assertTrue(bytes.size > 1000)
        PDDocument.load(bytes).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("内科学核心笔记"))
            assertTrue(text.contains("第一章 循环系统"))
            assertTrue(text.contains("左心衰竭"))
            assertTrue(text.contains("粉红色泡沫痰"))
        }
    }

    @Test
    fun `知识库大纲导出 PDF 渲染真实 Markdown 表格边框与各场景命名前缀`() {
        val ts = java.util.Date(1733300000000L)
        val tz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        assertTrue(com.examhelper.shua.data.pdf.PdfExportNaming.fileName("内科学", timestamp = ts, timeZone = tz).startsWith("导出错题-内科学-"))
        assertTrue(com.examhelper.shua.data.pdf.PdfExportNaming.fileName("内科学", prefix = "知识库大纲", timestamp = ts, timeZone = tz).startsWith("知识库大纲-内科学-"))
        assertTrue(com.examhelper.shua.data.pdf.PdfExportNaming.fileName("生理专项", prefix = "AI出题", timestamp = ts, timeZone = tz).startsWith("AI出题-生理专项-"))
        assertTrue(com.examhelper.shua.data.pdf.PdfExportNaming.fileName("诊断学", prefix = "导出题库", timestamp = ts, timeZone = tz).startsWith("导出题库-诊断学-"))

        val md = """
            这是一段包含**核心概念**的中文段落，用于检验长句子自动折行时的排版效果，避免句号或逗号落到行首。

            | 分类 | 关键特征 | 首选药物 |
            | --- | --- | --- |
            | 左心衰 | 肺循环淤血、**端坐呼吸** | 利尿剂 + ACEI |
            | 右心衰 | 体循环淤血、颈静脉怒张 | 利尿剂减负荷 |

            > 记忆口诀：左肺右体，上下分明。
        """.trimIndent()
        val blocks = WrongBookPdfRenderer.parseMarkdownBlocks(md)
        assertTrue(blocks.any { it is WrongBookPdfRenderer.OutlineBlock.Table && it.headers.size == 3 && it.rows.size == 2 })

        val kb = com.examhelper.shua.data.db.KnowledgeBase(id = 2L, name = "心衰对比", styleKey = "EXAM_CRAM")
        val nodes = listOf(
            com.examhelper.shua.data.db.KnowledgeNode(
                id = 20L, kbId = 2L, parentId = null, orderIndex = 0,
                title = "心力衰竭鉴别", summary = "区分左心衰与右心衰的核心指标", contentMarkdown = md
            )
        )
        val bytes = WrongBookPdfRenderer.renderKnowledgeOutline(
            kb = kb,
            nodes = nodes,
            links = emptyList(),
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )
        PDDocument.load(bytes).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue(text.contains("左心衰"))
            assertTrue(text.contains("颈静脉怒张"))
            assertTrue(text.contains("记忆口诀"))
            // 校验页面流确实绘制了表格线（l + S）与表头填充矩形（re + f）
            val contentOps = doc.getPage(0).contents.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue("expected table grid lines in PDF stream", contentOps.contains(" l\n") && contentOps.contains("S\n"))
            assertTrue("expected table header fill rect in PDF stream", contentOps.contains(" re\n") && contentOps.contains("f\n"))
        }
    }

    @Test
    fun `PDF 导出正确渲染行内与行间 LaTeX 公式而不泄漏源码`() {
        val export = WrongBookExport(
            source = PdfExportSource.UNMASTERED,
            questions = listOf(
                PdfQuestion(
                    id = 1,
                    bankId = 1,
                    chapter = "高等数学",
                    type = "SINGLE",
                    stem = "已知函数 \$f(x) = x^{2} + \\alpha_{1} x\$，求根公式：$\$x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}$\$",
                    options = listOf("A. \$\\alpha \\leqslant \\beta \\geqslant 0\$", "B. \\(x_1 + x_2 = -\\frac{b}{a}\\)"),
                    answer = "A",
                    analysis = "由求根公式与求和性质：\n\$\$\n\\sum_{i=1}^{n} x_i^2 = S_n\n\$\$",
                    deepSolved = true
                )
            )
        )

        val qBytes = WrongBookPdfRenderer.render(
            title = "高数练习",
            bankName = "高数",
            export = export,
            options = PdfExportOptions(includeAnswers = true, mode = PdfAnswerMode.DEEP, placement = PdfAnswerPlacement.AFTER_EACH),
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )
        PDDocument.load(qBytes).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue("rendered text should not leak \\frac: $text", !text.contains("\\frac"))
            assertTrue("rendered text should not leak \\sqrt: $text", !text.contains("\\sqrt"))
            assertTrue("rendered text should not leak \\alpha: $text", !text.contains("\\alpha"))
            assertTrue("rendered text should not leak \\sum: $text", !text.contains("\\sum"))
            assertTrue("rendered text should not leak \$: $text", !text.contains("$"))
            assertTrue("rendered text should contain α: $text", text.contains("α"))
            assertTrue("rendered text should contain ±: $text", text.contains("±"))
            assertTrue("rendered text should contain ≤: $text", text.contains("≤"))
            assertTrue("rendered text should contain ≥: $text", text.contains("≥"))
            val ops = doc.getPage(0).contents.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue("expected fraction/radical vector strokes", ops.contains(" l\n") && ops.contains("S\n"))
        }

        val kb = com.examhelper.shua.data.db.KnowledgeBase(id = 3L, name = "微积分速记", styleKey = "EXAM_CRAM")
        val nodes = listOf(
            com.examhelper.shua.data.db.KnowledgeNode(
                id = 30L, kbId = 3L, parentId = null, orderIndex = 0,
                title = "泰勒展开与欧拉公式 \$e^{i\\pi} + 1 = 0\$",
                summary = "核心恒等式 \\(\\sin^2 x + \\cos^2 x = 1\\)",
                contentMarkdown = "当 \$x \\to 0\$ 时有：\n\$\$\\frac{\\sin x}{x} = 1\$\$"
            )
        )
        val kbBytes = WrongBookPdfRenderer.renderKnowledgeOutline(
            kb = kb,
            nodes = nodes,
            links = emptyList(),
            sansFont = File("src/main/assets/pdf/NotoSansSC-Bold.ttf").inputStream(),
            serifFont = File("src/main/assets/pdf/NotoSerifSC-Regular.ttf").inputStream()
        )
        PDDocument.load(kbBytes).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue(!text.contains("\\frac"))
            assertTrue(!text.contains("\\pi"))
            assertTrue(!text.contains("\\to"))
            assertTrue(!text.contains("$"))
            assertTrue(text.contains("π"))
            assertTrue(text.contains("→"))
        }
    }
}
