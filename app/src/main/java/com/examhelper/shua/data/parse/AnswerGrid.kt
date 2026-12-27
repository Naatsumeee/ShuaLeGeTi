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

    fun normalize(text:String):String {
        if ("题号" !in text || "答案" !in text) return text
        val lines = text.lines()
        val result = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val row = cells(lines[i])
            if (row.firstOrNull()=="题号" && i+1<lines.size) {
                val ids = row.drop(1)
                val next = cells(lines[i+1])
                if (validIds(ids) && next.firstOrNull()=="答案") {
                    val values = next.drop(1)
                    val answers = if (values.size==1 && values.first().length==ids.size &&
                        values.first().all { it in 'A'..'H' }) values.first().map(Char::toString) else values
                    if (answers.size==ids.size && answers.all(choice::matches)) {
                        result += ids.zip(answers).map { (n,a) -> "$n. $a" }
                        i+=2
                        continue
                    }
                }
                if (row==listOf("题号","答案")) {
                    var j = i+1
                    val pairs = mutableListOf<Pair<String,String>>()
                    while (j<lines.size) {
                        val pair = cells(lines[j])
                        if(pair.size!=2 || !number.matches(pair[0]) || !choice.matches(pair[1])) break
                        pairs += pair[0] to pair[1]
                        j++
                    }
                    if (validIds(pairs.map { it.first })) {
                        result += pairs.map { (n,a) -> "$n. $a" }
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
