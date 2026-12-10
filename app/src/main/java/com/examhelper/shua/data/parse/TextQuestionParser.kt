package com.examhelper.shua.data.parse

import com.examhelper.shua.data.db.QuestionType
import com.examhelper.shua.data.model.ParsedQuestion
import com.examhelper.shua.data.model.QuestionOption

/**
 * 规整文本题库的离线快解析器（兜底方案）。
 * 支持常见格式：
 *   1、题干 / 1.题干 / (1) 题干
 *   A、选项 / A.选项 / A 选项 /（A）选项
 *   答案：B / 参考答案：B / 【答案】B / 题干末尾"：B" / 题干内嵌"答案：X"
 *   解析：xxx / 【解析】xxx
 *   选项含"√"表示该项为答案
 *   （1~3题共用题干）/ 共用备选答案 → A3 / B 型分组
 * 复杂排版由 LLM 结构化解析处理。
 */
object TextQuestionParser {

    /** 离线解析的软分块大小：太小会切断题干/答案表，太大则单次状态机耗时明显。 */
    const val OFFLINE_CHUNK_SIZE = 24_000

    /**
     * 长文本离线解析入口：先按题目/章节边界安全切块，块间带重叠，再逐块解析并去重。
     *
     * 旧实现把整份 md/txt 一次交给 [parse]。几 MB 的文本会长时间占住后台线程，
     * 章节答案表也会跨越巨大区间，表现为「进度不动 / 超时 / 答案错位」。
     * 这里复用 [ChunkPlanner] 的边界与重叠规则，但**不把 [章节上下文] 前缀
     * 写回题目正文**；每块解析完只合并题目并去重。
     */
    fun parseLong(
        text: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): List<ParsedQuestion> {
        if (text.length <= OFFLINE_CHUNK_SIZE) return parse(text)
        val chunks = ChunkPlanner.plan(text, OFFLINE_CHUNK_SIZE, overlapLines = 18)
        if (chunks.size <= 1) return parse(text)

        val merged = mutableListOf<ParsedQuestion>()
        chunks.forEachIndexed { i, chunk ->
            // ChunkPlanner 可能给后续块前置「[章节上下文] xxx」；去掉这行再离线解析，
            // 避免它被字符串状态机当成普通正文。章节归属沿用 chunk.section。
            val body = chunk.text.lineSequence()
                .dropWhile { it.trim().startsWith("[章节上下文]") }
                .joinToString("\n")
            val parsed = parse(body)
            val section = chunk.section?.let { HeadingClassifier.cleanChapter(it) }
            parsed.forEach { q ->
                if (q.chapter.isNullOrBlank() && !section.isNullOrBlank()) q.chapter = section
            }
            merged += parsed
            onProgress(i + 1, chunks.size)
        }
        return mergeLongResults(merged, text)
    }

    /** 单个长文本分块的解析；供后台 Worker 逐块推进进度时复用。 */
    fun parseLongChunk(chunk: ChunkPlanner.Chunk): List<ParsedQuestion> {
        val body = chunk.text.lineSequence()
            .dropWhile { it.trim().startsWith("[章节上下文]") }
            .joinToString("\n")
        val parsed = parse(body)
        val section = chunk.section?.let { HeadingClassifier.cleanChapter(it) }
        parsed.forEach { q ->
            if (q.chapter.isNullOrBlank() && !section.isNullOrBlank()) q.chapter = section
        }
        return parsed
    }

    /** 合并长文本各块结果：按「章节+题号」去重，最后在全文上回填答案表。 */
    fun mergeLongResults(merged: List<ParsedQuestion>, fullText: String): List<ParsedQuestion> {

        // 块间重叠会产生同一道题的副本：保留题干更完整的一份，补齐答案/解析/选项。
        val unique = mutableListOf<ParsedQuestion>()
        val buckets = mutableMapOf<String, MutableList<Int>>()
        merged.forEach { q ->
            val candidates = buckets.getOrPut(chapterBucket(q.chapter)) { mutableListOf() }
            val hit = candidates.firstOrNull { i ->
                val prev = unique[i]
                // 去重只针对「块间重叠」：必须同章同题号，或至少题干高度相同且
                // 两边都没有题号可区分。相邻题题干可能高度相似（如第3章第1题
                // 与第4章第1题），只按题干去重会把真实的题吞掉。
                sameQuestionIdentity(prev, q) &&
                    ChunkPlanner.similarity(prev.stem, q.stem) >= ChunkPlanner.SAME_QUESTION &&
                    optionsCompatible(prev, q)
            } ?: -1
            if (hit < 0) {
                unique += q
                candidates += unique.lastIndex
            } else {
                val prev = unique[hit]
                unique[hit] = prev.copy(
                    stem = if (q.stem.length > prev.stem.length) q.stem else prev.stem,
                    answer = prev.answer ?: q.answer,
                    analysis = if ((prev.analysis?.length ?: 0) >= (q.analysis?.length ?: 0)) prev.analysis ?: q.analysis else q.analysis,
                    options = if (prev.options.size >= q.options.size) prev.options else q.options,
                    chapter = prev.chapter ?: q.chapter,
                    sharedStem = prev.sharedStem ?: q.sharedStem,
                    sharedOptions = if (prev.sharedOptions.isNotEmpty()) prev.sharedOptions else q.sharedOptions,
                    sourceNumber = prev.sourceNumber ?: q.sourceNumber,
                    sourcePage = prev.sourcePage ?: q.sourcePage,
                    images = (prev.images + q.images).distinct().toMutableList()
                )
            }
        }
        // 长文件里「章末参考答案」可能落在最后一个块，而题目在更早的块里。
        // 只按块解析时这些答案会丢；这里用统一答案表回填器在合并后的全文上
        // 再绑定一次（同时做最后的相似度去重）。
        return LlmQuestionParser.finalize(unique, fullText)
    }

    private fun sameQuestionIdentity(a: ParsedQuestion, b: ParsedQuestion): Boolean {
        val sameCh = chunkChapterKey(a.chapter) == chunkChapterKey(b.chapter) ||
            // 长文本的后续块会被补上「第X章」上下文；同章的不同写法要能对上。
            (chunkChapterKey(a.chapter).isNotEmpty() && chunkChapterKey(b.chapter).isNotEmpty() &&
                (chunkChapterKey(a.chapter).contains(chunkChapterKey(b.chapter)) ||
                    chunkChapterKey(b.chapter).contains(chunkChapterKey(a.chapter))))
        val na = a.sourceNumber
        val nb = b.sourceNumber
        if (na != null && nb != null) return sameCh && na == nb
        return sameCh && (na == null || nb == null)
    }

    private fun chunkChapterKey(chapter: String?): String =
        HeadingClassifier.cleanChapter(chapter)?.filter { it.isLetterOrDigit() }.orEmpty()

    private fun chapterBucket(chapter: String?): String {
        val no = chapterNumber(chapter.orEmpty())
        return if (no != null) "n:$no" else "b:${chunkChapterKey(chapter)}"
    }

    private fun optionsCompatible(a: ParsedQuestion, b: ParsedQuestion): Boolean {
        if (a.options.size < 2 || b.options.size < 2) return true
        val ka = a.options.map { it.text.filter { c -> c.isLetterOrDigit() } }.filter { it.isNotEmpty() }.toSet()
        val kb = b.options.map { it.text.filter { c -> c.isLetterOrDigit() } }.filter { it.isNotEmpty() }.toSet()
        if (ka.isEmpty() || kb.isEmpty()) return true
        val union = ka.union(kb).size
        return union == 0 || ka.intersect(kb).size.toDouble() / union >= 0.6
    }

    private val questionStartRegex = Regex("""^\s*\(?\s*(\d{1,4})\s*\)?\s*[、.．,，:：)）]\s*(.*)$""")
    private val leadingTypeTagRegex = Regex(
        """^\s*[\[【(（]\s*(单项选择题|多项选择题|单选题|多选题|判断题|是非题|填空题|名词解释|简答题|论述题|单选|多选|判断|是非|填空|简答|论述|问答|A[1-4]型?题?|B[12]型?题?|X型?题?)\s*[\]】)）]\s*(.*)$"""
    )
    private val parenQuestionStartRegex = Regex("""^\s*[（(【\[]\s*(\d{1,4})\s*[）)\]】]\s*[、.．,，:：)）]?\s*(.*)$""")
    private val diQuestionStartRegex = Regex("""^\s*第\s*(\d{1,4})\s*题\s*[、.．,，:：]?\s*(.*)$""")

