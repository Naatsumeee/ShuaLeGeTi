package com.examhelper.shua.data.parse

/**
 * 把「答案区」的答案绑定回题目。
 *
 * 与 [AnswerSheet] 的分工：`AnswerSheet` 只负责把一段答案区文本解析成
 * `题号 → 答案` 的有序列表；本类负责判断「这条答案属于哪道题」。
 *
 * ## 为什么不能按全局下标填
 *
 * 真实试卷的答案区是这样的（`.shots/app_raw13.txt` 第六章实测）：
 *
 * ```
 * 三、参考答案
 * （一)名词解释
 * 1．纯质性（homoplasmy ):是指……
 * （二）选择题
 * 【A1型题】
 * 1.D2.B
 * …
 * 10.A
 * 【A2型题】
 * 11.A 12.E …
 * 【B1型题】
 * 21.A 22.D …
 * （三）简答题
 * 1.什么是mtDNA？……
 * ```
 *
 * 三个坑叠在一起：
 * 1. **题号在每章内重新从 1 开始** —— 全书共用一张表会把第 7 章的 `1.A`
 *    填到第 6 章第 1 题上；
 * 2. **同一章里名词解释和选择题各自从 1 编号**，所以 `题号 → 答案` 不能用 Map，
 *    `AnswerSheet` 因此返回 List；
 * 3. **AI 解析产出的题干通常不带题号**（模型把题号剥掉了），所以「从题干里
 *    取题号」这条路在 AI 链路上几乎永远拿不到值。旧实现退回到
 *    `table[i + 1]`，而 `i` 是**全书**下标 —— 第 7 章第 1 题被当成全书第 35 题，
 *    整章一条答案都配不上。这就是「AI 导入答案覆盖率极低」的根因。
 *
 * ## 现在的判据
 *
 * 客观题只按章和可核对的题号绑定。题号重复、候选冲突或选项不符时保留空缺。
 * - 主观题**只按内容匹配**（2-gram 命中率），绝不按题号取字母。
 */
object AnswerBinder {

    /**
     * 待绑定的题目。
     *
     * `optionKeys` **必须把共用备选答案（B1/B2 型）一起算进来**：那类题的
     * `options` 是空的，选项挂在 `sharedOptions` 上。漏了这层这些题会被判成
     * 主观题，答案永远配不上（实测第六章 12 道 B1 全部丢失）。
     *
     * `number` 是原文题号，由调用方从结构化字段传进来。AI 解析产出的题干
     * 通常已被剥掉题号，只靠 [stem] 里的前导数字取不到，必须显式给。
     */
    data class Item(
        val chapter: String?,
        val stem: String,
        val optionKeys: Set<String>,
        val number: Int? = null,
        /**
         * 这道题**在原文里属于客观题**（单选/多选/判断）。
         *
         * 即使 OCR 漏掉全部选项，也需要用原始题型检查同章重号。
         */
        val objectiveType: Boolean = optionKeys.size >= 2,
        val multipleAllowed: Boolean = true,
        val judge: Boolean = false
    ) {
        /** 结构化题号优先，其次从题干前导数字兜底 */
        val questionNo: Int? get() = number ?: leadingNumber(stem)
    }

    /** 主观题内容匹配阈值：与 [TextQuestionParser] 一致，容忍 OCR 吃掉一两个字 */
    private const val PROSE_MATCH_THRESHOLD = 0.55

    /** `第X章/节/篇/卷`，与 [LlmQuestionParser] 的分章规则保持一致 */
    private val chapterSplitRe = Regex(
        """(?m)^[ \t]*第\s*([一二三四五六七八九十百零\d]{1,4})\s*[章节篇卷]"""
    )

    /** 题干开头的题号（`1.` `2、` `（3）`），没有则 null */
    private val leadingNumberRe = Regex("""^\s*[（(]?\s*(\d{1,4})\s*[）)]?\s*[、.．,，:：)）]""")

