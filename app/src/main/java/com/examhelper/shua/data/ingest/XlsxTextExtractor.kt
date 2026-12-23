package com.examhelper.shua.data.ingest

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * 零第三方依赖 `.xlsx` 读取器（纯 JVM，基于 ZipInputStream + 轻量 XML 扫描）。
 * 支持 sharedStrings、inlineStr、str/b/n 数值单元格、稀疏列字母对齐与多工作表。
 */
object XlsxTextExtractor {

    private val entryTagRe = Regex("""(?is)<(?:\w+:)?si\b[^>]*>(.*?)</(?:\w+:)?si>""")
    private val textTagRe = Regex("""(?is)<(?:\w+:)?t\b[^>]*>(.*?)</(?:\w+:)?t>""")
    private val rowTagRe = Regex("""(?is)<(?:\w+:)?row\b[^>]*>(.*?)</(?:\w+:)?row>""")
    private val cellTagRe = Regex("""(?is)<(?:\w+:)?c\b([^>]*)(?:>(.*?)</(?:\w+:)?c>|/>)""")
    private val attrRefRe = Regex("""\br\s*=\s*"([^"]+)"""")
    private val attrTypeRe = Regex("""\bt\s*=\s*"([^"]+)"""")
    private val valueTagRe = Regex("""(?is)<(?:\w+:)?v\b[^>]*>(.*?)</(?:\w+:)?v>""")
    private val sheetTagRe = Regex("""(?is)<(?:\w+:)?sheet\b([^>]*)/?>""")
    private val attrNameRe = Regex("""\bname\s*=\s*"([^"]+)"""")
    private val attrRidRe = Regex("""\br:id\s*=\s*"([^"]+)"""")
    private val relTagRe = Regex("""(?is)<(?:\w+:)?Relationship\b([^>]*)/?>""")
    private val attrIdRe = Regex("""\bId\s*=\s*"([^"]+)"""")
    private val attrTargetRe = Regex("""\bTarget\s*=\s*"([^"]+)"""")
    private val trailingDigitsRe = Regex("""\d+$""")
    private val sheetNumRe = Regex("""sheet(\d+)\.xml$""", RegexOption.IGNORE_CASE)

    fun isXlsx(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return false
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    val n = e.name.lowercase().replace('\\', '/')
                    if (n == "xl/workbook.xml" || n.startsWith("xl/worksheets/sheet")) return@use true
                }
                false
            }
        }.getOrDefault(false)
    }

    fun readSheets(bytes: ByteArray): List<Pair<String, List<List<String>>>> {
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val name = e.name.replace('\\', '/').trimStart('/')
                if (name.startsWith("xl/", ignoreCase = true) && !e.isDirectory) {
                    entries[name.lowercase()] = zis.readBytes()
                }
            }
        }
        val sharedStrings = entries["xl/sharedstrings.xml"]
            ?.let { parseSharedStrings(String(it, Charsets.UTF_8)) }
            .orEmpty()

        val orderedSheets = resolveSheetTargets(entries)
        val result = mutableListOf<Pair<String, List<List<String>>>>()
        for ((sheetName, pathKey) in orderedSheets) {
            val xmlBytes = entries[pathKey] ?: continue
            val rows = parseSheetXml(String(xmlBytes, Charsets.UTF_8), sharedStrings)
            if (rows.isNotEmpty()) {
                result += sheetName to rows
            }
        }
        return result
    }

    private fun resolveSheetTargets(entries: Map<String, ByteArray>): List<Pair<String, String>> {
        val relsXml = entries["xl/_rels/workbook.xml.rels"]?.let { String(it, Charsets.UTF_8) }
        val workbookXml = entries["xl/workbook.xml"]?.let { String(it, Charsets.UTF_8) }
        if (workbookXml != null && relsXml != null) {
            val targetByRid = HashMap<String, String>()
            relTagRe.findAll(relsXml).forEach { m ->
                val attrs = m.groupValues[1]
                val id = attrIdRe.find(attrs)?.groupValues?.get(1) ?: return@forEach
                val target = attrTargetRe.find(attrs)?.groupValues?.get(1) ?: return@forEach
                val normalized = target.replace('\\', '/').trimStart('/')
                val full = if (normalized.startsWith("xl/", ignoreCase = true)) normalized else "xl/$normalized"
                targetByRid[id] = full.lowercase()
            }
            val list = mutableListOf<Pair<String, String>>()
            sheetTagRe.findAll(workbookXml).forEach { m ->
                val attrs = m.groupValues[1]
                val name = attrNameRe.find(attrs)?.groupValues?.get(1)?.let(::decodeXml) ?: "Sheet"
                val rid = attrRidRe.find(attrs)?.groupValues?.get(1) ?: return@forEach
                val path = targetByRid[rid] ?: return@forEach
                if (path in entries) list += name to path
            }
            if (list.isNotEmpty()) return list
        }
        // 兜底：按 sheetN.xml 数字顺序读取
        return entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { sheetNumRe.find(it)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE }
            .mapIndexed { idx, k -> "Sheet${idx + 1}" to k }
    }

    private fun parseSharedStrings(xml: String): List<String> =
        entryTagRe.findAll(xml).map { m ->
            val body = m.groupValues[1]
            textTagRe.findAll(body).joinToString("") { decodeXml(it.groupValues[1]) }
        }.toList()

    private fun parseSheetXml(xml: String, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        rowTagRe.findAll(xml).forEach { rowMatch ->
            val rowBody = rowMatch.groupValues[1]
            val cells = mutableMapOf<Int, String>()
            var fallbackCol = 0
            cellTagRe.findAll(rowBody).forEach { cellMatch ->
                val attrs = cellMatch.groupValues[1]
                val body = cellMatch.groupValues.getOrNull(2).orEmpty()
                val ref = attrRefRe.find(attrs)?.groupValues?.get(1)
                val colIdx = ref?.let(::colIndexFromRef) ?: fallbackCol
                fallbackCol = colIdx + 1
                val type = attrTypeRe.find(attrs)?.groupValues?.get(1).orEmpty()
                val rawVal = when (type) {
                    "inlineStr" -> textTagRe.findAll(body).joinToString("") { decodeXml(it.groupValues[1]) }
                    "s" -> {
                        val sIdx = valueTagRe.find(body)?.groupValues?.get(1)?.trim()?.toIntOrNull()
                        if (sIdx != null) sharedStrings.getOrNull(sIdx).orEmpty() else ""
                    }
                    "b" -> if (valueTagRe.find(body)?.groupValues?.get(1)?.trim() == "1") "TRUE" else "FALSE"
                    else -> valueTagRe.find(body)?.groupValues?.get(1)?.let(::decodeXml).orEmpty()
                }.trim()
                if (rawVal.isNotEmpty()) cells[colIdx] = rawVal
            }
            if (cells.isNotEmpty()) {
                val maxCol = cells.keys.max()
                val rowList = List(maxCol + 1) { idx -> cells[idx].orEmpty() }
                rows += rowList
            }
        }
        return rows
    }

    private fun colIndexFromRef(ref: String): Int {
        val letters = ref.replace(trailingDigitsRe, "").uppercase()
        var idx = 0
        for (ch in letters) {
            if (ch in 'A'..'Z') {
                idx = idx * 26 + (ch - 'A' + 1)
            }
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun decodeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#xA;", "\n")
        .replace("&#10;", "\n")
        .replace("&#xD;", "\r")
        .replace("&#13;", "\r")
        .replace("&amp;", "&")
}
