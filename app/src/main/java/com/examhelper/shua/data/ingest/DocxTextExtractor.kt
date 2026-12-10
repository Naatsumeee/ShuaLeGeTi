package com.examhelper.shua.data.ingest

/**
 * 纯 JVM 的 DOCX 正文提取器（无 Android Context 依赖）。
 *
 * Word 的正文在 zip 成员 `word/document.xml` 里；段落 `<w:p>`、
 * 文本 `<w:t>`、制表 `<w:tab>`、换行 `<w:br>`。这里只抽正文，
 * 不碰图片/公式（它们会以空内容跳过，但不会破坏段落边界）。
 */
object DocxTextExtractor {

    fun extract(bytes: ByteArray): String {
        if (bytes.size < 4) throw IllegalArgumentException("docx 文件为空或已损坏")
        if (!(bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte())) {
            throw IllegalArgumentException("这不是有效的 docx 文件（扩展名可能被改过）")
        }
        val xml = readDocumentXml(bytes)
            ?: throw IllegalArgumentException("docx 中没有找到 word/document.xml")
        val text = parseXml(xml)
        if (text.isBlank()) throw IllegalArgumentException("docx 中没有找到文本内容")
        return text
    }

    fun extractWithImages(
        bytes: ByteArray,
        saveImage: (ext: String, imgBytes: ByteArray) -> String?
    ): String {
        if (bytes.size < 4) throw IllegalArgumentException("docx 文件为空或已损坏")
        if (!(bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte())) {
            throw IllegalArgumentException("这不是有效的 docx 文件（扩展名可能被改过）")
        }
        var docXml: ByteArray? = null
        var relsXml: ByteArray? = null
        val media = hashMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    when {
                        name.equals("word/document.xml", ignoreCase = true) -> docXml = zip.readBytes()
                        name.equals("word/_rels/document.xml.rels", ignoreCase = true) -> relsXml = zip.readBytes()
                        name.startsWith("word/media/", ignoreCase = true) -> {
                            media[name.lowercase()] = zip.readBytes()
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val xml = docXml ?: throw IllegalArgumentException("docx 中没有找到 word/document.xml")
        val relTargets = relsXml?.let { parseRelationships(it.toString(Charsets.UTF_8)) }.orEmpty()
        val savedCache = hashMapOf<String, String?>()
        val text = SimpleWordXmlParser.parse(xml.toString(Charsets.UTF_8)) { relId ->
            savedCache.getOrPut(relId) {
                val target = relTargets[relId] ?: return@getOrPut null
                val imgBytes = media[target.lowercase()] ?: return@getOrPut null
                val ext = target.substringAfterLast('.', "").lowercase()
                saveImage(ext, imgBytes)
            }
        }
        if (text.isBlank()) throw IllegalArgumentException("docx 中没有找到文本内容")
        return text
    }

    private fun parseRelationships(relsXml: String): Map<String, String> {
        val map = hashMapOf<String, String>()
        val relTagRe = Regex("""<Relationship\b([^>]+)/?>""", RegexOption.IGNORE_CASE)
        val idRe = Regex("""\bId\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val targetRe = Regex("""\bTarget\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        relTagRe.findAll(relsXml).forEach { m ->
            val attrs = m.groupValues[1]
            val id = idRe.find(attrs)?.groupValues?.get(1) ?: return@forEach
            val rawTarget = targetRe.find(attrs)?.groupValues?.get(1) ?: return@forEach
            val clean = rawTarget.replace('\\', '/').trimStart('/')
            val normalized = when {
                clean.startsWith("word/", ignoreCase = true) -> clean
                clean.startsWith("media/", ignoreCase = true) -> "word/$clean"
                else -> "word/$clean"
            }
            map[id] = normalized
        }
        return map
    }

    internal fun readDocumentXml(bytes: ByteArray): ByteArray? {
        if (bytes.size < 4) throw IllegalArgumentException("docx 文件为空或已损坏")
        if (!(bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte())) {
            throw IllegalArgumentException("这不是有效的 docx 文件（扩展名可能被改过）")
        }
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.equals("word/document.xml", ignoreCase = true)) {
                    return zip.readBytes()
                }
                entry = zip.nextEntry
            }
        }
        return null
    }

    internal fun parseXml(bytes: ByteArray): String {
        return SimpleWordXmlParser.parse(bytes.toString(Charsets.UTF_8))
    }
}
