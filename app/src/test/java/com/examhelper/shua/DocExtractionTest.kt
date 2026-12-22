package com.examhelper.shua

import com.examhelper.shua.data.ingest.DocTextExtractor
import com.examhelper.shua.data.ingest.IngestFormatResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocExtractionTest {

    @Test
    fun `disguised doc as docx and rtf and html are extracted`() {
        // Disguised docx
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>伪DOC正文</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
            zip.closeEntry()
        }
        assertTrue(DocTextExtractor.extract(zipOut.toByteArray()).contains("伪DOC正文"))

        // Disguised RTF with Unicode escape
        val rtf = """{\rtf1\ansi{\fonttbl{\f0 Arial;}}Hello \u20013?\u25991?\par Line2}""".toByteArray(Charsets.ISO_8859_1)
        assertEquals(IngestFormatResolver.Format.LEGACY_DOC, IngestFormatResolver.fromMagic(rtf))
        val rtfText = DocTextExtractor.extract(rtf)
        assertTrue(rtfText.contains("Hello 中文"))
        assertTrue(rtfText.contains("Line2"))

        // Disguised HTML
        val html = """<html><body><p>第一题</p><p>A. 选项甲</p></body></html>""".toByteArray(Charsets.UTF_8)
        val htmlText = DocTextExtractor.extract(html)
        assertTrue(htmlText.contains("第一题"))
        assertTrue(htmlText.contains("A. 选项甲"))
    }

    @Test
    fun `cleanWordText strips field codes and maps image placeholders`() {
        val raw = "1. 题干\u0013 PAGE \u00143\u0015\r图如下：\u0001\r答案：A"
        val cleaned = DocTextExtractor.cleanWordText(raw, listOf("fig1.png"))
        assertTrue(cleaned.contains("1. 题干3"))
        assertTrue(cleaned.contains("[[IMG:fig1.png]]"))
        assertTrue(cleaned.contains("答案：A"))
    }

    @Test
    fun `ole2 binary doc parses UTF-16LE piece table and embedded png`() {
        val docBytes = buildMinimalOle2Doc(
            text = "1. 二进制DOC测试\rA. 正确\u0001\r答案：A",
            encrypted = false,
            includePng = true
        )
        assertTrue(DocTextExtractor.isOle2(docBytes))
        assertEquals(IngestFormatResolver.Format.LEGACY_DOC, IngestFormatResolver.fromBytes(docBytes))

        val saved = mutableListOf<String>()
        val extracted = DocTextExtractor.extractWithImages(docBytes) { ext, img ->
            val name = "doc_img_${saved.size + 1}.$ext"
            saved += "$name:${img.size}"
            name
        }
        assertTrue(extracted.contains("1. 二进制DOC测试"))
        assertTrue(extracted.contains("A. 正确"))
        assertTrue(extracted.contains("[[IMG:doc_img_1.png]]"))
        assertTrue(extracted.contains("答案：A"))
        assertEquals(1, saved.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encrypted ole2 doc throws actionable error`() {
        val encrypted = buildMinimalOle2Doc("secret", encrypted = true, includePng = false)
        DocTextExtractor.extract(encrypted)
    }

    private fun buildMinimalOle2Doc(text: String, encrypted: Boolean, includePng: Boolean): ByteArray {
        val sectorSize = 512
        val textBytes = text.toByteArray(Charsets.UTF_16LE)
        val textOffset = 0x200
        val wordDoc = ByteArray(1024)
        val wbuf = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        // flags: fEncrypted (bit 8) | fWhichTblStm=1 (bit 9 -> 1Table)
        val flags = (if (encrypted) 0x0100 else 0) or 0x0200
        wbuf.putShort(0x000A, flags.toShort())
        wbuf.putInt(0x004C, text.length)
        wbuf.putInt(0x01A2, 0) // fcClx
        val lcbClx = 1 + 4 + 8 + 8 // Pcdt(1) + lcbPlcPcd(4) + 2*CP(8) + 1*Pcd(8)
        wbuf.putInt(0x01A6, lcbClx)
        System.arraycopy(textBytes, 0, wordDoc, textOffset, textBytes.size)

        val tableStream = ByteArray(512)
        val tbuf = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        tbuf.put(0, 0x02) // Pcdt
        tbuf.putInt(1, 16) // lcbPlcPcd = 4*(1+1) + 8*1
        tbuf.putInt(5, 0) // cp[0]
        tbuf.putInt(9, text.length) // cp[1]
        tbuf.putInt(13 + 2, textOffset) // fcRaw (uncompressed UTF-16LE)

        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        ) + ByteArray(64) { 0x11 } + byteArrayOf(
            0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
        )
        val dataStream = ByteArray(512)
        if (includePng) {
            System.arraycopy(pngBytes, 0, dataStream, 0, pngBytes.size)
        }

        // Sectors: 0=FAT, 1=Dir, 2..3=WordDocument(1024B), 4=1Table(512B), 5=Data(512B)
        val totalSectors = 6
        val file = ByteArray((1 + totalSectors) * sectorSize)
        val hdr = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val magic = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )
        System.arraycopy(magic, 0, file, 0, 8)
        hdr.putShort(0x1E, 9) // sectorSize = 2^9 = 512
        hdr.putShort(0x20, 6) // miniSectorSize = 64
        hdr.putInt(0x2C, 1) // numFatSectors
        hdr.putInt(0x30, 1) // firstDirSector
        hdr.putInt(0x38, 4096) // miniStreamCutoff
        hdr.putInt(0x3C, 0xFFFFFFFE.toInt()) // no miniFAT
        hdr.putInt(0x44, 0xFFFFFFFE.toInt()) // no extra DIFAT
        for (i in 0 until 109) hdr.putInt(0x4C + i * 4, 0xFFFFFFFF.toInt())
        hdr.putInt(0x4C, 0) // FAT at sector 0

        val eoc = 0xFFFFFFFE.toInt()
        val fat = ByteBuffer.wrap(file, 1 * sectorSize, sectorSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 128) fat.putInt(i * 4, 0xFFFFFFFF.toInt())
        fat.putInt(0 * 4, 0xFFFFFFFD.toInt()) // FAT sector
        fat.putInt(1 * 4, eoc) // Dir
        fat.putInt(2 * 4, 3) // WordDocument s2 -> s3
        fat.putInt(3 * 4, eoc)
        fat.putInt(4 * 4, eoc) // 1Table
        fat.putInt(5 * 4, eoc) // Data

        fun writeDirEntry(slot: Int, name: String, type: Int, startSect: Int, size: Int) {
            val base = 2 * sectorSize + slot * 128
            val nameUtf16 = (name + "\u0000").toByteArray(Charsets.UTF_16LE)
            System.arraycopy(nameUtf16, 0, file, base, nameUtf16.size)
            val dbuf = ByteBuffer.wrap(file, base, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
            dbuf.putShort(0x40, nameUtf16.size.toShort())
            dbuf.put(0x42, type.toByte())
            dbuf.putInt(0x74, startSect)
            dbuf.putInt(0x78, size)
        }
        writeDirEntry(0, "Root Entry", 5, eoc, 0)
        writeDirEntry(1, "WordDocument", 2, 2, wordDoc.size)
        writeDirEntry(2, "1Table", 2, 4, tableStream.size)
        writeDirEntry(3, "Data", 2, 5, if (includePng) dataStream.size else 0)

        System.arraycopy(wordDoc, 0, file, 3 * sectorSize, wordDoc.size)
        System.arraycopy(tableStream, 0, file, 5 * sectorSize, tableStream.size)
        System.arraycopy(dataStream, 0, file, 6 * sectorSize, dataStream.size)
        return file
    }
}
