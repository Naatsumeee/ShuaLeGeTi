package com.examhelper.shua.data.parse

import com.examhelper.shua.data.db.Question
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.model.ParsedLine
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.QuestionOption

/**
 * 导入去重工具（纯 JVM）：
 * - 按规范化后的「题干 + 全部选项文本」精确指纹判重；
 * - 批次内重复优先保留信息更完整的一条（有答案 > 有解析 > 首次出现）；
 * - 追加到已有题库时，命中已有指纹的新题自动跳过，以保护旧题的作答/笔记/错题记录。
 */
object QuestionDeduplicator {
    const val DEDUP_PROMPT_SUFFIX =
        "\n\n【附加要求：去重】若当前分段内存在题干与选项完全相同的重复题目，仅保留信息最完整的一条，其余重复题不要输出。"

    private val optionPrefixRe = Regex("""^[A-Ha-h]\s*[.、．:：)\]]\s*""")
    private val whitespaceRe = Regex("""\s+""")

    fun normalizeText(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == '\u3000' -> sb.append(' ')
                ch.code in 0xFF01..0xFF5E -> sb.append((ch.code - 0xFEE0).toChar())
                else -> sb.append(ch)
            }
        }
        // 去除所有空白（避免 OCR/排版在中文词间多出空格导致重复题漏删）
        return whitespaceRe.replace(sb.toString(), "").lowercase()
    }

    fun fingerprint(stem: String, options: List<QuestionOption>): String {
        val normStem = normalizeText(stem)
        val normOpts = options.joinToString("\u0001") { opt ->
            val cleaned = optionPrefixRe.replaceFirst(opt.text.trim(), "")
            normalizeText(cleaned)
        }
        return "$normStem\u0002$normOpts"
    }

    fun fingerprintsOfQuestions(questions: List<Question>): Set<String> =
        questions.map { q ->
            val opts = JsonCodec.decodeOptions(q.optionsJson)
            fingerprint(q.stem, opts)
        }.toSet()

    private fun completenessScore(answer: String?, analysis: String?): Int {
        var score = 0
        if (!answer.isNullOrBlank()) score += 2
        if (!analysis.isNullOrBlank()) score += 1
        return score
    }

    fun deduplicateLines(
        lines: List<ParsedLine>,
        existingFingerprints: Set<String> = emptySet()
    ): Pair<List<ParsedLine>, Int> {
        if (lines.isEmpty()) return lines to 0
        val result = mutableListOf<ParsedLine>()
        val indexByFp = HashMap<String, Int>()
        var removed = 0
        for (line in lines) {
            val fp = fingerprint(line.stem, line.options)
            if (fp in existingFingerprints) {
                removed++
                continue
            }
            val prevIdx = indexByFp[fp]
            if (prevIdx == null) {
                indexByFp[fp] = result.size
                result += line
            } else {
                removed++
                val prev = result[prevIdx]
                val prevScore = completenessScore(prev.answer, prev.analysis)
                val curScore = completenessScore(line.answer, line.analysis)
                if (curScore > prevScore) {
                    result[prevIdx] = line
                }
            }
        }
        return result to removed
    }

    fun deduplicateQuestions(
        questions: List<ParsedQuestion>,
        existingQuestions: List<Question> = emptyList()
    ): Pair<List<ParsedQuestion>, Int> {
        if (questions.isEmpty()) return questions to 0
        val existingFps = fingerprintsOfQuestions(existingQuestions)
        val result = mutableListOf<ParsedQuestion>()
        val indexByFp = HashMap<String, Int>()
        var removed = 0
        for (q in questions) {
            val fp = fingerprint(q.stem, q.options)
            if (fp in existingFps) {
                removed++
                continue
            }
            val prevIdx = indexByFp[fp]
            if (prevIdx == null) {
                indexByFp[fp] = result.size
                result += q
            } else {
                removed++
                val prev = result[prevIdx]
                val prevScore = completenessScore(prev.answer, prev.analysis)
                val curScore = completenessScore(q.answer, q.analysis)
                if (curScore > prevScore) {
                    result[prevIdx] = q
                }
            }
        }
        return result to removed
    }
}