    private data class QuestionStartMatch(
        val number: Int,
        val rest: String,
        val isParenStyle: Boolean,
        val typeTag: String? = null
    )

    private fun matchQuestionStart(line: String): QuestionStartMatch? {
        var restLine = line
        var tag: String? = null
        leadingTypeTagRegex.find(restLine)?.let { tm ->
            tag = tm.groupValues[1]
            restLine = tm.groupValues[2]
        }
        val m1 = questionStartRegex.find(restLine)
        if (m1 != null) {
            val no = m1.groupValues[1].toIntOrNull() ?: return null
            val rest = m1.groupValues[2]
            if (isLikelyNotQuestion(m1.groupValues[1], rest)) return null
            val paren = restLine.trimStart().startsWith("(") || restLine.trimStart().startsWith("（")
            return QuestionStartMatch(no, rest, isParenStyle = paren, typeTag = tag)
        }
        val m2 = parenQuestionStartRegex.find(restLine)
        if (m2 != null) {
            val no = m2.groupValues[1].toIntOrNull() ?: return null
            val rest = m2.groupValues[2]
            if (rest.isBlank() || isLikelyNotQuestion(m2.groupValues[1], rest)) return null
            val isRoundParen = restLine.trimStart().let { it.startsWith("(") || it.startsWith("（") }
            return QuestionStartMatch(no, rest, isParenStyle = isRoundParen, typeTag = tag)
        }
        val m3 = diQuestionStartRegex.find(restLine)
        if (m3 != null) {
            val no = m3.groupValues[1].toIntOrNull() ?: return null
            val rest = m3.groupValues[2]
            if (rest.isBlank() || isLikelyNotQuestion(m3.groupValues[1], rest)) return null
            return QuestionStartMatch(no, rest, isParenStyle = false, typeTag = tag)
        }
        return null
    }

    private val optionRegex = Regex("""^\s*[(（]?\s*([A-Ha-h])\s*[)）、.．,，:：]?\s+(.*)$""")
    private val optionTightRegex = Regex("""^\s*[(（]?\s*([A-Ha-h])\s*[)）、.．,，:：]\s*(.*)$""")
    private val inlineOptionSepRegex = Regex("""(?:[\s\u3000;；,，。]+)[(（]?\s*([A-Ha-h])\s*[)）、.．:：]\s*""")
    private val answerRegex = Regex("""^\s*[\[【(（]?\s*(?:参考|正确|标准|本题)?答案\s*[\]】)）]?\s*[:：is]?\s*(.*)$""")
    private val analysisRegex = Regex(
        """^\s*[\[【(（]?\s*(?:(?:参考|答案|试题|题目)?\s*解析|详解|解题思路|思路|考点|分析|点评|提示)\s*[\]】)）]?\s*[:：]?\s*(.*)$"""
    )
    private val sectionRegex = Regex("""^\s*(?:第?\s*[一二三四五六七八九十百]+\s*部分|[\(（]\s*[一二三四五六七八九十]+\s*[\)）]).*$|^\s*[一二三四五六七八九十]+\s*[、.．]\s*\S{0,20}$""")
    private val bracketTypeHeadingRegex = Regex("""^\s*[\[【［]\s*([^】\]］]{1,16})\s*[\]】］]\s*[：:]?\s*$""")
    private val trailingColonAnswerRegex = Regex("""[:：]\s*[(（]?\s*([A-Ha-h]{1,8})\s*[)）]?\s*$""")
    private val sharedStemHintRegex = Regex("""共用题干|共同题干|共用材料|共用病例|共用案例|以下材料|根据以下(?:病例|案例|材料|资料)|以下(?:病例|案例|资料)""")
    private val sharedOptionsHintRegex = Regex("""共用备选答案|共用选项|备选答案|共用答案|备选选项""")
    /** 「(21~25题共用备选答案)」「第1-5题共用备选答案」「（21～25）」里的题号区间 */
    private val sharedRangeRegex = Regex("""(?:第)?\s*(\d{1,4})\s*[~～\-－—至到]\s*(\d{1,4})\s*(?:题)?""")
    private val caseStartRegex = Regex("""^(患者|某男|某女|某患|男[，,].{0,3}\d|女[，,].{0,3}\d|病历|病例|一[名位].{0,6}(岁|男|女))""")
    private val pageMarkerRegex = Regex("""^\[\[PG:(\d+)\]\]$""")
    private val explicitMultiHintRegex = Regex("""[\[【(（]\s*多项?选择?题?\s*[\]】)）]""")

    /**
     * 非题目小节的标题：「学习目标 / 本章要求 / 教学要求 / 重点难点」。
     *
     * 这些小节里是「1.掌握… 2.熟悉… 3.了解…」，格式与题目完全一样，必须整节跳过。
     */
    private val objectiveSectionRegex = Regex("""(学习目标|学习要求|本章要求|教学要求|重点难点|重点掌握)""")
    /**
     * 「第六章」「第 6 章 线粒体遗传」「第三章 抗菌药物」这类章节标题。
     *
     * 扫描件的章标题常被 OCR 拆成两行（「第六章」/「线粒体遗传」），所以组 3
     * 允许为空——为空时把「第X章」暂存为 pending，等下一行标题本体来了再拼起来。
     */
    private val chapterHeadingRegex =
        Regex("""^\s*第\s*([一二三四五六七八九十百零\d]{1,4})\s*(单元|[章节篇卷讲])\s*[、.．:：]?\s*(.*)$""")
    /** Markdown 标题行 `# xxx` ~ `###### xxx` 当作章节标题；组1=井号、组2=标题（井号后必须有空白，避免误吃题干） */
    private val headingRegex = Regex("""^\s{0,3}(#{1,6})[ \t]+(.*?)[ \t]*#*[ \t]*$""")

    private val trueWords = setOf("对", "正确", "√", "T", "是", "Y")
    private val falseWords = setOf("错", "错误", "×", "X", "F", "否", "N")

    fun parse(text: String): List<ParsedQuestion> {
        val questions = mutableListOf<ParsedQuestion>()

        // 扫描版习题集每章末都有一块「三、参考答案」，里面是「1. D / 2.B」这种
        // 答案清单。这些行长得像题目（有题号），若直接进主循环会被当成题目，
        // 结果整本 684 题、答案 0 条。所以先按章切段，把每段的答案区剥离出来，
        // 只解析题目区，最后再按章回填答案。
        val chapterSegments = splitIntoChapterSegments(text)

        // 逐段判定「题目区」与「答案区」。
        //
        // 两个必须处理的情况（都是实测踩出来的）：
        // 1. 扫描件每页页眉都重复印章名，同一章被切成好几段（第六章切成 4 段），
        //    只有一段带答案区 —— 所以答案表必须用 List 累加，不能 toMap() 覆盖。
        // 2. 答案区可能跨页：起点在前一段，内容延续到下一段（下一页页眉又印章名，
        //    后一段没有「三、参考答案」起点）。这类续段整段都是答案，不能再当题目。
        val answerTables: List<Pair<String?, List<Pair<Int, String>>>> = mutableListOf()
        val questionParts = mutableListOf<String>()

        chapterSegments.forEachIndexed { idx, (chapter, body) ->
            val (questionPart, answerSpan) = AnswerSheet.splitRegion(body)
            if (answerSpan != null) {
                (answerTables as MutableList) += chapter to AnswerSheet.parse(answerSpan)
                questionParts += questionPart
                return@forEachIndexed
            }
            // 本段没有答案区起点：若同章的前一段有，说明本段整段都是答案的续页
            val continuingAnswer = chapterSegments.take(idx).reversed()
                .takeWhile { chapterNumberOf(it.first) == chapterNumberOf(chapter) }
                .any { AnswerSheet.splitRegion(it.second).second != null }
            if (continuingAnswer) {
                (answerTables as MutableList) += chapter to AnswerSheet.parse(body)
            } else {
                questionParts += body
            }
        }

        val questionOnly = questionParts.joinToString("\n")
        parseQuestions(questionOnly, questions)

        val withChapters = fillMissingChapterNumbers(questions)
        applyAnswers(withChapters, answerTables)
        val unified = unifyChapterNames(withChapters)
        val filled = HeadingClassifier.fillUnchapteredGaps(unified.map { it.chapter })
        filled.forEachIndexed { idx, ch -> unified[idx].chapter = ch }
        return unified.map { QuestionImageTokens.cleanAndBind(it) }
    }

