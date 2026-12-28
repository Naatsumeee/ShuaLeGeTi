package com.examhelper.shua.data.parse

/** Only consume a table after a numbered header and an exact cell count.
 * Ambiguous or incomplete rows must never shift answers to the following question. */
internal object AnswerGrid {
    private val separator = Regex("""[\s,，、|｜;；:：]+""")
    private val number = Regex("""[1-9]\d{0,3}""")
    private val choice = Regex("""[A-H]{1,8}|正确|错误|对|错""")
    private fun cells(line:String) = line.trim().split(separator).filter(String::isNotEmpty)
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

    fun normalize(text:String, collected: MutableList<Pair<Int, String>>? = null):String {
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
                        result += ids.zip(answers).map { (n,a) -> "$n. $a" }
                        i=nextIndex+1
                        continue
                    }
                }
                if (row.size in 2..16 && row.size%2==0 && row.chunked(2).all { it==listOf("题号","答案") }) {
                    var j = i+1
                    val columns = List(row.size/2) { mutableListOf<Pair<String,String>>() }
                    while (j<lines.size) {
                        if (page.matches(lines[j].trim()) || lines[j].isBlank()) { j++; continue }
                        val values = cells(lines[j])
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
                        result += all.map { (n,a) -> "$n. $a" }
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
