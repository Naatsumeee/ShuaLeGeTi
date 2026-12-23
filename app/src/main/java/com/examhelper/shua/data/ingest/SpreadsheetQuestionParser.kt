package com.examhelper.shua.data.ingest

import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.JudgeOptions
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.QuestionOption
import kotlinx.serialization.encodeToString

/**
 * 表格题库解析器（纯 JVM）：
 * 1. 自动识别常见题库表头（题干/题目、选项A~H或合并选项、答案、解析、题型、章节），命中则直出结构化题目（零 AI 成本）；
 * 2. 未命中标准表头时，将表格规整拼接为文本交由现有 AI / 正则解析链路处理。
 */
object SpreadsheetQuestionParser {

    const val SPREADSHEET_JSON_MARKER = "[[SPREADSHEET_JSON]]\n"

    sealed class SpreadsheetParseResult {
        data class Structured(val questions: List<ParsedQuestion>) : SpreadsheetParseResult()
        data class FallbackText(val text: String) : SpreadsheetParseResult()
    }

    private data class ColumnMap(
        val headerRowIndex: Int,
        val stemCol: Int,
        val optionCols: List<Pair<String, Int>>,
        val combinedOptionsCol: Int?,
        val answerCol: Int?,
        val analysisCol: Int?,
        val typeCol: Int?,
        val chapterCol: Int?
    )

    private val stemAliases = setOf("题干", "题目", "题目内容", "试题", "问题", "试题内容", "stem", "question")
    private val answerAliases = setOf("答案", "正确答案", "参考答案", "标准答案", "answer")
    private val analysisAliases = setOf("解析", "答案解析", "详解", "题目解析", "解析内容", "analysis", "explanation")
    private val typeAliases = setOf("题型", "题目类型", "试题类型", "类型", "type")
    private val chapterAliases = setOf("章节", "分类", "知识点", "所属章节", "目录", "chapter", "category")
    private val combinedOptionsAliases = setOf("选项", "备选项", "options")
    private val singleOptionColRe = Regex("""^(?:选项)?\s*([A-Ha-h])$""")

