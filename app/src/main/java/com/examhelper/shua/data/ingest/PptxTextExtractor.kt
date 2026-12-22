package com.examhelper.shua.data.ingest

import java.util.zip.ZipInputStream

/**
 * 纯 JVM 的 PPTX 正文/表格/演讲者备注/配图提取器（零第三方依赖）。
 *
 * DrawingML 幻灯片使用 `<a:p>/<a:t>/<a:br>/<a:tab>/<a:blip>`，去掉命名空间前缀后
 * 与 [SimpleWordXmlParser] 完全同构，可直接复用。
 */
object PptxTextExtractor {

    private val SLIDE_ENTRY_RE = Regex("""^ppt/slides/slide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
    private val SLIDE_RELS_RE = Regex("""^ppt/slides/_rels/slide(\d+)\.xml\.rels$""", RegexOption.IGNORE_CASE)
    private val REL_TAG_RE = Regex("""<Relationship\b([^>]+)/?>""", RegexOption.IGNORE_CASE)
    private val ATTR_ID_RE = Regex("""\bId\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_TARGET_RE = Regex("""\bTarget\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SLD_ID_RE = Regex("""<[^>]*sldId\b[^>]*r:id\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun isPptx(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        return runCatching {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    val name = e.name.replace('\\', '/').trimStart('/').lowercase()
                    if (name == "ppt/presentation.xml" || SLIDE_ENTRY_RE.matches(name)) return true
                    e = zip.nextEntry
                }
            }
            false
        }.getOrDefault(false)
    }

    fun extract(bytes: ByteArray): String = extractWithImages(bytes, null)

    fun extractWithImages(
        bytes: ByteArray,
        saveImage: ((ext: String, imgBytes: ByteArray) -> String?)?
    ): String {
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) {
            throw IllegalArgumentException("这不是有效的 pptx 文件（扩展名可能被改过）")
        }
        var presentationXml: String? = null
        var presentationRelsXml: String? = null
        val slides = hashMapOf<String, String>()       // normalized lowercase path -> xml
        val slideRels = hashMapOf<String, String>()    // slide path -> rels xml
        val notes = hashMapOf<String, String>()        // notes path -> xml
        val media = hashMapOf<String, ByteArray>()     // normalized lowercase path -> bytes

        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    val lower = name.lowercase()
                    when {
                        lower == "ppt/presentation.xml" -> presentationXml = zip.readBytes().toString(Charsets.UTF_8)
                        lower == "ppt/_rels/presentation.xml.rels" -> presentationRelsXml = zip.readBytes().toString(Charsets.UTF_8)
                        SLIDE_ENTRY_RE.matches(lower) -> slides[lower] = zip.readBytes().toString(Charsets.UTF_8)
                        SLIDE_RELS_RE.matches(lower) -> {
                            val num = SLIDE_RELS_RE.find(lower)!!.groupValues[1]
                            slideRels["ppt/slides/slide$num.xml"] = zip.readBytes().toString(Charsets.UTF_8)
                        }
                        lower.startsWith("ppt/notesslides/") && lower.endsWith(".xml") -> {
                            notes[lower] = zip.readBytes().toString(Charsets.UTF_8)
                        }
                        lower.startsWith("ppt/media/") && saveImage != null -> {
                            media[lower] = zip.readBytes()
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }

        if (slides.isEmpty()) throw IllegalArgumentException("pptx 中没有找到幻灯片内容")
        val orderedSlidePaths = resolveSlideOrder(presentationXml, presentationRelsXml, slides.keys)
        val savedCache = hashMapOf<String, String?>()

        val out = StringBuilder()
        orderedSlidePaths.forEachIndexed { idx, slidePath ->
            val xml = slides[slidePath] ?: return@forEachIndexed
            val relsMap = slideRels[slidePath]?.let { parseRels(it, "ppt/slides") }.orEmpty()
            val slideText = SimpleWordXmlParser.parse(xml) { relId ->
                if (saveImage == null) return@parse null
                val target = relsMap[relId]?.lowercase() ?: return@parse null
                if (!target.startsWith("ppt/media/")) return@parse null
                savedCache.getOrPut(target) {
                    val imgBytes = media[target] ?: return@getOrPut null
                    val ext = target.substringAfterLast('.', "").lowercase()
                    saveImage(ext, imgBytes)
                }
            }.trim()

            // 演讲者备注（答案与解析常放在备注里）
            val noteTarget = relsMap.values.firstOrNull {
                val l = it.lowercase()
                l.startsWith("ppt/notesslides/") && l.endsWith(".xml")
            }?.lowercase()
            val noteText = noteTarget?.let { notes[it] }?.let { SimpleWordXmlParser.parse(it).trim() }
                ?.takeIf { it.isNotBlank() }

            if (slideText.isNotBlank() || noteText != null) {
                out.appendLine("[[PG:${idx + 1}]]")
                if (slideText.isNotBlank()) out.appendLine(slideText)
                if (noteText != null) {
                    out.appendLine("【备注】")
                    out.appendLine(noteText)
                }
            }
        }

        val result = out.toString().trim()
        if (result.isBlank()) throw IllegalArgumentException("pptx 中没有找到文本内容")
        return result
    }

    private fun resolveSlideOrder(
        presentationXml: String?,
        presentationRelsXml: String?,
        available: Set<String>
    ): List<String> {
        if (presentationXml != null && presentationRelsXml != null) {
            val relMap = parseRels(presentationRelsXml, "ppt")
            val ordered = SLD_ID_RE.findAll(presentationXml)
                .mapNotNull { relMap[it.groupValues[1]]?.lowercase() }
                .filter { it in available }
                .distinct()
                .toList()
            if (ordered.isNotEmpty()) return ordered
        }
        return available.sortedBy { path ->
            SLIDE_ENTRY_RE.find(path)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
        }
    }

    private fun parseRels(relsXml: String, baseDir: String): Map<String, String> {
        val map = hashMapOf<String, String>()
        REL_TAG_RE.findAll(relsXml).forEach { m ->
            val attrs = m.groupValues[1]
            val id = ATTR_ID_RE.find(attrs)?.groupValues?.get(1) ?: return@forEach
            val rawTarget = ATTR_TARGET_RE.find(attrs)?.groupValues?.get(1) ?: return@forEach
            map[id] = resolveRelativePath(baseDir, rawTarget)
        }
        return map
    }

    private fun resolveRelativePath(baseDir: String, rawTarget: String): String {
        val cleaned = rawTarget.replace('\\', '/')
        if (cleaned.startsWith("/")) return cleaned.trimStart('/')
        val parts = baseDir.split('/').filter { it.isNotEmpty() }.toMutableList()
        for (seg in cleaned.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }
}
