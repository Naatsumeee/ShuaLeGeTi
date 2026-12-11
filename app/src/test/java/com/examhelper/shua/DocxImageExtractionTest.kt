package com.examhelper.shua

import com.examhelper.shua.data.ingest.DocxTextExtractor
import com.examhelper.shua.data.parse.TextQuestionParser
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DocxImageExtractionTest {

    @Test
    fun `extractWithImages resolves word media and binds image to question`() {
        val fakePng = ByteArray(1024) { idx -> (idx % 251).toByte() }
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>1. 请识别下图中的染色体结构</w:t></w:r></w:p>
                <w:p><w:r><w:drawing><a:blip r:embed="rId5"/></w:drawing></w:r></w:p>
                <w:p><w:r><w:t>A. 中着丝粒</w:t></w:r></w:p>
                <w:p><w:r><w:t>B. 端着丝粒</w:t></w:r></w:p>
                <w:p><w:r><w:t>答案：A</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val relsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
            </Relationships>
        """.trimIndent()

        val docxBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(docXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
                zip.write(relsXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("word/media/image1.png"))
                zip.write(fakePng)
                zip.closeEntry()
            }
            baos.toByteArray()
        }

        val saved = mutableListOf<Pair<String, Int>>()
        val extracted = DocxTextExtractor.extractWithImages(docxBytes) { ext, bytes ->
            saved += ext to bytes.size
            "docx_img_1.$ext"
        }

        assertEquals(listOf("png" to 1024), saved)
        assertTrue("[[IMG:docx_img_1.png]]" in extracted)

        val parsed = TextQuestionParser.parse(extracted)
        assertEquals(1, parsed.size)
        assertEquals(listOf("docx_img_1.png"), parsed[0].images)
        assertEquals("请识别下图中的染色体结构", parsed[0].stem)
    }

    @Test
    fun `extractWithImages ignores mc Fallback duplicate image inside AlternateContent`() {
        val fakePng = ByteArray(1024) { idx -> (idx % 251).toByte() }
        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:v="urn:schemas-microsoft-com:vml"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p><w:r><w:t>1. 请看下图心电图</w:t></w:r></w:p>
                <w:p>
                  <mc:AlternateContent>
                    <mc:Choice Requires="wps">
                      <w:r><w:drawing><a:blip r:embed="rId5"/></w:drawing></w:r>
                    </mc:Choice>
                    <mc:Fallback>
                      <w:r><w:pict><v:shape><v:imagedata r:id="rId5"/></v:shape></w:pict></w:r>
                    </mc:Fallback>
                  </mc:AlternateContent>
                </w:p>
                <w:p><w:r><w:t>A. 房颤</w:t></w:r></w:p>
                <w:p><w:r><w:t>B. 窦速</w:t></w:r></w:p>
                <w:p><w:r><w:t>答案：A</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val relsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
            </Relationships>
        """.trimIndent()

        val docxBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(docXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
                zip.write(relsXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("word/media/image1.png"))
                zip.write(fakePng)
                zip.closeEntry()
            }
            baos.toByteArray()
        }

        val extracted = DocxTextExtractor.extractWithImages(docxBytes) { ext, _ -> "docx_alt_1.$ext" }
        val count = Regex("""\[\[IMG:[^\]]+]]""").findAll(extracted).count()
        assertEquals(1, count)

        val parsed = TextQuestionParser.parse(extracted)
        assertEquals(1, parsed.size)
        assertEquals(listOf("docx_alt_1.png"), parsed[0].images)
    }
}
