package com.examhelper.shua.data.parse

import com.examhelper.shua.data.model.ParsedQuestion

/**
 * 题目配图占位符编解码（纯 JVM，无 Android 依赖）。
 *
 * 提取阶段在原文/OCR/DOCX 中插入 `[[IMG:<filename>]]`，随后无论是走离线正则还是 AI 解析，
 * 都会把占位符剥离出可见题干，并把裸文件名绑定到 [ParsedQuestion.images]。
 */
object QuestionImageTokens {
    private val TOKEN_RE = Regex("""\[\[IMG:([A-Za-z0-9._-]+)]]""")

    fun formatToken(fileName: String): String = "[[IMG:$fileName]]"

    fun containsToken(text: String): Boolean = "[[IMG:" in text

    fun extractAndStrip(raw: String): Pair<String, List<String>> {
        if (!containsToken(raw)) return raw to emptyList()
        val found = mutableListOf<String>()
        val cleaned = TOKEN_RE.replace(raw) { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty() && name !in found) found += name
            ""
        }
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        return cleaned to found
    }

    fun cleanAndBind(q: ParsedQuestion): ParsedQuestion {
        val collected = LinkedHashSet<String>(q.images)
        val (cleanStem, stemImgs) = extractAndStrip(q.stem)
        collected += stemImgs
        val cleanSharedStem = q.sharedStem?.let {
            val (s, imgs) = extractAndStrip(it)
            collected += imgs
            s.takeIf { v -> v.isNotBlank() }
        }
        val cleanAnalysis = q.analysis?.let {
            val (a, imgs) = extractAndStrip(it)
            collected += imgs
            a.takeIf { v -> v.isNotBlank() }
        }
        val cleanOptions = q.options.map { opt ->
            val (t, imgs) = extractAndStrip(opt.text)
            collected += imgs
            opt.copy(text = t)
        }.toMutableList()

        return q.copy(
            stem = cleanStem,
            sharedStem = cleanSharedStem,
            analysis = cleanAnalysis,
            options = cleanOptions,
            images = collected.toMutableList()
        )
    }

    fun cleanAndBind(line: com.examhelper.shua.data.model.ParsedLine): com.examhelper.shua.data.model.ParsedLine {
        val collected = LinkedHashSet<String>(line.images)
        val (cleanStem, stemImgs) = extractAndStrip(line.stem)
        collected += stemImgs
        val cleanSharedStem = line.sharedStem?.let {
            val (s, imgs) = extractAndStrip(it)
            collected += imgs
            s.takeIf { v -> v.isNotBlank() }
        }
        val cleanAnalysis = line.analysis?.let {
            val (a, imgs) = extractAndStrip(it)
            collected += imgs
            a.takeIf { v -> v.isNotBlank() }
        }
        val cleanOptions = line.options.map { opt ->
            val (t, imgs) = extractAndStrip(opt.text)
            collected += imgs
            opt.copy(text = t)
        }
        return line.copy(
            stem = cleanStem,
            sharedStem = cleanSharedStem,
            analysis = cleanAnalysis,
            options = cleanOptions,
            images = collected.toList()
        )
    }
}
