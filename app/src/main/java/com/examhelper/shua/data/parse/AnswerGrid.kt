package com.examhelper.shua.data.parse

/** Only consume a table after a numbered header and an exact cell count.
 * Ambiguous or incomplete rows must never shift answers to the following question. */
internal object AnswerGrid {
    private val separator = Regex("""[\s,，、|｜;；:：]+""")
    private val number = Regex("""[1-9]\d{0,3}""")
    private val choice = Regex("""[A-H]{1,8}|正确|错误|对|错""")
    private val joinedHeader = Regex("""^题号(?=答案(?:\s|$))""")
    private val mergedPairs = Regex("""(?:[1-9]\d{0,3}[A-H]){2,}""")
    private val tightPairs = Regex("""([1-9]\d{0,3})([A-H]{1,8})""")
    private fun cells(line:String) = joinedHeader.replace(line.trim(), "题号 ").split(separator).filter(String::isNotEmpty)

    // Expand compact pairs only under an explicit vertical header, never in prose.
    private fun verticalCells(line: String): List<String> {
        val row = cells(line)
        if (row.isEmpty() || !row.all { tightPairs.matches(it) }) return row
        return row.flatMap { tightPairs.matchEntire(it)!!.groupValues.drop(1) }
    }
    private fun validIds(ids:List<String>) = ids.size in 2..100 && ids.all(number::matches) &&
        ids.zipWithNext().all { (a,b) -> b.toInt() == a.toInt()+1 }

    private val range = Regex("""([1-9]\d{0,3})\s*[-–—~～至]\s*([1-9]\d{0,3})\s*[:：.．]?\s*([A-H]{2,100})""")
    private val page = Regex("""\[\[PG:\d+]]""")

    private val rangeStart = Regex("""^\s*\d{1,4}\s*[-–—~～至]\s*\d{1,4}""")
    fun looksLikeRange(line: String) = rangeStart.containsMatchIn(line)

    // Entire rows only, inside an answer region. Never split a multi-select cell by guesswork.
    fun compact(line: String): List<Pair<Int, String>>? {
        val result = mutableListOf<Pair<Int, String>>()
        var end = 0
        for (part in range.findAll(line)) {
            if (line.substring(end, part.range.first).replace(separator, "").isNotEmpty()) return null
            val (start, last, answers) = part.destructured
            val n = start.toInt()
            if (last.toInt() - n + 1 != answers.length) return null
            answers.forEachIndexed { i, letter -> result += n+i to letter.toString() }
            end = part.range.last+1
        }
        return result.takeIf { it.isNotEmpty() && line.substring(end).replace(separator, "").isEmpty() }
    }

    // OCR can split a table into two columns of loose cells. Do not let
    // the general "number on one line, answer on the next" fallback zip these.
    private fun damagedRows(lines: List<String>): Set<Int> {
        val unsafe = mutableSetOf<Int>()
        fun loose(i: Int): Boolean {
            val cell = lines[i].trim()
            return number.matches(cell) || choice.matches(cell.uppercase())
        }
        for (i in lines.indices) {
            if (!lines[i].trimStart().startsWith("题号")) continue
            val header = cells(lines[i])
            if (header.firstOrNull() != "题号") continue
            val vertical = header.size in 2..16 && header.chunked(2).all { it == listOf("题号","答案") }
            if (!vertical && (header.size < 2 || !header.drop(1).all(number::matches))) continue
            var j = i + 1
            while (j < lines.size && (lines[j].isBlank() || page.matches(lines[j].trim()))) j++
            if (vertical) {
                var start = i
                while (start > 0 && loose(start-1)) start--
                // A preceding split row like "9 10 A B" is not an answer for the last question.
                val previous = if (start > 0) cells(lines[start-1]) else emptyList()
                val half = previous.size / 2
                val splitRow = half >= 2 && half * 2 == previous.size &&
                    validIds(previous.take(half)) && previous.drop(half).all(choice::matches)
                if (splitRow) start--
                var end = j
                while (end < lines.size && loose(end)) end++
                // Bare alternating pairs can also be a shifted column with the first ID missing.
                val detached = splitRow || i - start >= 4
                if (detached) unsafe.addAll(start..i)
                if (end-j >= 2) unsafe.addAll(i until end)
                val startRow = j
                while (j < lines.size) {
                    if (page.matches(lines[j].trim()) || lines[j].isBlank()) { j++; continue }
                    val row = verticalCells(lines[j])
                    if (row.size == 1 && mergedPairs.matches(row.single())) {
                        unsafe.addAll(i..j)
                        j++
                        continue
                    }
                    if (row.size < 2 || row.any { !number.matches(it) && !choice.matches(it.uppercase()) }) break
                    j++
                }
                if (j > startRow) {
                    val raw = lines.subList(i,j).joinToString("\n")
                    val pairs = mutableListOf<Pair<Int,String>>()
                    normalize(raw, pairs)
                    val dataRows = (startRow until j).count { lines[it].isNotBlank() && !page.matches(lines[it].trim()) }
                    // A contiguous-looking suffix (2 D, 3 A, ...) after detached cells
                    // can be a shifted column. Never salvage it as a standalone table.
                    if (detached || i in unsafe || (dataRows >= 2 || verticalCells(lines[startRow]).size != header.size) &&
                        pairs.size != dataRows * (header.size/2)) unsafe.addAll(i until j)
                }
            } else if (j < lines.size && cells(lines[j]).firstOrNull() == "答案") {
                val raw = lines[i] + "\n" + lines[j]
                if (normalize(raw) == raw) {
                    var end = j+1
                    while (end < lines.size && loose(end)) end++
                    unsafe.addAll(i until end)
                }
            }
        }
        return unsafe
    }

