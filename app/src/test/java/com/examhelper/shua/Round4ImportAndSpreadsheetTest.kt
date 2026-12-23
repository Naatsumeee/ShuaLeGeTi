package com.examhelper.shua

import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.ingest.CsvTableParser
import com.examhelper.shua.data.ingest.IngestFormatResolver
import com.examhelper.shua.data.ingest.SpreadsheetQuestionParser
import com.examhelper.shua.data.ingest.XlsxTextExtractor
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.parse.QuestionDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Round4ImportAndSpreadsheetTest {

    @Test
    fun `deduplicator removes normalized duplicates keeping most complete item and respecting existing bank`() {
        val opts = listOf(QuestionOption("A", "甲"), QuestionOption("B", "乙"))
        val l1 = ParsedLine(0, 0, stem = "什么是  细胞膜？", options = opts, answer = null, analysis = null)
        val l2 = ParsedLine(
            0, 1,
            stem = "什么是细胞膜?",
            options = listOf(QuestionOption("A", "A. 甲"), QuestionOption("B", "B、乙")),
            answer = "A",
            analysis = "解析内容"
        )
        val l3 = ParsedLine(
            0, 2,
            stem = "什么是细胞膜?",
            options = listOf(QuestionOption("A", "甲"), QuestionOption("B", "丙")),
            answer = "B"
        )
        val (deduped, removed) = QuestionDeduplicator.deduplicateLines(listOf(l1, l2, l3))
        assertEquals(2, deduped.size)
        assertEquals(1, removed)
        assertEquals("A", deduped[0].answer)
        assertEquals("解析内容", deduped[0].analysis)

        val existingFp = setOf(QuestionDeduplicator.fingerprint(l2.stem, l2.options))
        val (dedupedWithExisting, removed2) = QuestionDeduplicator.deduplicateLines(listOf(l1, l2, l3), existingFp)
        assertEquals(1, dedupedWithExisting.size)
        assertEquals(2, removed2)
        assertEquals("B", dedupedWithExisting.single().answer)
    }

    @Test
    fun `csv parser handles BOM, quoted commas, escaped quotes, and multiline fields`() {
        val csv = "\uFEFF题干,选项A,选项B,答案\n\"你好, \"\"世界\"\"\n第二行\",甲,乙,A\n\n普通题,丙,丁,B\n"
        val rows = CsvTableParser.parse(csv)
        assertEquals(3, rows.size)
        assertEquals("你好, \"世界\"\n第二行", rows[1][0])
        assertEquals("A", rows[1][3])
        assertEquals("普通题", rows[2][0])
    }

    @Test
    fun `xlsx extractor and spreadsheet parser decode structured sheets and export test samples`() {
        val headers = listOf("章节", "题型", "题干", "选项A", "选项B", "选项C", "选项D", "答案", "解析")
        val dataRows = listOf(
            listOf("第一章 基础", "单选", "人体最大的器官是？", "心脏", "肝脏", "皮肤", "肺", "C", "皮肤覆盖全身，是人体最大器官。"),
            listOf("第一章 基础", "多选", "下列属于原核生物的有？", "细菌", "蓝藻", "真菌", "放线菌", "ABD", "真菌属于真核生物。"),
            listOf("第一章 基础", "判断", "线粒体是细胞内进行有氧呼吸的主要场所。", "", "", "", "", "对", "线粒体被称为动力工厂。"),
            listOf("第二章 拓展", "填空", "水的化学式是____。", "", "", "", "", "H2O", "由两个氢原子和一个氧原子构成。"),
            listOf("第二章 拓展", "单选", "人体最大的器官是？", "心脏", "肝脏", "皮肤", "肺", "C", "重复测试题。"),
            listOf("第二章 拓展", "单选", "标准大气压下冰水混合物的温度是？", "0℃", "4℃", "10℃", "100℃", "A", "冰点为 0℃。")
        )
        val xlsxBytes = buildMinimalXlsx("题库示例", listOf(headers) + dataRows)

        assertTrue(XlsxTextExtractor.isXlsx(xlsxBytes))
        assertEquals(IngestFormatResolver.Format.XLSX, IngestFormatResolver.fromBytes(xlsxBytes))
        assertEquals(IngestFormatResolver.Format.CSV, IngestFormatResolver.fromMetadata("sample.csv", null))

        val sheets = XlsxTextExtractor.readSheets(xlsxBytes)
        assertEquals(1, sheets.size)
        val parsed = SpreadsheetQuestionParser.parseSheets(sheets)
        assertTrue(parsed is SpreadsheetQuestionParser.SpreadsheetParseResult.Structured)
        val qs = (parsed as SpreadsheetQuestionParser.SpreadsheetParseResult.Structured).questions
        assertEquals(6, qs.size)
        assertEquals(QuestionType.SINGLE, qs[0].type)
        assertEquals(QuestionType.MULTIPLE, qs[1].type)
        assertEquals(QuestionType.JUDGE, qs[2].type)
        assertEquals(QuestionType.FILL, qs[3].type)

        val encoded = SpreadsheetQuestionParser.encodeStructuredPayload(qs)
        val decoded = SpreadsheetQuestionParser.decodeStructuredPayload(encoded)
        assertNotNull(decoded)
        assertEquals(6, decoded!!.size)

        // 导出真实测试样本文件到 output/test-samples/ 供真机验收
        val rootDir = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            if (cwd.name == "app") cwd.parentFile ?: cwd else cwd
        }
        val sampleDir = File(rootDir, "output/test-samples").apply { mkdirs() }
        File(sampleDir, "测试题库_标准表头.xlsx").writeBytes(xlsxBytes)

        val csvText = buildString {
            append('\uFEFF')
            appendLine(headers.joinToString(","))
            dataRows.take(5).forEach { row ->
                appendLine(row.joinToString(",") { cell ->
                    if (',' in cell || '"' in cell || '\n' in cell) "\"${cell.replace("\"", "\"\"")}\"" else cell
                })
            }
        }
        File(sampleDir, "测试题库_标准表头.csv").writeText(csvText, Charsets.UTF_8)

        val dupTxt = """
            第一章 基础
            1. 地球自转的方向是？
            A. 自东向西
            B. 自西向东
            C. 自南向北
            D. 自北向南
            答案：B

            2. 地球自转的方向是?
            A. 自东向西
            B. 自西向东
            C. 自南向北
            D. 自北向南
            答案：B
            解析：从北极上空看呈逆时针方向。

            3. 光在真空中的传播速度约为？
            A. 3×10^8 m/s
            B. 3×10^6 m/s
            C. 340 m/s
            D. 1500 m/s
            答案：A

            4. 光在真空中的传播速度约为？
            A. 3×10^8 m/s
            B. 3×10^6 m/s
            C. 340 m/s
            D. 1500 m/s
            答案：A
        """.trimIndent()
        File(sampleDir, "测试题库_含重复题.txt").writeText(dupTxt, Charsets.UTF_8)
    }

    @Test
    fun `spreadsheet without standard header falls back to plain text`() {
        val sheets = listOf("Sheet1" to listOf(listOf("备注A", "备注B"), listOf("内容1", "内容2")))
        val res = SpreadsheetQuestionParser.parseSheets(sheets)
        assertTrue(res is SpreadsheetQuestionParser.SpreadsheetParseResult.FallbackText)
        assertTrue((res as SpreadsheetQuestionParser.SpreadsheetParseResult.FallbackText).text.contains("内容1 | 内容2"))
    }

    private fun buildMinimalXlsx(sheetName: String, rows: List<List<String>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun put(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            fun colName(index: Int): String {
                var n = index
                val sb = StringBuilder()
                do {
                    sb.insert(0, ('A' + (n % 26)))
                    n = n / 26 - 1
                } while (n >= 0)
                return sb.toString()
            }

            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>""".trimIndent()
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>""".trimIndent()
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets>
                </workbook>""".trimIndent()
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>""".trimIndent()
            )
            val sheetXml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                rows.forEachIndexed { rIdx, row ->
                    append("""<row r="${rIdx + 1}">""")
                    row.forEachIndexed { cIdx, cell ->
                        if (cell.isNotEmpty()) {
                            append("""<c r="${colName(cIdx)}${rIdx + 1}" t="inlineStr"><is><t>${esc(cell)}</t></is></c>""")
                        }
                    }
                    append("</row>")
                }
                append("</sheetData></worksheet>")
            }
            put("xl/worksheets/sheet1.xml", sheetXml)
        }
        return baos.toByteArray()
    }
}