    /**
     * 返回 `items 下标 → 答案`。配不上的题不会出现在结果里（留空让人工补，
     * 比填一个错答案安全）。
     */
    fun bind(rawText: String, items: List<Item>, issues: MutableMap<Int, String>? = null): Map<Int, String> {
        if (items.isEmpty()) return emptyMap()

        // 每章各自取自己的答案。两种排版并存，都要收：
        //  ① 独立答案区 —— 一行「参考答案」开头，下面按题型分组列 `1.D 2.B`
        //     （`AnswerSheet` 负责，题号在各题型组内重排，返回 List 不能转 Map）；
        //  ② 行内前缀表 —— `答案：1.B 2.C 3.A` 整行写在正文里，前面没有独立的
        //     「参考答案」行。早期只认 ①，这类表整块被当正文丢掉。
        // 没有答案的章（答案随题标注）整章跳过，AI 本身就能给出答案。
        val chapterNames = items.mapNotNull { it.chapter }.distinct()
        val rowsByChapter = LinkedHashMap<String?, MutableList<Pair<Int, String>>>()
        for ((key, span) in splitByChapters(AnswerGrid.forBinding(rawText), chapterNames)) {
            val rows = mutableListOf<Pair<Int, String>>()
            rows += AnswerSheet.parseAllRegions(span)
            rows += parseInlineTable(span)
            if (rows.isNotEmpty()) rowsByChapter.getOrPut(key) { mutableListOf() }.addAll(rows)
        }
        if (rowsByChapter.isEmpty()) return emptyMap()

        val out = HashMap<Int, String>()
        for ((key, idxs) in groupByChapter(items)) {
            val rows = rowsByChapter[key] ?: continue
            bindChapter(items, idxs, rows, out, issues)
        }
        return out
    }

    /** 行内前缀表：`答案：1.B 2.C 3.A`、`参考答案 1、B 2、C` */
    private val inlineTableHeaderRe = Regex("""(?:参考)?答案\s*[:：]?\s*(.+)""")
    private val inlinePairRe = Regex("""(\d{1,4})\s*[.、．:：)）]?\s*([A-H]{1,8}|对|错|正确|错误)""")

    /**
     * 抽 `答案：1.B 2.C` 这种行内表。
     *
     * **要求一行至少两对**：题干里也常出现「答案：B」这种，单对一律不当表，
     * 否则会把题干自带答案错认成答案表（`单条答案不算答案表避免误判` 用例守着）。
     */
    private fun parseInlineTable(span: String): List<Pair<Int, String>> {
        val out = mutableListOf<Pair<Int, String>>()
        for (line in span.lines()) {
            val hit = inlineTableHeaderRe.find(line) ?: continue
            val payload = hit.groupValues[1]
            if (AnswerGrid.looksLikeRange(payload)) {
                AnswerGrid.compact(payload)?.let { out += it }
                continue
            }
            val pairs = inlinePairRe.findAll(payload).filter {
                payload.getOrNull(it.range.first - 1) !in listOf('I', 'l', 'Ｏ', 'O')
            }.toList()
            if (pairs.size < 2) continue
            pairs.forEach { p ->
                val no = p.groupValues[1].toIntOrNull() ?: return@forEach
                if (no in 1..9999) out += no to p.groupValues[2]
            }
        }
        return out
    }

    /** 按章号把题目下标分组，保持原顺序 */
    private fun groupByChapter(items: List<Item>): Map<String?, List<Int>> {
        val groups = LinkedHashMap<String?, MutableList<Int>>()
        for (i in items.indices) {
            groups.getOrPut(chapterKey(items[i].chapter)) { mutableListOf() } += i
        }
        return groups
    }