    // Hold the suffix until OCR is complete: a later row can invalidate a whole grid.
    fun hasHeader(text: String) = "题号" in text && text.lineSequence().any {
        it.trimStart().startsWith("题号") && cells(it).firstOrNull() == "题号"
    }

    fun damaged(text: String) = "题号" in text && "答案" in text && damagedRows(text.lines()).isNotEmpty()

    // Project the rejected row numbers onto the ORIGINAL cuts, including overlapping chunks.
    // Changing the cuts could invalidate unrelated, already billed receipts.
    fun safeChunks(text: String, chunks: List<ChunkPlanner.Chunk>): List<ChunkPlanner.Chunk> {
        if ("题号" !in text || "答案" !in text) return chunks
        val unsafe = damagedRows(text.lines())
        if (unsafe.isEmpty()) return chunks
        return chunks.map { chunk ->
            val context = if (chunk.section != null && chunk.text.startsWith("[章节上下文] " + chunk.section + "\n")) 1 else 0
            val body = chunk.text.lines().mapIndexed { i, line ->
                if (i >= context && chunk.startLine + i - context in unsafe && !page.matches(line.trim())) "" else line
            }.joinToString("\n")
            when {
                body == chunk.text -> chunk
                body.lineSequence().drop(context).all { it.isBlank() || page.matches(it.trim()) } -> chunk.copy(text = "")
                else -> chunk.copy(text = body)
            }
        }
    }

    // Keep page markers and the original OCR file available for review.
    fun forBinding(text: String): String {
        if ("题号" !in text || "答案" !in text) return text
        val lines = text.lines()
        val unsafe = damagedRows(lines)
        return if (unsafe.isEmpty()) text else lines.mapIndexed { i, line ->
            if (i in unsafe && !page.matches(line.trim())) "" else line
        }.joinToString("\n")
    }

    fun normalize(text:String, collected: MutableList<Pair<Int, String>>? = null, omitTables: Boolean = false):String {
        if ("题号" !in text || "答案" !in text) return text
        val lines = text.lines()
        val result = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val row = cells(lines[i])
            if (row.firstOrNull()=="题号" && i+1<lines.size) {
                val ids = row.drop(1)
                var nextIndex = i+1
                while (nextIndex < lines.size && (lines[nextIndex].isBlank() || page.matches(lines[nextIndex].trim()))) nextIndex++
                val next = cells(lines.getOrNull(nextIndex).orEmpty())
                if (validIds(ids) && next.firstOrNull()=="答案") {
                    val values = next.drop(1)
                    val answers = if (values.size==1 && values.first().length==ids.size &&
                        values.first().all { it in 'A'..'H' }) values.first().map(Char::toString) else values
                    if (answers.size==ids.size && answers.all(choice::matches)) {
                        collected?.addAll(ids.zip(answers).map { (n, a) -> n.toInt() to a })
                        if (!omitTables) result += ids.zip(answers).map { (n,a) -> "$n. $a" }
                        i=nextIndex+1
                        continue
                    }
                }
                if (row.size in 2..16 && row.size%2==0 && row.chunked(2).all { it==listOf("题号","答案") }) {
                    var j = i+1
                    val columns = List(row.size/2) { mutableListOf<Pair<String,String>>() }
                    while (j<lines.size) {
                        if (page.matches(lines[j].trim()) || lines[j].isBlank()) { j++; continue }
                        val values = verticalCells(lines[j])
                        if (values.size != row.size || !values.chunked(2).all { number.matches(it[0]) && choice.matches(it[1]) }) break
                        columns.forEachIndexed { k, column -> column += values[2*k] to values[2*k+1] }
                        j++
                    }
                    // Tables may count down each pair of columns or across each row.
                    val down = columns.flatten()
                    val across = columns.first().indices.flatMap { r -> columns.map { it[r] } }
                    val all = when {
                        columns.all { validIds(it.map { pair -> pair.first }) } -> down
                        columns.size > 1 && validIds(across.map { it.first }) -> across
                        else -> emptyList()
                    }
                    if (all.isNotEmpty() && all.map { it.first }.distinct().size == all.size) {
                        collected?.addAll(all.map { (n, a) -> n.toInt() to a })
                        if (!omitTables) result += all.map { (n,a) -> "$n. $a" }
                        i=j
                        continue
                    }
                }
            }
            result+=lines[i++]
        }
        return result.joinToString("\n")
    }
}
