package com.examhelper.shua

import com.examhelper.shua.data.export.QbkArchive
import com.examhelper.shua.data.export.ShuaArchive
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.QuestionOption
import com.examhelper.shua.data.model.ShuaBankFile
import com.examhelper.shua.data.model.ShuaQuestionJson
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QbkArchiveTest {

    @Test
    fun `qbk round trip preserves bank json and question images`() {
        val bank = ShuaBankFile(
            bankId = 42L,
            name = "遗传学带图题库",
            exportedAt = 1_700_000_000_000L,
            questions = listOf(
                ShuaQuestionJson(
                    id = 1L,
                    type = "SINGLE",
                    stem = "如图所示核型",
                    options = listOf(QuestionOption("A", "正常"), QuestionOption("B", "异常")),
                    answer = "B",
                    images = listOf("qimg_abc_1.jpg")
                )
            )
        )
        val jsonBytes = JsonCodec.json.encodeToString(ShuaBankFile.serializer(), bank).toByteArray(Charsets.UTF_8)
        val imgBytes = ByteArray(1024) { (it % 199).toByte() }

        val qbkBytes = QbkArchive.build(jsonBytes, mapOf("qimg_abc_1.jpg" to imgBytes))
        assertTrue(QbkArchive.isQbkZip(qbkBytes))

        val parsed = QbkArchive.read(qbkBytes)
        assertEquals("遗传学带图题库", parsed.bank.name)
        assertEquals(listOf("qimg_abc_1.jpg"), parsed.bank.questions.single().images)
        assertContentEquals(imgBytes, parsed.images["qimg_abc_1.jpg"])
    }

    @Test
    fun `qbk read rejects path traversal image entries`() {
        val bank = ShuaBankFile(name = "安全测试", exportedAt = 1L, questions = emptyList())
        val jsonBytes = JsonCodec.json.encodeToString(ShuaBankFile.serializer(), bank).toByteArray(Charsets.UTF_8)
        val evilZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("bank.json"))
                zip.write(jsonBytes)
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("images/../../evil.jpg"))
                zip.write(ByteArray(600))
                zip.closeEntry()
            }
            baos.toByteArray()
        }
        val parsed = QbkArchive.read(evilZip)
        assertFalse(parsed.images.containsKey("../../evil.jpg"))
        assertTrue(parsed.images.isEmpty())
    }

    @Test
    fun `shua archive validate preserves images map`() {
        val bank = ShuaBankFile(
            bankId = 1L,
            name = "备份测试",
            exportedAt = 1L,
            questions = listOf(
                ShuaQuestionJson(id = 1L, type = "SINGLE", stem = "题干", images = listOf("qimg_1.png"))
            )
        )
        val bankBytes = JsonCodec.json.encodeToString(ShuaBankFile.serializer(), bank).toByteArray(Charsets.UTF_8)
        val recBytes = """{"schema":"shualegeti.export.v2","attempts":[],"wrongBook":[],"favorites":[],"kills":[]}"""
            .toByteArray(Charsets.UTF_8)
        val imgBytes = ByteArray(700) { 0x2A }

        val shuaBytes = ShuaArchive.build(
            exportedAt = 1L,
            banks = listOf(bank to bankBytes),
            learningRecordsJson = recBytes,
            images = mapOf("qimg_1.png" to imgBytes)
        )
        val validated = ShuaArchive.validate(shuaBytes)
        assertEquals(listOf("qimg_1.png"), validated.banks.single().questions.single().images)
        assertContentEquals(imgBytes, validated.images["qimg_1.png"])
    }
}