    private fun bindChapter(
        items: List<Item>,
        idxs: List<Int>,
        rows: List<Pair<Int, String>>,
        out: MutableMap<Int, String>,
        issues: MutableMap<Int, String>?
    ) {
        val letters = linkedMapOf<Int, MutableSet<String>>()
        val prose = mutableListOf<String>()
        for ((no, ans) in rows) {
            val t = ans.trim()
            if (t.isEmpty()) continue
            if (isLetterOnly(t)) letters.getOrPut(no) { linkedSetOf() }.add(t)
            else if (t.length > 8) prose += t
        }

        val objective = idxs.filter { items[it].objectiveType }

        // 主通道：按题号精确填。题号来自结构化字段（AI 的 `number`）或题干前导数字。
        // 只有题号在表里唯一且答案合规时才采纳。
        val byNo = LinkedHashMap<Int, MutableList<Int>>()
        for (idx in objective) {
            val n = items[idx].questionNo ?: continue
            byNo.getOrPut(n) { mutableListOf() } += idx
        }
        for ((n, targets) in byNo) {
            val candidates = letters[n] ?: continue
            for (idx in targets) {
                val reason = when {
                    targets.size > 1 -> "同章题号重复"
                    candidates.size > 1 -> "答案表冲突（${candidates.joinToString(" / ")}）"
                    !items[idx].multipleAllowed && candidates.single().count { it in 'A'..'H' } > 1 -> "题型与多选答案不符"
                    !accepts(items[idx].optionKeys, candidates.single(), items[idx].judge) -> "答案与选项不符"
                    else -> null
                }
                if (reason == null) out[idx] = candidates.single()
                else issues?.put(idx, reason)
            }
        }
        if (issues != null && letters.isNotEmpty()) {
            objective.filter { items[it].questionNo == null }.forEach { issues[it] = "缺少可核对的题号" }
        }

        // 主观题只按内容配：题号在名词解释/简答题里同样从 1 重来，按号取必然错位
        if (prose.isNotEmpty()) {
            for (idx in idxs) {
                if (items[idx].objectiveType || out.containsKey(idx)) continue
                val stem = items[idx].stem
                val hit = prose.firstOrNull { proseScore(stem, it) >= PROSE_MATCH_THRESHOLD }
                if (hit != null) out[idx] = hit
            }
        }
    }