    fun parseSheets(sheets: List<Pair<String, List<List<String>>>>): SpreadsheetParseResult {
        val structured = mutableListOf<ParsedQuestion>()
        var hitAnyHeader = false
        for ((sheetName, rows) in sheets) {
            if (rows.isEmpty()) continue
            val map = detectHeader(rows) ?: continue
            hitAnyHeader = true
            val defaultChapter = sheetName.takeIf { !it.startsWith("Sheet", ignoreCase = true) && it.isNotBlank() }
            for (rIdx in (map.headerRowIndex + 1) until rows.size) {
                val row = rows[rIdx]
                val stem = row.getOrNull(map.stemCol)?.trim().orEmpty()
                if (stem.isEmpty()) continue

                val rawOpts = mutableListOf<QuestionOption>()
                if (map.optionCols.isNotEmpty()) {
                    map.optionCols.forEach { (key, col) ->
                        val t = row.getOrNull(col)?.trim().orEmpty()
                        if (t.isNotEmpty()) rawOpts += QuestionOption(key, t)
                    }
                } else if (map.combinedOptionsCol != null) {
                    val combined = row.getOrNull(map.combinedOptionsCol)?.trim().orEmpty()
                    rawOpts += parseCombinedOptions(combined)
                }

                val rawAnswer = map.answerCol?.let { row.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                val rawAnalysis = map.analysisCol?.let { row.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                val rawType = map.typeCol?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()
                val rawChapter = map.chapterCol?.let { row.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    ?: defaultChapter

                val type = inferType(rawType, rawOpts, rawAnswer)
                val (normOpts, normAns) = if (type == QuestionType.JUDGE) {
                    JudgeOptions.normalize(type, rawOpts, rawAnswer)
                } else {
                    rawOpts to rawAnswer
                }

                structured += ParsedQuestion(
                    chapter = rawChapter,
                    type = type,
                    stem = stem,
                    options = normOpts.toMutableList(),
                    answer = normAns,
                    analysis = rawAnalysis,
                    preserveChapter = rawChapter != null
                )
            }
        }
        if (hitAnyHeader && structured.isNotEmpty()) {
            return SpreadsheetParseResult.Structured(structured)
        }
        return SpreadsheetParseResult.FallbackText(formatFallbackText(sheets))
    }

    fun encodeStructuredPayload(questions: List<ParsedQuestion>): String {
        val lines = questions.mapIndexed { idx, q ->
            ParsedLine(
                chunkIndex = 0,
                indexInChunk = idx,
                chapter = q.chapter,
                type = q.type.name,
                subtype = q.subtype,
                stem = q.stem,
                sharedStem = q.sharedStem,
                sharedOptions = q.sharedOptions,
                options = q.options,
                answer = q.answer,
                analysis = q.analysis
            )
        }
        return SPREADSHEET_JSON_MARKER + JsonCodec.encodeParsedLines(lines)
    }

    fun decodeStructuredPayload(rawText: String): List<ParsedLine>? {
        if (!rawText.startsWith(SPREADSHEET_JSON_MARKER)) return null
        val body = rawText.removePrefix(SPREADSHEET_JSON_MARKER)
        return body.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching { JsonCodec.json.decodeFromString<ParsedLine>(line) }.getOrNull()
            }
            .toList()
    }

    private fun detectHeader(rows: List<List<String>>): ColumnMap? {
        val scanLimit = minOf(rows.size, 3)
        for (rIdx in 0 until scanLimit) {
            val row = rows[rIdx]
            var stemCol: Int? = null
            var combinedOptCol: Int? = null
            var answerCol: Int? = null
            var analysisCol: Int? = null
            var typeCol: Int? = null
            var chapterCol: Int? = null
            val optCols = mutableListOf<Pair<String, Int>>()

            row.forEachIndexed { cIdx, cell ->
                val norm = cell.trim().lowercase().replace(Regex("""\s+"""), "")
                when {
                    norm.isEmpty() -> Unit
                    stemCol == null && norm in stemAliases -> stemCol = cIdx
                    answerCol == null && norm in answerAliases -> answerCol = cIdx
                    analysisCol == null && norm in analysisAliases -> analysisCol = cIdx
                    typeCol == null && norm in typeAliases -> typeCol = cIdx
                    chapterCol == null && norm in chapterAliases -> chapterCol = cIdx
                    combinedOptCol == null && norm in combinedOptionsAliases -> combinedOptCol = cIdx
                    else -> {
                        val m = singleOptionColRe.find(cell.trim())
                        if (m != null) {
                            optCols += m.groupValues[1].uppercase() to cIdx
                        }
                    }
                }
            }
            if (stemCol != null) {
                return ColumnMap(
                    headerRowIndex = rIdx,
                    stemCol = stemCol!!,
                    optionCols = optCols.sortedBy { it.first },
                    combinedOptionsCol = combinedOptCol,
                    answerCol = answerCol,
                    analysisCol = analysisCol,
                    typeCol = typeCol,
                    chapterCol = chapterCol
                )
            }
        }
        return null
    }

    private fun parseCombinedOptions(raw: String): List<QuestionOption> {
        if (raw.isBlank()) return emptyList()
        val parts = raw.split(Regex("""\n+|\s*\|\s*"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val optRe = Regex("""^([A-Ha-h])\s*[.、．:：)\]]\s*(.+)$""")
        return parts.mapIndexed { idx, p ->
            val m = optRe.find(p)
            if (m != null) QuestionOption(m.groupValues[1].uppercase(), m.groupValues[2].trim())
            else QuestionOption(('A' + idx).toString(), p)
        }
    }

    private fun inferType(rawType: String, opts: List<QuestionOption>, answer: String?): QuestionType {
        val t = rawType.trim().lowercase()
        return when {
            t.contains("多选") || t == "multiple" -> QuestionType.MULTIPLE
            t.contains("判断") || t.contains("是非") || t == "judge" -> QuestionType.JUDGE
            t.contains("填空") || t == "fill" -> QuestionType.FILL
            t.contains("名词") || t == "term" -> QuestionType.TERM
            t.contains("简答") || t.contains("问答") || t.contains("论述") || t == "short_answer" -> QuestionType.SHORT_ANSWER
            t.contains("单选") || t == "single" -> QuestionType.SINGLE
            else -> {
                val ans = answer.orEmpty().trim()
                when {
                    ans in setOf("对", "错", "√", "×", "正确", "错误", "T", "F") && opts.isEmpty() -> QuestionType.JUDGE
                    opts.size >= 2 && ans.count { it.uppercaseChar() in 'A'..'H' } >= 2 && ans.all { it.uppercaseChar() in 'A'..'H' || it in ",、 " } ->
                        QuestionType.MULTIPLE
                    opts.size >= 2 -> QuestionType.SINGLE
                    else -> QuestionType.SHORT_ANSWER
                }
            }
        }
    }

    private fun formatFallbackText(sheets: List<Pair<String, List<List<String>>>>): String =
        buildString {
            sheets.forEachIndexed { idx, (name, rows) ->
                if (idx > 0) appendLine()
                if (sheets.size > 1) appendLine("# $name")
                rows.forEach { row ->
                    val line = row.filter { it.isNotBlank() }.joinToString(" | ")
                    if (line.isNotBlank()) appendLine(line)
                }
            }
        }.trim()
}
