package com.examhelper.shua.data.export

import com.examhelper.shua.data.ingest.TextDecoder
import com.examhelper.shua.data.model.BankJsonImport
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.ShuaBankFile
import com.examhelper.shua.data.storage.QuestionImageStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.qbk` 带配图题库压缩包：`bank.json` + `images/<filename>`。
 * 无配图的题库仍导出纯 `.json`；含配图题库导出为 `.qbk`，导入时同时兼容 `.json` 与 `.qbk`。
 */
object QbkArchive {
    const val EXTENSION = ".qbk"
    const val BANK_JSON = "bank.json"
    const val IMAGES_DIR = "images/"

    data class ParsedQbk(
        val bank: ShuaBankFile,
        val images: Map<String, ByteArray>
    )

    fun isQbkZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    fun build(bankJsonBytes: ByteArray, images: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(BANK_JSON))
            zip.write(bankJsonBytes)
            zip.closeEntry()

            images.forEach { (name, imgBytes) ->
                if (QuestionImageStore.isValidFileName(name) && imgBytes.isNotEmpty()) {
                    zip.putNextEntry(ZipEntry("$IMAGES_DIR$name"))
                    zip.write(imgBytes)
                    zip.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    fun read(bytes: ByteArray, fallbackName: String? = null): ParsedQbk {
        if (!isQbkZip(bytes)) {
            throw IllegalArgumentException("所选文件不是有效的 .qbk 题库包")
        }
        var bankJsonBytes: ByteArray? = null
        val images = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val cleanName = entry.name.replace('\\', '/').trimStart('/')
                    when {
                        cleanName.equals(BANK_JSON, ignoreCase = true) -> {
                            bankJsonBytes = zip.readBytes()
                        }
                        cleanName.startsWith(IMAGES_DIR, ignoreCase = true) -> {
                            val base = cleanName.substringAfter(IMAGES_DIR)
                            if (QuestionImageStore.isValidFileName(base)) {
                                images[base] = zip.readBytes()
                            }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val jsonBytes = bankJsonBytes
            ?: throw IllegalArgumentException(".qbk 题库包缺少 $BANK_JSON")
        val text = TextDecoder.decode(jsonBytes)
        val bank = try {
            JsonCodec.json.decodeFromString<ShuaBankFile>(text)
        } catch (_: Exception) {
            BankJsonImport.parse(text, fallbackName = fallbackName.orEmpty())
        }
        return ParsedQbk(bank = bank, images = images)
    }
}