    /** 答案里出现的每个字母都必须是本题选项之一；判断题文字答案放行 */
    internal fun accepts(optionKeys: Set<String>, answer: String, judge: Boolean = false): Boolean {
        if (answer.all { it in 'A'..'H' } && answer.toSet().size != answer.length) return false
        if (optionKeys.isEmpty()) return true
        val letters = optionKeys.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val tokens = answer.split(Regex("""[\s,，、/]+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { token ->
            val u = token.trim().uppercase()
            u in letters || u in setOf("对", "错", "正确", "错误") || (judge && u in setOf("T", "F")) ||
                (u.length > 1 && u.toSet().size == u.length && u.all { it.toString() in letters })
        }
    }

    private fun isLetterOnly(s: String): Boolean {
        val t = s.trim()
        return t.isNotEmpty() && t.length <= 8 && t.all { it in "ABCDEFGH对错正确误TF√×" }
    }

    /**
     * 题干与答案正文的匹配分（0..1），算法与 [TextQuestionParser] 的
     * `answerProbeScore` 一致：题干所有相邻汉字二元组的命中比例。
     *
     * 不用「最长片段完全包含」：OCR 常吃掉题干一个字（「常染**色**质」被识别成
     * 「常染质」），完全包含判据会把整题判成无答案。保留一条快速通道 ——
     * 任一长度 ≥6 的汉字片段被答案原样包含，直接算满命中。
     */
    private fun proseScore(stem: String, answer: String): Double {
        if (answer.isBlank()) return 0.0
        val runs = Regex("""[\u4e00-\u9fa5]{2,}""").findAll(stem).map { it.value }.toList()
        if (runs.isEmpty()) return 0.0
        if (runs.any { it.length >= 6 && answer.contains(it) }) return 1.0
        val grams = mutableSetOf<String>()
        for (run in runs) {
            for (i in 0 until run.length - 1) grams += run.substring(i, i + 2)
        }
        if (grams.isEmpty()) return 0.0
        val hit = grams.count { answer.contains(it) }
        return hit.toDouble() / grams.size
    }

    private val ordinal = Regex("""^\s*第\s*(\d{1,4})\s*道?题""")
    private fun leadingNumber(stem: String): Int? =
        (leadingNumberRe.find(stem) ?: ordinal.find(stem))?.groupValues?.get(1)?.toIntOrNull()

    /** 供调用方在题干没带题号时兜底取号（AI 输出的题干通常已被剥掉题号） */
    fun leadingNumberOf(stem: String): Int? = leadingNumber(stem)

    private fun chapterNumberOf(chapter: String?): Int? {
        if (chapter.isNullOrBlank()) return null
        val m = chapterSplitRe.find(chapter) ?: return null
        return parseChineseNumber(m.groupValues[1])
    }

    /**
     * 按题目里出现的章节名切 OCR 原文。除了「第X章」也认无章号章节标题，
     * 解决扫描件页眉丢章号时整章答案无法归组的问题。
     */
    private fun splitByChapters(rawText: String, chapterNames: List<String>): List<Pair<String?, String>> {
        val defs = chapterNames.mapNotNull { raw ->
            HeadingClassifier.cleanChapter(raw)?.let { clean ->
                val no = chapterNumberOf(clean)
                val key = if (no != null) "n:$no" else "b:${bodyKey(clean)}"
                key to (no to bodyKey(clean))
            }
        }
        if (defs.isEmpty()) return listOf(null to rawText)
        val byNumber = defs.mapNotNull { (key, value) -> value.first?.let { it to key } }.toMap()
        val byBody = defs.filter { it.second.second.length >= 2 }
            .associate { it.second.second to it.first }

        val lines = rawText.lines()
        val markers = mutableListOf<Pair<Int, String>>()
        var currentKey: String? = null
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            var key: String? = null
            val numbered = chapterSplitRe.find(trimmed)
            if (numbered != null) {
                key = parseChineseNumber(numbered.groupValues[1])?.let { byNumber[it] ?: "n:$it" }
            }
            if (key == null && trimmed.length in 4..40) {
                val normalized = bodyKey(trimmed)
                key = byBody[normalized]
                    ?: byBody.entries.firstOrNull { (body, _) ->
                        body.length >= 4 && normalized.length >= 4 &&
                            (normalized.startsWith(body) || body.startsWith(normalized))
                    }?.value
            }
            if (key != null && key != currentKey) {
                markers += index to key
                currentKey = key
            }
        }

        if (markers.isEmpty()) return listOf(null to rawText)
        val out = mutableListOf<Pair<String?, String>>()
        if (markers.first().first > 0) {
            out += null to lines.subList(0, markers.first().first).joinToString("\n")
        }
        for ((index, marker) in markers.withIndex()) {
            val start = marker.first
            val end = markers.getOrNull(index + 1)?.first ?: lines.size
            out += marker.second to lines.subList(start, end).joinToString("\n")
        }
        return out
    }

    private fun chapterKey(chapter: String?): String? {
        val clean = HeadingClassifier.cleanChapter(chapter) ?: return null
        val no = chapterNumberOf(clean)
        return if (no != null) "n:$no" else "b:${bodyKey(clean)}"
    }

    private fun bodyKey(text: String): String =
        HeadingClassifier.chapterBodyOf(text)
            .filter { it.isLetterOrDigit() }
            .lowercase()

    /** 中文/阿拉伯数字 → Int；单字「十」必须认，否则「第十章」取不到章号 */
    private fun parseChineseNumber(raw: String): Int? {
        val t = raw.trim()
        t.toIntOrNull()?.let { return it }
        if (t.isEmpty()) return null
        val digits = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        if (t == "十") return 10
        if (t.length == 2 && t[0] == '十') return 10 + (digits[t[1]] ?: return null)
        if (t.length == 2 && t[1] == '十') return (digits[t[0]] ?: return null) * 10
        if (t.length == 3 && t[1] == '十') {
            return (digits[t[0]] ?: return null) * 10 + (digits[t[2]] ?: return null)
        }
        return if (t.length == 1) digits[t[0]] else null
    }
}
