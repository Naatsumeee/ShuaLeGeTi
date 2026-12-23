package com.examhelper.shua.data.ingest

/**
 * 零依赖 RFC 4180 CSV/TSV 解析器（纯 JVM）。
 * 支持 UTF-8 BOM、自动探测 `,` / `\t` / `;`、引号转义 `""` 与字段内换行。
 */
object CsvTableParser {

    fun parse(rawText: String, delimiter: Char? = null): List<List<String>> {
        val text = rawText.removePrefix("\uFEFF")
        if (text.isBlank()) return emptyList()
        val sep = delimiter ?: detectDelimiter(text)
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                        i++
                        continue
                    }
                } else {
                    field.append(c)
                    i++
                    continue
                }
            }
            when (c) {
                '"' -> {
                    if (field.isEmpty()) inQuotes = true
                    else field.append(c)
                }
                sep -> {
                    currentRow += field.toString().trim()
                    field.setLength(0)
                }
                '\r' -> {
                    currentRow += field.toString().trim()
                    field.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
                    currentRow.clear()
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                }
                '\n' -> {
                    currentRow += field.toString().trim()
                    field.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
                    currentRow.clear()
                }
                else -> field.append(c)
            }
            i++
        }
        currentRow += field.toString().trim()
        if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
        return rows
    }

    private fun detectDelimiter(text: String): Char {
        val sampleLines = text.lineSequence().filter { it.isNotBlank() }.take(5).toList()
        if (sampleLines.isEmpty()) return ','
        val candidates = listOf(',', '\t', ';')
        return candidates.maxByOrNull { sep ->
            sampleLines.sumOf { line -> line.count { it == sep } }
        }?.takeIf { sep -> sampleLines.any { sep in it } } ?: ','
    }
}