    /**
     * 同一章的多种写法归一到同一个字符串。
     *
     * 修的是用户报的「第X章 AAAA 导入后变成 第X章 / AAAA / 第X章 AAAA + 第X章 重复」：
     * 同一章在不同位置被解析成不同字符串，章节列表里就出现好几条看起来像同一章的项。
     * 判定逻辑在 [HeadingClassifier.unifyChapterNames]，这里只负责把它套到题目上。
     */
    private fun unifyChapterNames(questions: List<ParsedQuestion>): List<ParsedQuestion> {
        val mapping = HeadingClassifier.unifyChapterNames(
            questions.mapNotNull { it.chapter?.takeIf { c -> c.isNotBlank() } }
        )
        if (mapping.isEmpty()) return questions
        questions.forEach { q ->
            q.chapter?.let { c -> mapping[c]?.let { q.chapter = it } }
        }
        return questions
    }

    private fun chapterNumberOf(name: String?): Int? = chapterNumber(name.orEmpty())

    /**
     * 按「第X章」把全文切段，每段含该章题目与其章末答案区。
     *
     * 没有章标题的文件整体算一段。首个章标题之前的内容（封面、目录）单独成段。
     *
     * 注意必须用 **(?m) 多行模式**：主循环里是逐行 find，所以 chapterHeadingRegex
     * 没加多行标志；但这里是对整篇文本 findAll，`^`/`$` 不带 (?m) 只会匹配
     * 整个输入的首尾，结果一个章标题都找不到，切段形同失效。
     */
    private val chapterHeadingMultilineRegex = Regex(
        """(?m)^[ \t]*第\s*([一二三四五六七八九十百零\d]{1,4})\s*(?:单元|[章节篇卷讲])\s*[、.．:：]?\s*(.*)$"""
    )

    private fun splitIntoChapterSegments(text: String): List<Pair<String?, String>> {
        val marks = chapterHeadingMultilineRegex.findAll(text).map { it.range.first }.toList()
        if (marks.isEmpty()) return listOf(null to text)
        val out = mutableListOf<Pair<String?, String>>()
        if (marks.first() > 0) out += null to text.substring(0, marks.first())
        marks.forEachIndexed { i, start ->
            val end = if (i + 1 < marks.size) marks[i + 1] else text.length
            val body = text.substring(start, end)
            val head = chapterHeadingMultilineRegex.find(body)?.value?.trim()
            out += head to body
        }
        return out
    }

