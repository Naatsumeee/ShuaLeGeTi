package com.examhelper.shua.data.ocr

/** Compare two reads of one contour. Never infer missing words from a vocabulary. */
internal data class LineReview(val text:String, val restored:Boolean=false, val uncertain:Boolean=false) {
    companion object {
        private fun Char.han() = this in '\u4e00'..'\u9fff'
        private fun Char.fold() = if (this in '！'..'～') this - 0xfee0 else this
        private val answer = Regex("""^\s*(参考)?答案\s*[:：]""")
        private val variable = Regex("""([xX])\s*[+\-*/=]""")
        private val variableUse = Regex("""×(?=的值|等于|为多少)""")

        fun check(original:String, tight:String, scores:FloatArray):LineReview {
            val keep = LineReview(original)
            if (tight.isBlank() || original==tight) return keep
            val a=original.filterNot(Char::isWhitespace).map { it.fold() }.joinToString("")
            val b=tight.filterNot(Char::isWhitespace).map { it.fold() }.joinToString("")
            if (a==b) return keep
            val warn=LineReview(original,uncertain=true)
            if (answer.containsMatchIn(original) || scores.size!=tight.length) return warn
            // Only resolve a standalone variable that was already defined on the same line.
            val x=variable.find(a)?.groupValues?.get(1)
            if (x!=null && '×' in a && variableUse.replace(a,x)==b)
                return LineReview(variableUse.replace(original,x),restored=true,uncertain=true)
            if (b.length<=a.length) {
                // A tighter crop can lose the last punctuation mark.
                return if (a.filter(Char::isLetterOrDigit)==b.filter(Char::isLetterOrDigit) &&
                    a.trimEnd('?', '。', ',','.')==b.trimEnd('?', '。', ',','.')) keep else warn
            }
            val average=scores.average()
            if (b.length-a.length > maxOf(2,a.length/2) || average<.86) return warn
            var i=0
            var weak=false
            for ((j,c) in tight.withIndex()) {
                if (c.isWhitespace()) continue
                if (i<a.length && c.fold()==a[i]) i++
                else {
                    if (!c.han()) return warn
                    // A single weak character needs strong evidence on both sides.
                    val anchored = b.length==a.length+1 && average>=.92 &&
                        j>0 && j<scores.lastIndex && scores[j-1]>=.95f && scores[j+1]>=.95f
                    if (scores[j] < (if (anchored) .50f else .60f)) return warn
                    if (scores[j]<.8f || c in "不无非未否错除禁勿忌") weak=true
                }
            }
            return if (i==a.length) LineReview(tight,restored=true,uncertain=weak) else warn
        }
    }
}
