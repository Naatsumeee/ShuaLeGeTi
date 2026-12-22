package com.examhelper.shua

import com.examhelper.shua.data.ingest.IngestFormatResolver
import com.examhelper.shua.data.ingest.PptxTextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PptxExtractionTest {

    private fun buildTestPptx(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
            // Deliberately order slide2 BEFORE slide1 in presentation.xml to verify order resolution
            put(
                "ppt/presentation.xml",
                """<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <p:sldIdLst>
                        <p:sldId id="256" r:id="rId2"/>
                        <p:sldId id="257" r:id="rId1"/>
                    </p:sldIdLst>
                </p:presentation>""".toByteArray()
            )
            put(
                "ppt/_rels/presentation.xml.rels",
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Target="slides/slide1.xml"/>
                    <Relationship Id="rId2" Target="slides/slide2.xml"/>
                </Relationships>""".toByteArray()
            )
            put(
                "ppt/slides/slide1.xml",
                """<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <a:p><a:r><a:t>1. 第二页展示的题目</a:t></a:r></a:p>
                    <a:p><a:r><a:t>A. 正确选项</a:t></a:r></a:p>
                    <a:blip r:embed="rIdImg"/>
                </p:sld>""".toByteArray()
            )
            put(
                "ppt/slides/_rels/slide1.xml.rels",
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rIdImg" Target="../media/image1.png"/>
                    <Relationship Id="rIdNote" Target="../notesSlides/notesSlide1.xml"/>
                </Relationships>""".toByteArray()
            )
            put(
                "ppt/notesSlides/notesSlide1.xml",
                """<p:notes xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                    <a:p><a:r><a:t>答案：A</a:t></a:r></a:p>
                </p:notes>""".toByteArray()
            )
            put(
                "ppt/slides/slide2.xml",
                """<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                    <a:p><a:r><a:t>封面标题：医学复习</a:t></a:r></a:p>
                </p:sld>""".toByteArray()
            )
            put("ppt/media/image1.png", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4))
        }
        return out.toByteArray()
    }

    @Test
    fun `pptx extracts slides in presentation order with notes and images`() {
        val bytes = buildTestPptx()
        assertEquals(IngestFormatResolver.Format.PPTX, IngestFormatResolver.fromBytes(bytes))
        assertTrue(PptxTextExtractor.isPptx(bytes))

        val saved = mutableListOf<String>()
        val text = PptxTextExtractor.extractWithImages(bytes) { ext, img ->
            val name = "img_${saved.size + 1}.$ext"
            saved += "$name:${img.size}"
            name
        }

        val pg1 = text.indexOf("[[PG:1]]")
        val pg2 = text.indexOf("[[PG:2]]")
        assertTrue(pg1 >= 0 && pg2 > pg1)
        assertTrue(text.indexOf("封面标题：医学复习") < text.indexOf("1. 第二页展示的题目"))
        assertTrue(text.contains("[[IMG:img_1.png]]"))
        assertTrue(text.contains("【备注】"))
        assertTrue(text.contains("答案：A"))
        assertEquals(listOf("img_1.png:8"), saved)
    }
}
