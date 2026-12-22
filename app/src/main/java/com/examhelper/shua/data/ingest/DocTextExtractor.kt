package com.examhelper.shua.data.ingest

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.security.MessageDigest
import kotlin.math.min

/**
 * 纯 Kotlin 零依赖的旧版 `.doc` 提取器（Word 97-2003 OLE2/CFB + 常见伪 `.doc` 兼容）。
 *
 * 支持：
 * 1. 改后缀的 `.docx` (`PK\x03\x04`) → 转交 [DocxTextExtractor]；
 * 2. RTF (`{\rtf`) → 轻量去控制词提取正文（支持 `\'xx` 与 `\uN`）；
 * 3. HTML/MHTML → 剥离标签提取正文；
 * 4. 标准二进制 OLE2/MS-DOC → 解析 CFB 扇区链、FIB、Piece Table（CP1252/UTF-16LE）、
 *    清洗域代码/表格控制符，并在 [saveImage] 非空时扫描内嵌 PNG/JPEG 配图回填 `[[IMG:...]]`。
 */
object DocTextExtractor {

    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )
    private const val END_OF_CHAIN = 0xFFFFFFFE.toInt()
    private const val FREE_SECT = 0xFFFFFFFF.toInt()
    private const val MAX_SECTORS = 200_000
    private val CP1252: Charset = runCatching { Charset.forName("windows-1252") }
        .getOrDefault(Charsets.ISO_8859_1)
    private val GBK: Charset = runCatching { Charset.forName("GB18030") }
        .getOrDefault(CP1252)

    fun isOle2(bytes: ByteArray): Boolean =
        bytes.size >= OLE2_MAGIC.size && OLE2_MAGIC.indices.all { bytes[it] == OLE2_MAGIC[it] }

    fun extract(bytes: ByteArray): String = extractWithImages(bytes, null)

    fun extractWithImages(
        bytes: ByteArray,
        saveImage: ((ext: String, imgBytes: ByteArray) -> String?)?
    ): String {
        if (bytes.size < 4) throw IllegalArgumentException(".doc 文件为空或已损坏")

        // 1. 伪 .doc：实际是 docx
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return if (saveImage != null) {
                DocxTextExtractor.extractWithImages(bytes, saveImage)
            } else {
                DocxTextExtractor.extract(bytes)
            }
        }

        // 2. 伪 .doc：RTF
        val headAscii = String(bytes, 0, min(bytes.size, 256), Charsets.ISO_8859_1).trimStart()
        if (headAscii.startsWith("{\\rtf", ignoreCase = true)) {
            val text = extractRtf(bytes)
            if (text.isBlank()) throw IllegalArgumentException("RTF 文档中没有找到可读文本")
            return text
        }

        // 3. 伪 .doc：HTML / MHTML
        val headLower = headAscii.lowercase()
        if (headLower.startsWith("<html") || headLower.startsWith("<!doctype") ||
            headLower.startsWith("mime-version:") || headLower.startsWith("<meta")
        ) {
            val text = extractHtml(TextDecoder.decode(bytes))
            if (text.isBlank()) throw IllegalArgumentException("HTML 文档中没有找到可读文本")
            return text
        }

        // 4. 标准二进制 OLE2 / MS-DOC
        if (!isOle2(bytes)) {
            throw IllegalArgumentException("无法识别该 .doc 文件格式，请在 Word 中另存为 .docx 后导入")
        }

        val cfb = Ole2Reader(bytes)
        val wordDoc = cfb.readStream("WordDocument")
            ?: throw IllegalArgumentException(".doc 中未找到 WordDocument 数据流（可能并非 Word 文档）")
        if (wordDoc.size < 0x01AA) throw IllegalArgumentException(".doc 文件头不完整")

        val fib = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        val flags = fib.getShort(0x000A).toInt() and 0xFFFF
        val fEncrypted = (flags and 0x0100) != 0
        if (fEncrypted) {
            throw IllegalArgumentException("加密的 .doc 文件暂不支持，请取消密码或另存为 .docx 后导入")
        }
        val fWhichTblStm = (flags and 0x0200) != 0
        val tableStreamName = if (fWhichTblStm) "1Table" else "0Table"
        val tableStream = cfb.readStream(tableStreamName)
            ?: cfb.readStream(if (fWhichTblStm) "0Table" else "1Table")
            ?: throw IllegalArgumentException(".doc 中缺少 $tableStreamName 表流")

        val ccpText = fib.getInt(0x004C)
        val fcClx = fib.getInt(0x01A2)
        val lcbClx = fib.getInt(0x01A6)
        if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > tableStream.size) {
            throw IllegalArgumentException(".doc 缺少有效的文本片段表（CLX），请另存为 .docx 后导入")
        }

        val rawText = readPieceTableText(wordDoc, tableStream, fcClx, lcbClx, ccpText)
        val savedImages = if (saveImage != null) {
            extractEmbeddedImages(cfb.readStream("Data"), wordDoc, saveImage)
        } else {
            emptyList()
        }
        val cleaned = cleanWordText(rawText, savedImages)
        if (cleaned.isBlank()) throw IllegalArgumentException(".doc 中没有找到文本内容")
        return cleaned
    }

    private fun readPieceTableText(
        wordDoc: ByteArray,
        tableStream: ByteArray,
        fcClx: Int,
        lcbClx: Int,
        ccpText: Int
    ): String {
        val buf = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        var pos = fcClx
        val end = fcClx + lcbClx
        // 跳过可选的 Prc (0x01) 记录，直到 Pcdt (0x02)
        while (pos < end && tableStream[pos].toInt() == 0x01) {
            pos += 1
            if (pos + 2 > end) return ""
            val cbGrpprl = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2 + cbGrpprl
        }
        if (pos >= end || tableStream[pos].toInt() != 0x02) {
            throw IllegalArgumentException(".doc 片段表格式不受支持，请另存为 .docx 后导入")
        }
        pos += 1
        if (pos + 4 > end) throw IllegalArgumentException(".doc 片段表长度异常")
        val lcbPlcPcd = buf.getInt(pos)
        pos += 4
        if (lcbPlcPcd < 16 || pos + lcbPlcPcd > end) {
            throw IllegalArgumentException(".doc 片段表边界越界")
        }

        // PlcPcd 包含 (n+1) 个 4 字节 CP + n 个 8 字节 Pcd
        val n = (lcbPlcPcd - 4) / 12
        if (n <= 0) return ""
        val sb = StringBuilder()
        var totalChars = 0
        for (i in 0 until n) {
            val cpStart = buf.getInt(pos + i * 4)
            val cpEnd = buf.getInt(pos + (i + 1) * 4)
            val charCount = cpEnd - cpStart
            if (charCount <= 0) continue

            val pcdOffset = pos + (n + 1) * 4 + i * 8
            val fcRaw = buf.getInt(pcdOffset + 2)
            val isCompressed = (fcRaw and 0x40000000) != 0
            val fcMasked = fcRaw and 0x3FFFFFFF

            val piece = if (isCompressed) {
                val byteStart = fcMasked / 2
                val byteLen = charCount
                if (byteStart < 0 || byteStart + byteLen > wordDoc.size) continue
                String(wordDoc, byteStart, byteLen, CP1252)
            } else {
                val byteStart = fcMasked
                val byteLen = charCount * 2
                if (byteStart < 0 || byteStart + byteLen > wordDoc.size) continue
                String(wordDoc, byteStart, byteLen, Charsets.UTF_16LE)
            }

            if (ccpText > 0 && totalChars + piece.length > ccpText) {
                sb.append(piece.substring(0, (ccpText - totalChars).coerceAtLeast(0)))
                break
            } else {
                sb.append(piece)
                totalChars += piece.length
            }
        }
        return sb.toString()
    }

    internal fun cleanWordText(raw: String, images: List<String>): String {
        val sb = StringBuilder()
        var fieldDepth = 0
        var inFieldResult = false
        var imgIndex = 0
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when (ch) {
                '\u0013' -> { // 域开始：跳过指令部分
                    fieldDepth++
                    inFieldResult = false
                }
                '\u0014' -> { // 域分隔：进入可见结果
                    if (fieldDepth > 0) inFieldResult = true
                }
                '\u0015' -> { // 域结束
                    if (fieldDepth > 0) fieldDepth--
                    if (fieldDepth == 0) inFieldResult = false
                }
                '\u0001', '\u0008' -> { // 内嵌图片/对象锚点
                    if (fieldDepth == 0 || inFieldResult) {
                        val imgName = images.getOrNull(imgIndex)
                        if (imgName != null) {
                            if (sb.isNotEmpty() && sb.last() != '\n') sb.appendLine()
                            sb.appendLine("[[IMG:$imgName]]")
                            imgIndex++
                        }
                    }
                }
                '\r' -> {
                    if (fieldDepth == 0 || inFieldResult) sb.append('\n')
                    if (i + 1 < raw.length && raw[i + 1] == '\n') i++
                }
                '\u000B', '\u000C' -> { // 软换行 / 分页
                    if (fieldDepth == 0 || inFieldResult) sb.append('\n')
                }
                '\u0007' -> { // 表格单元格/行分隔
                    if (fieldDepth == 0 || inFieldResult) {
                        if (i + 1 < raw.length && raw[i + 1] == '\u0007') {
                            sb.append('\n')
                            i++
                        } else {
                            sb.append('\t')
                        }
                    }
                }
                else -> {
                    if ((fieldDepth == 0 || inFieldResult) && (ch >= ' ' || ch == '\n' || ch == '\t')) {
                        sb.append(ch)
                    }
                }
            }
            i++
        }
        // 若正文中锚点数少于实际提取的图片数，避免丢图
        while (imgIndex < images.size) {
            if (sb.isNotEmpty() && sb.last() != '\n') sb.appendLine()
            sb.appendLine("[[IMG:${images[imgIndex]}]]")
            imgIndex++
        }
        return sb.toString()
            .lines()
            .map { it.trimEnd() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /** 扫描 Data / WordDocument 流中常见的内嵌 PNG 与 JPEG 图像块并去重保存。 */
    private fun extractEmbeddedImages(
        dataStream: ByteArray?,
        wordDoc: ByteArray,
        saveImage: (ext: String, imgBytes: ByteArray) -> String?
    ): List<String> {
        val result = mutableListOf<String>()
        val seenHashes = hashSetOf<String>()
        val streams = listOfNotNull(dataStream, wordDoc)

        fun trySave(ext: String, slice: ByteArray) {
            if (slice.size < 64) return
            val hash = sha1Hex(slice)
            if (!seenHashes.add(hash)) return
            saveImage(ext, slice)?.let { result += it }
        }

        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        val pngIend = byteArrayOf(
            0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
        )

        for (src in streams) {
            // PNG
            var pos = 0
            while (pos < src.size - pngHeader.size) {
                val start = indexOfBytes(src, pngHeader, pos)
                if (start < 0) break
                val end = indexOfBytes(src, pngIend, start + pngHeader.size)
                if (end < 0) break
                val stop = end + pngIend.size
                trySave("png", src.copyOfRange(start, stop))
                pos = stop
            }
            // JPEG（SOI FF D8 FF ... EOI FF D9）
            pos = 0
            while (pos < src.size - 4) {
                val start = indexOfJpegSoi(src, pos)
                if (start < 0) break
                val end = indexOfJpegEoi(src, start + 3)
                if (end < 0 || end - start > 10 * 1024 * 1024) {
                    pos = start + 3
                    continue
                }
                trySave("jpg", src.copyOfRange(start, end + 2))
                pos = end + 2
            }
        }
        return result
    }

    private fun indexOfBytes(src: ByteArray, pattern: ByteArray, fromIndex: Int): Int {
        val limit = src.size - pattern.size
        var i = fromIndex
        while (i <= limit) {
            var ok = true
            for (j in pattern.indices) {
                if (src[i + j] != pattern[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return i
            i++
        }
        return -1
    }

    private fun indexOfJpegSoi(src: ByteArray, fromIndex: Int): Int {
        var i = fromIndex
        val limit = src.size - 4
        while (i <= limit) {
            if ((src[i].toInt() and 0xFF) == 0xFF &&
                (src[i + 1].toInt() and 0xFF) == 0xD8 &&
                (src[i + 2].toInt() and 0xFF) == 0xFF &&
                (src[i + 3].toInt() and 0xFF) in 0xE0..0xEF
            ) return i
            i++
        }
        return -1
    }

    private fun indexOfJpegEoi(src: ByteArray, fromIndex: Int): Int {
        var i = fromIndex
        val limit = src.size - 2
        while (i <= limit) {
            if ((src[i].toInt() and 0xFF) == 0xFF && (src[i + 1].toInt() and 0xFF) == 0xD9) return i
            i++
        }
        return -1
    }

    private fun sha1Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }

    // ---------- 伪 .doc：轻量 RTF 与 HTML 提取 ----------

    internal fun extractRtf(bytes: ByteArray): String {
        val s = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var depth = 0
        val skipStack = ArrayDeque<Boolean>()
        val hexBuf = mutableListOf<Byte>()

        fun flushHex() {
            if (hexBuf.isNotEmpty()) {
                out.append(String(hexBuf.toByteArray(), GBK))
                hexBuf.clear()
            }
        }

        val skipGroups = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "datastore", "themedata", "xmlnstbl")
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when (ch) {
                '{' -> {
                    flushHex()
                    depth++
                    val parentSkip = skipStack.lastOrNull() == true
                    var shouldSkip = parentSkip
                    if (!shouldSkip && i + 1 < s.length && s[i + 1] == '\\') {
                        val rest = s.substring(i + 2, min(s.length, i + 20)).lowercase()
                        if (rest.startsWith("*") || skipGroups.any { rest.startsWith(it) }) {
                            shouldSkip = true
                        }
                    }
                    skipStack.addLast(shouldSkip)
                }
                '}' -> {
                    flushHex()
                    if (skipStack.isNotEmpty()) skipStack.removeLast()
                    depth = (depth - 1).coerceAtLeast(0)
                }
                '\\' -> {
                    if (i + 1 >= s.length) break
                    val next = s[i + 1]
                    val skipping = skipStack.lastOrNull() == true
                    when (next) {
                        '\'' -> {
                            val hex = s.substring(i + 2, min(s.length, i + 4))
                            val byteVal = hex.toIntOrNull(16)
                            if (!skipping && byteVal != null) {
                                hexBuf += byteVal.toByte()
                            }
                            i += 3
                        }
                        '\\', '{', '}' -> {
                            flushHex()
                            if (!skipping) out.append(next)
                            i++
                        }
                        else -> {
                            flushHex()
                            if (next.isLetter()) {
                                var j = i + 1
                                while (j < s.length && s[j].isLetter()) j++
                                val word = s.substring(i + 1, j).lowercase()
                                var k = j
                                if (k < s.length && (s[k] == '-' || s[k].isDigit())) {
                                    k++
                                    while (k < s.length && s[k].isDigit()) k++
                                }
                                val param = if (k > j) s.substring(j, k).toIntOrNull() else null
                                if (k < s.length && s[k] == ' ') k++
                                if (!skipping) {
                                    when (word) {
                                        "par", "line" -> out.append('\n')
                                        "tab" -> out.append('\t')
                                        "u" -> if (param != null) {
                                            val code = if (param < 0) param + 65536 else param
                                            out.append(code.toChar())
                                            if (k < s.length && s[k] == '?') k++
                                        }
                                    }
                                }
                                i = k - 1
                            }
                        }
                    }
                }
                '\r', '\n' -> {
                    flushHex()
                }
                else -> {
                    flushHex()
                    if (skipStack.lastOrNull() != true) out.append(ch)
                }
            }
            i++
        }
        flushHex()
        return out.toString().lines().joinToString("\n") { it.trimEnd() }.trim()
    }

    private fun extractHtml(html: String): String {
        val noScripts = html
            .replace(Regex("""<(script|style)[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<(br|p|div|li|tr|h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</(p|div|li|tr|h[1-6])>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
        return noScripts.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    // ---------- 最小 OLE2 / CFB 容器读取器 ----------

    private class Ole2Reader(private val bytes: ByteArray) {
        private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        private val sectorSize = 1 shl (buf.getShort(0x1E).toInt() and 0xFFFF)
        private val miniSectorSize = 1 shl (buf.getShort(0x20).toInt() and 0xFFFF)
        private val firstDirSector = buf.getInt(0x30)
        private val miniStreamCutoff = buf.getInt(0x38)
        private val firstMiniFatSector = buf.getInt(0x3C)
        private val numMiniFatSectors = buf.getInt(0x40)
        private val firstDifatSector = buf.getInt(0x44)
        private val numDifatSectors = buf.getInt(0x48)

        private val fat: IntArray
        private val miniFat: IntArray
        private val dirEntries: List<DirEntry>
        private val rootMiniStream: ByteArray

        data class DirEntry(
            val name: String,
            val type: Int,
            val startSector: Int,
            val size: Long
        )

        init {
            val difat = mutableListOf<Int>()
            for (i in 0 until 109) {
                val s = buf.getInt(0x4C + i * 4)
                if (s != FREE_SECT && s != END_OF_CHAIN && s >= 0) difat += s
            }
            var curDifat = firstDifatSector
            var difatRead = 0
            while (curDifat >= 0 && curDifat != END_OF_CHAIN && curDifat != FREE_SECT && difatRead < numDifatSectors) {
                val off = sectorOffset(curDifat)
                if (off + sectorSize > bytes.size) break
                val entriesPerSector = sectorSize / 4 - 1
                for (i in 0 until entriesPerSector) {
                    val s = buf.getInt(off + i * 4)
                    if (s != FREE_SECT && s != END_OF_CHAIN && s >= 0) difat += s
                }
                curDifat = buf.getInt(off + entriesPerSector * 4)
                difatRead++
            }

            val fatList = mutableListOf<Int>()
            for (sect in difat) {
                val off = sectorOffset(sect)
                if (off + sectorSize > bytes.size) continue
                for (i in 0 until sectorSize / 4) {
                    fatList += buf.getInt(off + i * 4)
                }
            }
            fat = fatList.toIntArray()

            val dirBytes = readRegularChain(firstDirSector, -1L)
            val entries = mutableListOf<DirEntry>()
            val entryCount = dirBytes.size / 128
            val dbuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until entryCount) {
                val eOff = i * 128
                val type = dirBytes[eOff + 0x42].toInt() and 0xFF
                if (type == 0) continue
                val nameLen = dbuf.getShort(eOff + 0x40).toInt() and 0xFFFF
                val actualLen = (nameLen - 2).coerceIn(0, 62)
                val name = String(dirBytes, eOff, actualLen, Charsets.UTF_16LE)
                val startSect = dbuf.getInt(eOff + 0x74)
                val sizeLow = dbuf.getInt(eOff + 0x78).toLong() and 0xFFFFFFFFL
                entries += DirEntry(name, type, startSect, sizeLow)
            }
            dirEntries = entries

            miniFat = if (firstMiniFatSector >= 0 && firstMiniFatSector != END_OF_CHAIN && numMiniFatSectors > 0) {
                val mfBytes = readRegularChain(firstMiniFatSector, (numMiniFatSectors.toLong() * sectorSize))
                val mfBuf = ByteBuffer.wrap(mfBytes).order(ByteOrder.LITTLE_ENDIAN)
                IntArray(mfBytes.size / 4) { mfBuf.getInt(it * 4) }
            } else {
                IntArray(0)
            }

            val root = dirEntries.firstOrNull { it.type == 5 }
            rootMiniStream = if (root != null && root.startSector >= 0 && root.size > 0) {
                readRegularChain(root.startSector, root.size)
            } else {
                ByteArray(0)
            }
        }

        fun readStream(name: String): ByteArray? {
            val entry = dirEntries.firstOrNull { it.name.equals(name, ignoreCase = true) && it.type == 2 }
                ?: return null
            if (entry.size <= 0L) return ByteArray(0)
            return if (entry.size < miniStreamCutoff && rootMiniStream.isNotEmpty() && miniFat.isNotEmpty()) {
                readMiniChain(entry.startSector, entry.size)
            } else {
                readRegularChain(entry.startSector, entry.size)
            }
        }

        private fun sectorOffset(sect: Int): Int = (sect + 1) * sectorSize

        private fun readRegularChain(startSector: Int, expectedSize: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var cur = startSector
            var steps = 0
            while (cur >= 0 && cur != END_OF_CHAIN && cur != FREE_SECT && steps < MAX_SECTORS) {
                val off = sectorOffset(cur)
                if (off < 0 || off >= bytes.size) break
                val take = min(sectorSize, bytes.size - off)
                out.write(bytes, off, take)
                if (expectedSize in 1..out.size().toLong()) break
                cur = if (cur < fat.size) fat[cur] else END_OF_CHAIN
                steps++
            }
            val arr = out.toByteArray()
            return if (expectedSize in 0 until arr.size.toLong()) arr.copyOf(expectedSize.toInt()) else arr
        }

        private fun readMiniChain(startMiniSector: Int, expectedSize: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var cur = startMiniSector
            var steps = 0
            while (cur >= 0 && cur != END_OF_CHAIN && cur != FREE_SECT && steps < MAX_SECTORS) {
                val off = cur * miniSectorSize
                if (off < 0 || off >= rootMiniStream.size) break
                val take = min(miniSectorSize, rootMiniStream.size - off)
                out.write(rootMiniStream, off, take)
                if (expectedSize in 1..out.size().toLong()) break
                cur = if (cur < miniFat.size) miniFat[cur] else END_OF_CHAIN
                steps++
            }
            val arr = out.toByteArray()
            return if (expectedSize in 0 until arr.size.toLong()) arr.copyOf(expectedSize.toInt()) else arr
        }
    }
}
