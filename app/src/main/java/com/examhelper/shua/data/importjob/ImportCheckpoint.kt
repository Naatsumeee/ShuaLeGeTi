package com.examhelper.shua.data.importjob

import com.examhelper.shua.data.ocr.OcrTier
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun File.replaceTextAtomically(text: String) {
    val temp = File.createTempFile("imp", ".pending", parentFile)
    try {
        temp.outputStream().use { it.write(text.toByteArray()); it.fd.sync() }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { temp.delete() }
}

/** Only expose the bytes whose page number has also been committed. */
internal class ImportCheckpoint(
    val raw: File, private val progress: File, private val tier: OcrTier = OcrTier.PRECISE
) {
    fun restore(first: Int): Pair<Int,String> {
        if (!raw.exists()) return first to ""
        val mark = if (progress.exists()) progress.readText().trim() else ""
        val fields = mark.split(':')
        if (mark.isNotEmpty()) {
            val saved = fields.getOrNull(2) ?: OcrTier.PRECISE.name
            check(saved == tier.profileId) { "识别档位或版本与断点不一致，已保留原进度；请使用原配置，或新建导入任务" }
            check(fields.size <= 3 && fields.first().toIntOrNull() != null) { "识别断点不完整，请核对原文件" }
        }
        val page = fields.first().toIntOrNull() ?: 0
        val length = when {
            page < first -> 0L
            ':' in mark -> fields[1].toLong()
            else -> { // v1232 only stored the last page. Discard an uncommitted trailing page.
                val text = raw.readText()
                val pos = Regex("(?m)^\\[\\[PG:${page+1}]]").find(text)?.range?.first
                if (pos == null) raw.length() else text.substring(0,pos).toByteArray().size.toLong()
            }
        }
        check(length in 0..raw.length()) { "识别断点不完整，请核对原文件" }
        if (length != raw.length()) RandomAccessFile(raw,"rw").use { it.setLength(length) }
        return maxOf(first,page+1) to raw.readText()
    }

    fun commit(page: Int, delta: String): Long {
        raw.outputStreamAppend(delta)
        val bytes = raw.length()
        progress.replaceTextAtomically("$page:$bytes:${tier.profileId}")
        return bytes
    }

    private fun File.outputStreamAppend(delta: String) {
        java.io.FileOutputStream(this, true).use { it.write(delta.toByteArray()); it.fd.sync() }
    }
}