    /**
     * 把答案表回填到题目上。
     *
     * 题号在每章内重新从 1 开始，所以先按章号精确匹配；匹配不到再退回全书合并表
     * （单章文件、或章节标题没识别出来的情况）。
     *
     * 两条护栏，都是为了不把答案填到错的题上：
     * 1. **选择题**：答案必须是本题选项字母之一。
     * 2. **主观题**（名词解释/简答，答案是一大段正文）：只有题干和答案正文对得上
     *    才采纳。章节开头的「学习目标」条目也会被当题目占掉题号 1/2/3，
     *    若无条件按题号填，名词解释的正文就会挂到「掌握 mtDNA 的结构…」这种
     *    目标条目上 —— 实测踩过。
     */
    private fun applyAnswers(
        questions: List<ParsedQuestion>,
        tables: List<Pair<String?, List<Pair<Int, String>>>>
    ) {
        if (tables.all { it.second.isEmpty() }) return

        // 同一章里名词解释和选择题各自从 1 编号，题号会重复，所以答案按「形态」分池：
        //  · 字母池：`1. D` 这种选择题答案
        //  · 正文池：`1．纯质性（…):是指…` 这种名词解释/简答题答案
        // 选择题只在字母池里按题号取，主观题只在正文池里按内容找 —— 两类互不干扰。
        fun isLetterOnly(s: String): Boolean {
            val t = s.trim()
            return t.isNotEmpty() && t.length <= 8 && t.all { it in "ABCDEFGH对错正确误TF√×" }
        }

        val letterByNo = mutableMapOf<Int, String>()   // 章号 → 池
        val proseByNo = mutableMapOf<Int, MutableList<Pair<Int, String>>>()
        val letterWhole = mutableMapOf<Int, String>()
        val proseWhole = mutableListOf<Pair<Int, String>>()

        tables.forEach { (name, rows) ->
            val n = chapterNumber(name.orEmpty())
            rows.forEach { (k, v) ->
                if (isLetterOnly(v)) {
                    letterWhole.putIfAbsent(k, v)
                    if (n != null) letterByNo.putIfAbsent(n * 100000 + k, v)
                } else if (v.trim().length > 8) {
                    proseWhole += k to v
                    if (n != null) proseByNo.getOrPut(n) { mutableListOf() } += k to v
                }
            }
        }

        val usedProse = mutableSetOf<String>()
        questions.forEach { q ->
            if (!q.answer.isNullOrBlank()) return@forEach
            val no = chapterNumber(q.chapter.orEmpty())
            val prosePool = no?.let { proseByNo[it] } ?: proseWhole
            val proseThreshold = if (q.sectionType == QuestionType.TERM || q.sectionType == QuestionType.SHORT_ANSWER) 0.25 else PROSE_MATCH_THRESHOLD
            val contentHit = prosePool.maxByOrNull { answerProbeScore(q.stem, it.second) }
                ?.takeIf { answerProbeScore(q.stem, it.second) >= proseThreshold }
                ?.second
            val proseHit: String? = contentHit ?: if (
                q.sectionType == QuestionType.TERM || q.sectionType == QuestionType.SHORT_ANSWER
            ) {
                prosePool.firstOrNull { it.first == q.sourceNumber && it.second !in usedProse }?.second
            } else null
            proseHit?.let { usedProse += it }

            // B1 型题（共用备选答案）自己的 options 是空的，选项在 sharedOptions 里。
            // 只按 q.options 判断会把它们误归到主观题分支，按内容匹配必然失败。
            val allOptions = q.options + q.sharedOptions

            // 名词解释的题干就是那个术语，且答案正文必然以它开头 —— 这种必须优先按内容配。
            // 实测坑：答案区里「（一）名词解释」紧跟在上一个题型后面时，会误继承
            // 前一题的 sharedOptions（「分子病」挂了 5 个共用选项），于是被当成选择题，
            // 按题号 1 从字母池取到 D，把名词解释的正文答案覆盖掉了。
            val proseWins = proseHit != null && q.options.isEmpty() &&
                (q.sharedOptions.isEmpty() || q.sectionType == QuestionType.TERM || q.sectionType == QuestionType.SHORT_ANSWER)
            if (proseWins) {
                q.answer = proseHit
                return@forEach
            }

            if (allOptions.size >= 2) {
                // ---- 选择题：按题号从字母池取 ----
                val guess = q.sourceNumber?.let { num ->
                    (no?.let { letterByNo[it * 100000 + num] }) ?: letterWhole[num]
                } ?: leadingNumber(q.stem)?.let { num ->
                    (no?.let { letterByNo[it * 100000 + num] }) ?: letterWhole[num]
                }
                if (guess.isNullOrBlank()) return@forEach
                val letters = allOptions.map { it.key.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
                val tokens = guess.split(Regex("""[\s,，、/]+""")).filter { it.isNotEmpty() }
                val ok = tokens.isNotEmpty() && tokens.all { t ->
                    val u = t.trim().uppercase()
                    u in letters || u in setOf("对", "错", "正确", "错误", "T", "F")
                }
                if (!ok) return@forEach
                q.answer = guess
            } else {
                // ---- 主观题：按内容配，不按题号 ----
                // 「学习目标」条目虽已被跳过，但名词解释与选择题题号重叠，
                // 按题号取正文必然错位；题干本身就是术语，直接拿它去正文里找更可靠。
                if (proseHit != null) {
                    q.answer = proseHit
                } else {
                    // 兜底：正文池里没有匹配，说明它不是名词解释/简答题，而是
                    // **选项被 OCR 弄丢了的客观题**（实测扫描件里「21．mtDNA含基因数为」
                    // 后面直接跟下一题，A~E 全丢）。这种情况仍可按题号从字母池取。
                    //
                    // 但简答题绝不能吃字母答案：「人类染色体的多态性主要体现在哪些方面？
                    // 它们与表型效应的关系如何？」正文池没匹配到时会拿到一个字母，
                    // 填一个错答案比留空更糟。所以只在题干不像问答句时才兜底。
                    val looksObjective = q.stem.length <= 40 &&
                        '？' !in q.stem && '?' !in q.stem &&
                        !subjectiveHintRegex.containsMatchIn(q.stem)
                    if (looksObjective) {
                        val fallback = q.sourceNumber?.let { num ->
                            (no?.let { letterByNo[it * 100000 + num] }) ?: letterWhole[num]
                        }
                        if (!fallback.isNullOrBlank() && isLetterOnly(fallback)) q.answer = fallback
                    }
                }
            }
        }
    }

    private fun isLetterOnly(s: String): Boolean {
        val t = s.trim()
        return t.length <= 8 && t.all { it in "ABCDEFGH对错正确误TF√×" }
    }

    /** 简答题/论述题的问句特征（选项丢失兜底时用来排除主观题） */
    private val subjectiveHintRegex =
        Regex("""(何谓|简述|试述|论述|阐述|举例说明|有哪些|为什么|为何|如何|怎么|意义|特点是什么|关系如何)""")

    /**
     * 主观题的题干与答案正文是否对得上。
     *
     * 判据：题干里长度 ≥2 的汉字片段出现在答案正文里。名词解释的题干就是那个术语
     * （如「纯质性」），正文必然以它开头；「掌握 mtDNA 的结构和组成…」这类
     * 学习目标条目则不会命中，从而被排除。
     */
    private fun stemMatchesAnswer(stem: String, answer: String): Boolean =
        answerProbeScore(stem, answer) >= PROSE_MATCH_THRESHOLD

    /**
     * 题干与答案正文的匹配分（0..1）。
     *
     * 只用「最长片段完全包含」太严：OCR 常把题干吃掉一个字
     * （实测「常染**色**质与异染色质…有何差异?」在题干侧写成「常染质…」，
     * 最长片段就再也匹配不上，整题被判为无答案）。
     * 这里改成 **2-gram 命中率**：题干的所有相邻汉字二元组，有多少比例出现在答案里。
     * 对同一个术语的两种写法容忍度好得多，同时对「完全不同的题」仍然打低分。
     *
     * 另外保留一条快速通道：题干里任一长度 ≥6 的汉字片段被答案原样包含，直接算满命中。
     */
    private fun answerProbeScore(stem: String, answer: String): Double {
        if (answer.isBlank()) return 0.0
        val runs = Regex("""[\u4e00-\u9fa5]{2,}""").findAll(stem).map { it.value }.toList()
        if (runs.isEmpty()) return 0.0
        // 快速通道：长片段原样命中
        if (runs.any { it.length >= 6 && answer.contains(it) }) return 1.0

        val grams = mutableSetOf<String>()
        for (run in runs) {
            if (run.length < 2) continue
            for (i in 0 until run.length - 1) grams += run.substring(i, i + 2)
        }
        if (grams.isEmpty()) return 0.0
        val hit = grams.count { answer.contains(it) }
        return hit.toDouble() / grams.size
    }

    /** 2-gram 命中率达到这个比例就认为这题在答案区里有对应正文 */
    private val PROSE_MATCH_THRESHOLD = 0.55

    /** 题干开头的题号（`1.` `2、` `（3）`） */
    private val leadingNumberRe = Regex("""^\s*[（(]?\s*(\d{1,4})\s*[）)]?\s*[、.．,，:：)）]""")

    private fun leadingNumber(stem: String): Int? =
        leadingNumberRe.find(stem)?.groupValues?.get(1)?.toIntOrNull()

    /** 真正逐行解析题目的主循环 */
    private fun parseQuestions(text: String, questions: MutableList<ParsedQuestion>) {
        var current: ParsedQuestion? = null
        var currentSection: String? = null
        var currentSectionType: QuestionType? = null
        var currentSectionSubtype: String? = null
        // Markdown 标题层级栈：level → 标题。做题时的「章节」取当前标题链，
        // 这样 `# 第一章` 下的 `## 单选` 里的题会记成「第一章 · 单选」，
        // 既不会丢掉上层信息，也不会把整份文档的题都塞进同一个叫「单选」的章里。
        val headingStack = mutableMapOf<Int, String>()
        var appendingTo = 0 // 0=stem 1=analysis 2=option-last 3=sharedStem 4=sharedOptions
        var inAnalysisSubList = false

        var sharedStemBuf = StringBuilder()
        var sharedStemNoFrom: Int? = null
        var sharedStemNoTo: Int? = null
        var sharedOptionsBuf = mutableListOf<QuestionOption>()
        // 「(21~25题共用备选答案)」给出的题号范围。**必须用它封住 sharedOptions 的作用域**：
        // 旧实现只设置不清空，于是同一章后面所有题（包括简答题）都挂上这 5 个备选答案，
        // 实测一本样书 262/281 道题都带 sharedOptions，简答题还被错填成字母答案。
        var sharedNoFrom: Int? = null
        var sharedNoTo: Int? = null
        var currentPage: Int? = null
        val pendingImages = mutableListOf<String>()
        // OCR 把「第六章」和章名拆成两行时，先把章号暂存，等下一行标题本体拼起来
        var pendingChapterPrefix: String? = null
        // 全文是否出现过「第X章 / 第X节」这类真章节标题。
        // 有 → 题型标签（（一）名词解释）不许顶掉章节名；没有 → 只能拿它当分组。
        // 必须预扫描：题型标签可能出现在第一个章标题之前。
        var hasChapterHeading = text.lineSequence().any { chapterHeadingRegex.containsMatchIn(it) }
        // 是否正处于「学习目标」这种非题目小节里（见下面 objectiveSectionRegex）
        var skipObjectiveSection = false

        fun flush() {
            current?.let { q ->
                normalizeQuestion(q)
                if (q.stem.isNotBlank()) questions += QuestionImageTokens.cleanAndBind(q)
            }
            current = null
            inAnalysisSubList = false
        }

        for (rawLine in text.lines()) {
            val trimmedRaw = rawLine.trim()
            if (trimmedRaw.isEmpty()) continue

            // 处于「学习目标」小节内：整段丢弃，直到遇到下一个分组/章节标题
            if (skipObjectiveSection) {
                val isNextSection = sectionRegex.matches(trimmedRaw) || chapterHeadingRegex.containsMatchIn(trimmedRaw)
                if (!isNextSection) continue
            }

            val (line, lineImages) = QuestionImageTokens.extractAndStrip(trimmedRaw)
            if (lineImages.isNotEmpty()) {
                val target = current
                if (target != null) {
                    lineImages.forEach { img -> if (img !in target.images) target.images += img }
                } else {
                    lineImages.forEach { img -> if (img !in pendingImages) pendingImages += img }
                }
            }
            if (line.isEmpty()) continue

            // 页码标记
            val pageMarker = pageMarkerRegex.find(line)
            if (pageMarker != null) {
                currentPage = pageMarker.groupValues[1].toIntOrNull()
                continue
            }

            // 章节标题
            val hm = headingRegex.find(line)
            if (hm != null) {
                flush()
                val level = hm.groupValues[1].length
                val title = hm.groupValues[2].trim()
                // 更深或同级标题覆盖，更浅的祖先保留
                headingStack.keys.filter { it >= level }.forEach { headingStack.remove(it) }
                if (title.isNotBlank()) headingStack[level] = title
                // 章节取「最深的、不像题型标签的」标题：
                // Markdown 题库常见 `# 第一章` → `## 单项选择题` → 题目，
                // 若把「单项选择题」当章节，同一章的题会被拆成好几组，按章节刷题就散了。
                val chain = headingStack.toSortedMap().values.filter { it.isNotBlank() }
                // 连 lastOrNull 的兜底也不要题型标题：宁可回到「上一级标题/未分章」，
                // 也不能把「## 单项选择题」当成章节名落库。
                currentSection = chain.lastOrNull { !HeadingClassifier.isPureTypeHeading(it) }
                    ?.let { HeadingClassifier.cleanChapter(it) }
                currentSectionType = sectionTypeFromHeading(chain.lastOrNull().orEmpty())
                currentSectionSubtype = subtypeFromHeading(chain.lastOrNull().orEmpty())
                sharedStemBuf = StringBuilder()
                sharedStemNoFrom = null
                sharedStemNoTo = null
                sharedOptionsBuf = mutableListOf()
                sharedNoFrom = null
                sharedNoTo = null
                appendingTo = 0
                continue
            }
            // 章节标题：「第X章 / 第X节」优先，且**保留完整章号**。
            // 旧代码用 trimStart('第','一'…'十') 削前缀，会把「第六章」削成「章」，
            // 章节序号就此丢失（用户报的「章节名前依然会出现第xx章丢失」）。
            val chm = chapterHeadingRegex.find(line)
            if (chm != null) {
                flush()
                headingStack.clear()
                currentSectionType = null
                currentSectionSubtype = null
                sharedStemBuf = StringBuilder()
                sharedStemNoFrom = null
                sharedStemNoTo = null
                sharedOptionsBuf = mutableListOf()
                sharedNoFrom = null
                sharedNoTo = null
                skipObjectiveSection = false
                val no = chm.groupValues[1]
                val unit = chm.groupValues[2]
                // 章名本体先过一遍题型标签清洗：OCR 常把章节标题和题型分组读进同一行
                // （「第六章 线粒体遗传【A1型题】」「第九章 单基因病 一、单项选择题」）。
                // 不清的话这行会原样落库成章节名，题库里就出现「第X章 AAAA【A1型题】」。
                val title = HeadingClassifier.stripTypeLabels(chm.groupValues[3].trim())
                val prefix = "第$no$unit"
                hasChapterHeading = true
                if (title.isBlank()) {
                    // OCR 把章号和章名拆成两行：先记下章号，等下一行拼
                    pendingChapterPrefix = prefix
                    currentSection = prefix
                } else {
                    // 扫描件的每页页眉会重复印章名（「第十章多基因病」），OCR 逐页都会读出来。
                    // 同一章号再次出现时不能当成新章节，也不能拼成「第十章 第十章 多基因病」——
                    // 只保留第一次的完整标题，后续重复行直接忽略。
                    val sameChapter = chapterNumber(currentSection.orEmpty()) == chapterNumber(prefix)
                    if (!sameChapter || currentSection.isNullOrBlank()) {
                        pendingChapterPrefix = null
                        currentSection = "$prefix $title"
                    } else {
                        // 同一章重复出现：若已有标题是残缺的（只有章号），用这行的完整标题补全。
                        // 老实现只比对长度，于是「第一章」后面紧跟页眉的
                        // 「第一章 一、A1型题」也会被判成残缺 → 覆盖成带题型标签的名字。
                        val existing = currentSection.orEmpty()
                        if (existing.length <= prefix.length + 1) currentSection = "$prefix $title"
                    }
                }
                appendingTo = 0
                continue
            }
            // 上一行只拿到「第六章」，本行就是章名本体
            val pendingPrefix = pendingChapterPrefix
            if (pendingPrefix != null) {
                pendingChapterPrefix = null
                // 本行不能是题目/选项/答案，**也不能是题型分组或章内小节标题**。
                // 漏掉后一条时，「第一章」单独一行、下一行是「一、A1型题」的场景会拼成
                // 「第一章 一、A1型题」—— 用户看到的「章节名带题型标签」就是这么来的。
                val isHeadingLine = sectionRegex.matches(line) ||
                    HeadingClassifier.isTypeHeading(HeadingClassifier.stripOrdinal(line))
                if (!isHeadingLine && !looksLikeQuestionOrSection(line)) {
                    currentSection = "$pendingPrefix $line"
                    appendingTo = 0
                    continue
                }
                // 本行不是章名（直接就是题目/小节），章号单独成立
                currentSection = pendingPrefix
            }
            if (sectionRegex.matches(line)) {
                flush()
                // 「学习目标 / 本章要求 / 教学要求」这一节里是「1.掌握… 2.熟悉…」，
                // 长得和题目一模一样，但根本不是题 —— 留在结果里既污染题库，
                // 又会占掉题号 1/2/3 让章末答案错位。整节跳过直到下一个分组标题。
                val bare = line.trimStart('一', '二', '三', '四', '五', '六', '七', '八', '九', '十', ' ', '、', '.', '（', '）', '(', ')')
                if (objectiveSectionRegex.containsMatchIn(bare) || objectiveSectionRegex.containsMatchIn(line)) {
                    skipObjectiveSection = true
                    currentSection = currentSection   // 章节不变
                    appendingTo = 0
                    continue
                }
                skipObjectiveSection = false
                // 纯文本的「一、」「（一）」是题型/小节分组。
                // 关键区分：
                //  · 文件里**有**「第X章」→ 题型标签不能顶掉章节名（用户报的
                //    「（一）名词解释 被当成章节名」）；
                //  · 文件里**没有**任何章标题 → 只能退而用「一、单项选择题」当分组，
                //    否则所有题都成了无章节。
                headingStack.clear()
                val label = line.trimStart('一', '二', '三', '四', '五', '六', '七', '八', '九', '十', ' ', '、', '.', '（', '）', '(', ')')
                    .ifBlank { line }
                // 题型分组标题（「（一）名词解释」「一、单项选择题」）**永远**不写进章节名。
                //
                // 旧实现在「全文没有第X章」时会退而拿它当章节，结果题库里真的出现了
                // 名为「（一）名词解释」的章节（用户反复报的那个 bug）。题型分组是章内
                // 的段，不是章；宁可不分章，也不要给用户一个假章节。
                currentSectionType = sectionTypeFromHeading(label) ?: sectionTypeFromHeading(line)
                currentSectionSubtype = subtypeFromHeading(line)
                val typeHeading = HeadingClassifier.isPureTypeHeading(label) ||
                    HeadingClassifier.isPureTypeHeading(line)
                if (!typeHeading && (currentSection.isNullOrBlank() || !hasChapterHeading)) {
                    HeadingClassifier.cleanChapter(label)?.let { currentSection = it }
                }
                if (currentSectionSubtype != "A3" && currentSectionSubtype != "B1" && currentSectionSubtype != "B2") {
                    sharedStemBuf = StringBuilder()
                    sharedStemNoFrom = null
                    sharedStemNoTo = null
                    sharedOptionsBuf = mutableListOf()
                    sharedNoFrom = null
                    sharedNoTo = null
                }
                appendingTo = 0
                continue
            }

            // 独立一行的方括号题型标签：【A1型题】、【X型题】、【多选题】、【判断题】等
            val btm = bracketTypeHeadingRegex.find(line)
            if (btm != null && HeadingClassifier.isTypeHeading(btm.groupValues[1])) {
                flush()
                val tag = btm.groupValues[1].trim()
                currentSectionType = sectionTypeFromHeading(tag) ?: currentSectionType
                currentSectionSubtype = subtypeFromHeading(tag)
                if (currentSectionSubtype != "A3" && currentSectionSubtype != "B1" && currentSectionSubtype != "B2") {
                    sharedStemBuf = StringBuilder()
                    sharedStemNoFrom = null
                    sharedStemNoTo = null
                    sharedOptionsBuf = mutableListOf()
                    sharedNoFrom = null
                    sharedNoTo = null
                }
                appendingTo = 0
                continue
            }

            // 共用题干 / 共用备选答案 提示行
            //
            // 这里刻意**不**要求 `current == null`：真实的扫描习题集里，
            // 【B1型题】/(21~25题共用备选答案）紧跟在上一题的最后一个选项后面，
            // 此时 current 还挂着上一题。旧写法加了这个守卫 → 整块被跳过，
            // 备选答案 A~E 被当成上一题的选项续行吞掉，后续 5 道 B1 题
            // 全都拿不到 sharedOptions（实测一本样书丢了 11 道）。
            // 现在无条件先 flush 上一题，再开始收集。
            if (sharedStemHintRegex.containsMatchIn(line)) {
                flush()
                sharedStemBuf = StringBuilder()
                val range = sharedRangeRegex.find(line)
                sharedStemNoFrom = range?.groupValues?.get(1)?.toIntOrNull()
                sharedStemNoTo = range?.groupValues?.get(2)?.toIntOrNull()
                sharedOptionsBuf = mutableListOf()
                sharedNoFrom = null
                sharedNoTo = null
                appendingTo = 3
                continue
            }
            if (sharedOptionsHintRegex.containsMatchIn(line)) {
                flush()
                sharedStemBuf = StringBuilder()
                sharedStemNoFrom = null
                sharedStemNoTo = null
                sharedOptionsBuf = mutableListOf()
                // 记下共用区间，超界的题就不再继承这组备选答案
                val range = sharedRangeRegex.find(line)
                sharedNoFrom = range?.groupValues?.get(1)?.toIntOrNull()
                sharedNoTo = range?.groupValues?.get(2)?.toIntOrNull()
                appendingTo = 4
                continue
            }

            val qm = matchQuestionStart(line)
            val isAnalysisSubItem = qm != null && qm.isParenStyle && appendingTo == 1 && (
                qm.number == 1 ||
                    inAnalysisSubList ||
                    (current?.sourceNumber != null && qm.number <= current!!.sourceNumber!!)
                )
            if (isAnalysisSubItem) {
                inAnalysisSubList = true
            }
            if (qm != null && !isAnalysisSubItem) {
                flush()
                val no = qm.number
                val tagType = qm.typeTag?.let { sectionTypeFromHeading(it) }
                val tagSubtype = qm.typeTag?.let { subtypeFromHeading(it) }
                val effectiveSectionType = tagType ?: currentSectionType
                val effectiveSubtype = tagSubtype ?: currentSectionSubtype
                // 共用备选答案只对「(21~25题共用备选答案)」声明的区间生效。
                // 没写区间时退化成「一直有效到下一个共用块」，兼容旧行为。
                val inSharedScope = sharedOptionsBuf.isNotEmpty() && when {
                    sharedNoFrom == null || sharedNoTo == null -> true
                    else -> no in sharedNoFrom!!..sharedNoTo!!
                }
                val inSharedStemScope = sharedStemBuf.isNotBlank() && when {
                    sharedStemNoFrom == null || sharedStemNoTo == null -> true
                    else -> no in sharedStemNoFrom!!..sharedStemNoTo!!
                }
                current = ParsedQuestion(
                    chapter = currentSection,
                    type = effectiveSectionType ?: QuestionType.SINGLE,
                    subtype = effectiveSubtype
                ).apply {
                    sectionType = effectiveSectionType
                    stem = qm.rest.trim()
                    // 记下原题号：stem 里的题号已被剥掉，但章末答案表按题号索引
                    sourceNumber = no
                    sourcePage = currentPage
                    if (pendingImages.isNotEmpty()) {
                        images.addAll(pendingImages)
                        pendingImages.clear()
                    }
                    if (inSharedStemScope) sharedStem = sharedStemBuf.toString().trim()
                    if (inSharedScope) sharedOptions.addAll(sharedOptionsBuf)
                }
                if (!inSharedScope) {
                    // 超出区间：这组备选答案已经用完，清掉避免继续往下泄漏
                    sharedOptionsBuf = mutableListOf()
                    sharedNoFrom = null
                    sharedNoTo = null
                }
                if (!inSharedStemScope && sharedStemBuf.isNotBlank()) {
                    sharedStemBuf = StringBuilder()
                    sharedStemNoFrom = null
                    sharedStemNoTo = null
                }
                appendingTo = 0
                continue
            }

            val q = current
            if (q == null) {
                // 题号出现前的材料/共用选项累积
                when (appendingTo) {
                    3 -> sharedStemBuf.appendLine(line)
                    4 -> {
                        val inlineOpts = splitInlineOptions(line)
                        if (inlineOpts.size >= 2) {
                            sharedOptionsBuf.addAll(inlineOpts)
                        } else {
                            val om = optionTightRegex.find(line) ?: optionRegex.find(line)
                            if (om != null && om.groupValues[2].isNotBlank()) {
                                sharedOptionsBuf += QuestionOption(om.groupValues[1].uppercase(), om.groupValues[2].trim())
                            } else if (sharedOptionsBuf.isNotEmpty()) {
                                val last = sharedOptionsBuf.removeAt(sharedOptionsBuf.lastIndex)
                                sharedOptionsBuf += last.copy(text = appendContinuation(last.text, line))
                            }
                        }
                    }
                }
                continue
            }

            // 「D. 选项正文　参考答案：A」——答案和选项在同一行。必须先于选项
            // 正则处理，否则整行会被当成 D 的正文，答案永远丢掉。
            // OfflineAnswerExtractor 已会过滤「答案解析：因为乙正确」，此处不再用 contains("答案解析") 误杀「答案解析：B，因为…」。
            val inlineAnswer = OfflineAnswerExtractor.find(line)
                ?.takeIf { it.answer.isNotBlank() }
            if (inlineAnswer != null && q.answer == null) {
                val before = inlineAnswer.before.trim()
                val inlineBeforeOpts = splitInlineOptions(before)
                if (inlineBeforeOpts.size >= 2) {
                    appendParsedOptions(q.options, inlineBeforeOpts) { tickAns ->
                        q.answer = mergeTickAnswer(q.answer, tickAns)
                    }
                    appendingTo = 2
                } else {
                    val omBefore = optionTightRegex.find(before) ?: optionRegex.find(before)
                    if (omBefore != null && before.isNotEmpty()) {
                        val optText = omBefore.groupValues[2].trim()
                        if (optText.isNotBlank()) {
                            q.options += QuestionOption(omBefore.groupValues[1].uppercase(), optText)
                            appendingTo = 2
                        }
                    } else if (before.isNotEmpty()) {
                        q.stem = if (q.stem.isBlank()) before else q.stem + "\n" + before
                    }
                }
                q.answer = inlineAnswer.answer
                val inlineAnalysis = (inlineAnswer.analysis
                    ?: inlineAnswer.after.trimStart('，', ',', '。', '；', ';', '：', ':', ' ').takeIf { it.isNotBlank() })
                inlineAnalysis?.let { a ->
                    // 答案后还有一句没有「解析」标签：保守地当解析续文，不塞回题干/选项。
                    q.analysis = listOfNotNull(q.analysis?.takeIf { it.isNotBlank() }, a)
                        .joinToString("\n")
                }
                continue
            }

            val am = answerRegex.find(line)
            if (am != null && q.answer == null && !line.contains("答案解析")) {
                q.answer = am.groupValues[1].trim()
                appendingTo = 1
                continue
            }

            // 「答案：B 解析：…」或「正确答案是 B，解析：…」把值抽出来后，
            // 同一行的剩余解析不能再丢。旧逻辑整行 continue，解析字段永远空。
            val an = analysisRegex.find(line)
            if (an != null) {
                q.analysis = (q.analysis ?: "") + an.groupValues[1].trim()
                appendingTo = 1
                continue
            }

            val inlineOpts = if (q.stem.isNotBlank()) splitInlineOptions(line) else emptyList()
            if (inlineOpts.size >= 2) {
                appendParsedOptions(q.options, inlineOpts) { tickAns ->
                    q.answer = mergeTickAnswer(q.answer, tickAns)
                }
                appendingTo = 2
                continue
            }

            val om = optionTightRegex.find(line) ?: optionRegex.find(line)
            if (om != null && q.stem.isNotBlank()) {
                appendParsedOptions(
                    q.options,
                    listOf(QuestionOption(om.groupValues[1].uppercase(), om.groupValues[2].trim()))
                ) { tickAns ->
                    q.answer = mergeTickAnswer(q.answer, tickAns)
                }
                appendingTo = 2
                continue
            }

            when (appendingTo) {
                0 -> q.stem = appendContinuation(q.stem, line)
                1 -> q.analysis = (q.analysis ?: "").let { if (it.isEmpty()) line else it + "\n" + line }
                2 -> if (q.options.isNotEmpty()) {
                    val last = q.options.removeAt(q.options.lastIndex)
                    q.options += last.copy(text = appendContinuation(last.text, line))
                }
                else -> Unit
            }
        }
        flush()
    }

    /**
     * 按出现顺序补齐缺失的章节序号。
     *
     * 场景：OCR 把「第七章」那一行漏掉，或整章标题没被识别出来，结果章节序列
     * 变成 第六章 → 线粒体遗传 / 单基因遗传病 / 多基因遗传病 / 第八章 ……
     * 用户希望「前后数字能连得上」，所以这里把没有章号的章节按序插补成
     * 第七章、第八章……（只在**明确缺失**的位置补，已有的序号一律不动）。
     */
    private fun fillMissingChapterNumbers(questions: List<ParsedQuestion>): List<ParsedQuestion> {
        val mapping = HeadingClassifier.fillMissingChapterNumbers(
            questions.mapNotNull { it.chapter }
        )
        if (mapping.isEmpty()) return questions
        questions.forEach { q ->
            q.chapter?.let { c -> mapping[c]?.let { q.chapter = it } }
        }
        return questions
    }

    /** 从章节名里取出章号（阿拉伯或中文数字）；取不到返回 null */
    private fun chapterNumber(name: String): Int? {
        val m = Regex("""第\s*([一二三四五六七八九十百零\d]{1,4})\s*(?:单元|[章节篇卷讲])""").find(name) ?: return null
        return parseChineseNumber(m.groupValues[1])
    }

    private fun parseChineseNumber(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        val digit = mapOf(
            '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
            '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        // 单字「十」= 10。漏了这一条会让「第十章」「第十章多基因病」这类最常见的
        // 章号全部取不到（返回 null），进而导致同章重复判断失效、按章回填答案错位。
        if (s == "十") return 10
        if (s.length == 1) return digit[s[0]]
        // 十、十一、二十、二十三 ……
        if (s.startsWith("十")) return 10 + (digit[s.getOrNull(1)] ?: 0)
        val idx = s.indexOf('十')
        if (idx > 0) {
            val tens = digit[s[idx - 1]] ?: return null
            val ones = if (idx + 1 < s.length) digit[s[idx + 1]] ?: 0 else 0
            return tens * 10 + ones
        }
        return null
    }

    private fun chineseNumber(n: Int): String {
        if (n <= 10) return listOf("一", "二", "三", "四", "五", "六", "七", "八", "九", "十")[n - 1]
        if (n < 20) return "十" + chineseNumber(n - 10)
        val tens = n / 10
        val ones = n % 10
        return chineseNumber(tens) + "十" + if (ones == 0) "" else chineseNumber(ones)
    }

    /** 避免把 "3.5厘米"、"2023.1" 之类识别为题号 */
    private fun isLikelyNotQuestion(number: String, rest: String): Boolean {
        if (number.length > 4) return true
        return rest.isNotEmpty() && rest[0].isDigit()
    }

    private val bracketObjectiveAnswerRegex = Regex(
        """([（(])\s*([A-Ha-h](?:\s*[,，、/\s]?\s*[A-Ha-h]){0,7})\s*([）)])\s*[。．.?!？！:：]?\s*$"""
    )
    private val bracketJudgeAnswerRegex = Regex(
        """([（(])\s*(对|错|正确|错误|√|✔|✓|×|✗|T|F)\s*([）)])\s*[。．.?!？！:：]?\s*$"""
    )
    private val medicalPrefixBeforeParenRegex = Regex("""(?:维生素|维他命|亚型|基因|抗原|抗体|[型族链区组级期度])\s*$""")

    internal fun splitInlineOptions(line: String): List<QuestionOption> {
        val firstMatch = optionTightRegex.find(line) ?: optionRegex.find(line) ?: return emptyList()
        val firstKey = firstMatch.groupValues[1].uppercase()[0]
        val contentStart = firstMatch.range.last + 1 - firstMatch.groupValues[2].length
        val seps = inlineOptionSepRegex.findAll(line, startIndex = contentStart).toList()
        if (seps.isEmpty()) return emptyList()

        val result = mutableListOf<QuestionOption>()
        var curKey = firstKey
        var curTextStart = contentStart
        for (sep in seps) {
            val nextKey = sep.groupValues[1].uppercase()[0]
            if (nextKey <= curKey) continue
            val segText = line.substring(curTextStart, sep.range.first).trim()
            if (segText.isEmpty()) return emptyList()
            result += QuestionOption(curKey.toString(), segText)
            curKey = nextKey
            curTextStart = sep.range.last + 1
        }
        if (result.isEmpty()) return emptyList()
        val tailText = line.substring(curTextStart).trim()
        if (tailText.isEmpty()) return emptyList()
        result += QuestionOption(curKey.toString(), tailText)
        return result
    }

    private fun appendParsedOptions(
        target: MutableList<QuestionOption>,
        parsed: List<QuestionOption>,
        onTickAnswer: (String) -> Unit
    ) {
        for (opt in parsed) {
            var text = opt.text.trim()
            if (text.contains("√") || text.contains("✔") || text.contains("✓")) {
                onTickAnswer(opt.key.uppercase())
                text = text.replace(Regex("""[√✔✓]"""), "").trim()
            }
            target += QuestionOption(opt.key.uppercase(), text)
        }
    }

    private fun mergeTickAnswer(existing: String?, tick: String): String {
        val cur = existing.orEmpty().uppercase().filter { it in 'A'..'H' }
        val t = tick.uppercase().filter { it in 'A'..'H' }
        return (cur + t).toList().distinct().sorted().joinToString("")
    }

    private fun appendContinuation(prev: String, next: String): String {
        if (prev.isEmpty()) return next
        if (prev.endsWith("-")) return prev.dropLast(1) + next
        if (prev.trimEnd().endsWith("|") || next.trimStart().startsWith("|")) return prev + "\n" + next
        val last = prev.last()
        val first = next.first()
        val needSpace = (last.isLetterOrDigit() && last.code < 128) &&
            (first.isLetterOrDigit() && first.code < 128)
        return if (needSpace) "$prev $next" else prev + next
    }

    private fun normalizeQuestion(q: ParsedQuestion) {
        // 题干内嵌 "答案：B" / "答案：对"
        if (q.answer == null) {
            Regex("""(?:参考|正确|标准|本题)?答案\s*(?:[:：=]|为|是|选)?\s*(?:[\[【(（]\s*)?([A-Ha-h]{1,8}|对|错|正确|错误|√|×)(?![A-Za-z\u4e00-\u9fa5])""")
                .find(q.stem)?.let { m ->
                    q.answer = m.groupValues[1]
                    q.stem = q.stem.removeRange(m.range).trim()
                }
        }

        // 题干末尾 "：B" 型答案标注
        if (q.answer == null && q.options.isNotEmpty()) {
            trailingColonAnswerRegex.find(q.stem)?.let {
                q.answer = it.groupValues[1].uppercase()
                q.stem = q.stem.removeSuffix(it.value).trimEnd('：', ':', ' ')
            }
        }

        // 题干末尾括号内嵌答案：如 `下列哪项正确（ B ）`、`（AC）`、`（√）`、`（对）`
        if (q.answer == null) {
            val allOptKeys = (q.options + q.sharedOptions)
                .map { it.key.trim().uppercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            if (allOptKeys.isNotEmpty()) {
                bracketObjectiveAnswerRegex.find(q.stem)?.let { m ->
                    val prefix = q.stem.substring(0, m.range.first)
                    val letters = m.groupValues[2].uppercase().filter { it in 'A'..'H' }
                    val validLetters = letters.isNotEmpty() &&
                        letters.length == letters.toSet().size &&
                        letters.all { it.toString() in allOptKeys } &&
                        !medicalPrefixBeforeParenRegex.containsMatchIn(prefix)
                    if (validLetters) {
                        q.answer = letters
                        val open = m.groupValues[1]
                        val close = m.groupValues[3]
                        val suffix = q.stem.substring(m.range.first + open.length + m.groupValues[2].length + close.length)
                        val blankParen = if (open == "（") "（  ）" else "(  )"
                        q.stem = prefix + blankParen + suffix
                    }
                }
            } else {
                bracketJudgeAnswerRegex.find(q.stem)?.let { m ->
                    val prefix = q.stem.substring(0, m.range.first)
                    q.answer = m.groupValues[2]
                    val open = m.groupValues[1]
                    val close = m.groupValues[3]
                    val suffix = q.stem.substring(m.range.first + open.length + m.groupValues[2].length + close.length)
                    val blankParen = if (open == "（") "（  ）" else "(  )"
                    q.stem = prefix + blankParen + suffix
                }
            }
        }

        // 选项规范化：合并重复字母（OCR 拆行）、重排字母并映射答案
        val (opts, ans) = OptionNormalizer.normalize(q.options.toList(), q.answer)
        q.options.clear()
        q.options.addAll(opts)
        q.answer = ans
        if (q.sharedOptions.isNotEmpty()) {
            val (sopts, _) = OptionNormalizer.normalize(q.sharedOptions.toList(), null)
            q.sharedOptions.clear()
            q.sharedOptions.addAll(sopts)
        }

        q.stem = q.stem.trim()
        q.answer = normalizeAnswer(q.answer)
        q.analysis = q.analysis?.trim()?.takeIf { it.isNotBlank() }

        q.type = when {
            q.options.size == 2 && q.options.all { it.text in trueWords || it.text in falseWords } -> QuestionType.JUDGE
            q.options.isEmpty() && q.sectionType == QuestionType.TERM -> QuestionType.TERM
            q.options.isEmpty() && q.sectionType == QuestionType.SHORT_ANSWER -> QuestionType.SHORT_ANSWER
            q.options.isEmpty() && q.sharedOptions.isEmpty() && q.sectionType == QuestionType.JUDGE -> QuestionType.JUDGE
            q.options.isEmpty() && q.sharedOptions.isEmpty() && q.sectionType == QuestionType.FILL -> QuestionType.FILL
            q.options.isEmpty() && q.sharedOptions.isEmpty() -> {
                val a = q.answer
                when {
                    a != null && (a == "对" || a == "错") -> QuestionType.JUDGE
                    // 有下划线不一定就是填空：答案是一长句时（概念题常写成「解释××：___」）
                    // 判定为名词解释/简答更贴近实际，否则用户会被要求「填空」答一整段话。
                    q.stem.contains("___") || q.stem.contains("__") ->
                        if (a != null && a.length > 10 && isTermStem(q.stem)) QuestionType.TERM
                        else QuestionType.FILL
                    isTermStem(q.stem) -> QuestionType.TERM
                    else -> QuestionType.SHORT_ANSWER
                }
            }
            q.answer != null && q.answer!!.length >= 2 && q.answer!!.all { it in 'A'..'H' } -> QuestionType.MULTIPLE
            q.sectionType == QuestionType.MULTIPLE || explicitMultiHintRegex.containsMatchIn(q.stem) -> QuestionType.MULTIPLE
            else -> QuestionType.SINGLE
        }

        if (q.type == QuestionType.JUDGE) {
            // 判断题永远给两行固定选项，答案归一成 A/B。
            // 旧实现只在 options.isEmpty() 时补，且补的是「对/错」；
            // 现在统一走 JudgeOptions，选项文案是「正确/错误」，与题库里
            // 常见的「（ ）」式判断题一致。
            val (jopts, jans) = com.examhelper.shua.data.model.JudgeOptions.normalize(
                q.type, q.options.toList(), q.answer
            )
            q.options.clear()
            q.options.addAll(jopts)
            q.answer = jans
        }

        // 医学题型子类型
        q.subtype = q.subtype?.takeIf { it.isNotBlank() } ?: when {
            q.sharedStem != null -> "A3"
            q.sharedOptions.isNotEmpty() -> "B"
            q.type == QuestionType.SINGLE -> if (caseStartRegex.containsMatchIn(q.stem.take(20))) "A2" else "A1"
            else -> null
        }
    }

    private fun sectionTypeFromHeading(text: String): QuestionType? = when {
        text.contains("名词解释") -> QuestionType.TERM
        text.contains("简答") || text.contains("问答") || text.contains("论述") ||
            text.contains("案例分析") || text.contains("病例分析") -> QuestionType.SHORT_ANSWER
        text.contains("填空") -> QuestionType.FILL
        text.contains("判断") || text.contains("是非") || text.contains("对错") -> QuestionType.JUDGE
        text.contains("多选") || text.contains("多项") || Regex("""(?i)\bX\s*型?题?""").containsMatchIn(text) -> QuestionType.MULTIPLE
        text.contains("单选") || Regex("""(?i)\b(?:A[1-4]|B[12])\s*型?题?""").containsMatchIn(text) -> QuestionType.SINGLE
        else -> null
    }

    private fun subtypeFromHeading(text: String): String? = when {
        Regex("""(?i)\bB1\s*型?题?""").containsMatchIn(text) -> "B1"
        Regex("""(?i)\bB2\s*型?题?""").containsMatchIn(text) -> "B2"
        text.contains("A4型") -> "A4"
        text.contains("A3型") -> "A3"
        text.contains("A2型") -> "A2"
        text.contains("A1型") -> "A1"
        else -> null
    }

    /**
     * 「单项选择题 / 多选题 / 判断题 / 填空题 / 名词解释」这类标题是题型分组，不是章节。
     *
     * 判定已抽到 [HeadingClassifier]，这里只保留转发 —— AI 解析链路
     * （[ChunkPlanner]）与落库兜底（[com.examhelper.shua.data.repo.BankRepository]）
     * 现在共用同一份规则，不会再出现「正则路径滤掉了、AI 路径放进来」的分裂。
     */
    private fun isTypeHeading(title: String): Boolean = HeadingClassifier.isTypeHeading(title)

    /** 该行是否已经是题目/选项/答案等实质内容（用于判断「第六章」下一行到底是不是章名） */
    private fun looksLikeQuestionOrSection(line: String): Boolean {
        if (line.length > 30) return true
        if (matchQuestionStart(line) != null) return true
        if (answerRegex.matches(line) || analysisRegex.matches(line)) return true
        if (optionTightRegex.matches(line)) return true
        return false
    }

    fun normalizeAnswer(raw: String?): String? {
        var a = raw?.trim()?.uppercase() ?: return null
        when {
            a in listOf("√", "T", "Y", "TRUE", "对", "正确", "是") -> a = "对"
            a in listOf("×", "X", "F", "N", "FALSE", "错", "错误", "否") -> a = "错"
        }
        return a.takeIf { it.isNotBlank() }
    }

    /** 「解释××」「名词解释：××」「简述××的概念/定义/机制」这类纯概念题判为名词解释 */
    private fun isTermStem(stem: String): Boolean {
        val s = stem.trim()
        if (s.length > 60) return false  // 太长的多半是论述题
        return termPrefixRegex.containsMatchIn(s) ||
            (s.contains("概念") || s.contains("定义") || s.contains("名词")) &&
            (s.startsWith("简述") || s.startsWith("什么") || s.startsWith("何谓") || s.startsWith("试述"))
    }

    private val termPrefixRegex =
        Regex("^(名词解释|解释名词|解释|什么是|什么是\"|何谓|试述)")
}
