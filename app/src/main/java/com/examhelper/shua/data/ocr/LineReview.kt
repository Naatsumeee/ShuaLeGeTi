package com.examhelper.shua.data.ocr

/** Compare two reads of one contour. Never infer missing words from a vocabulary. */
internal data class LineReview(val text:String, val restored:Boolean=false, val uncertain:Boolean=false) {
    companion object {
        private fun Char.han() = this in '\u4e00'..'\u9fff'
        private fun Char.fold() = if (this in '！'..'～') this - 0xfee0 else this
        private val answer = Regex("""^\s*(参考)?答案\s*[:：]""")
        private val variable = Regex("""([xX])\s*[+\-*/=]""")
        private val variableUse = Regex("""×(?=的值|等于|为多少)""")

        private val xEquation = Regex("""×(?=\s*[+\-]\s*\d+\s*=)""")
        private val xReference = Regex("""×(?=\s*的值)""")

        // Match a single linear equation and its reference. Never replace multiplication
        // in an arbitrary expression. Both crops must agree on the entire equation.
        private val linear = Regex("""^(?:\d{1,4}[.、])?(?:若|设|已知)([x×])[+-]\d+=\d+[,。.]?(?:则|求)([x×])的值(?:是)?(?:多少|为多少)?[?。]?$""")
        private val clauseStop = Regex("""[.。](?=则|求)""")
        private fun equationText(s: String) = s.filterNot(Char::isWhitespace).map { it.fold() }
            .joinToString("").replace(clauseStop, ",").trimEnd('?')

        fun incompleteVariable(s: String) = '×' in s && "的值" in s && linear.matches(equationText(s))

        private fun variableRepair(original: String, tight: String, scores: FloatArray): LineReview? {
            if (!incompleteVariable(original) || tight.isBlank() || tight.length != scores.size) return null
            val a = equationText(original)
            val b = equationText(tight)
            if (a.replace('×','x') != b.replace('×','x')) return null
            val lhs = linear.matchEntire(a)!!.groupValues[1]
            if (lhs != "x" && (linear.matchEntire(b)?.groupValues?.get(1) != "x" ||
                    (scores.getOrNull(tight.indexOf('x')) ?: 0f) < .55f)) return null
            return LineReview(original.replace('×','x'), restored = true, uncertain = true)
        }

        fun check(original:String, tight:String, scores:FloatArray):LineReview {
            variableRepair(original, tight, scores)?.let { return it }
            val result = compare(original,tight,scores)
            if (!result.uncertain || result.restored || tight.length!=scores.size) return result
            // Require the same variable twice and a corroborating crop. Never
            // turn a multiplication between numbers into a variable.
            val fixed = xReference.replace(xEquation.replace(original,"x"),"x")
            if (xEquation.containsMatchIn(original) && xReference.containsMatchIn(original) && variable.containsMatchIn(fixed) &&
                fixed.filterNot(Char::isWhitespace).map { it.fold() } ==
                    tight.filterNot(Char::isWhitespace).map { it.fold() } &&
                scores.average() >= .85 && tight.indices.filter { tight[it]=='x' }.all { scores[it]>=.55f }) {
                return LineReview(fixed,true,true)
            }
            return recoverPunctuation(original,tight,scores) ?: result
        }

        // A tighter read may lose a final question mark or flatten an interior
        // Chinese comma. Restore only punctuation already present in the source.
        private fun recoverPunctuation(original:String, tight:String, scores:FloatArray):LineReview? {
            if (answer.containsMatchIn(original) || original.any(Char::isWhitespace) ||
                tight.any(Char::isWhitespace) || '，' !in original && !original.endsWith('？')) return null
            val aligned=StringBuilder()
            var i=0
            for (c in tight) {
                val prev=original.getOrNull(i)
                if (prev!=null && c.fold()==prev.fold()) { aligned.append(prev); i++ }
                else if (c=='.' && prev=='，' && i>0 && !original[i-1].isDigit()) {
                    aligned.append(prev); i++
                } else if (c.han()) aligned.append(c) else return null
            }
            val missingEnd = i==original.lastIndex && original.last()=='？'
            if (missingEnd) { aligned.append('？'); i++ }
            if (i!=original.length || aligned.length<=original.length) return null
            val check=compare(original,aligned.toString(),if (missingEnd) scores+1f else scores)
            return check.takeIf { it.restored }?.copy(uncertain=true)
        }

        private val proseMark = Regex("""(?<=[一-鿿])[,。?;!、.](?=[一-鿿]|$)""")
        private fun prose(s: String) = proseMark.replace(s, "")

        /** A weak secondary crop is a review hint, not evidence of multiple missing lines. */
        fun weakAlternative(original: String, scores: FloatArray, tight: String, other: FloatArray): Boolean {
            if (original.length < 8 || scores.size != original.length || tight.length != other.size ||
                tight.isBlank() || answer.containsMatchIn(original) || LocalLineRepair.critical(original, tight)) return false
            if (scores.average() < .93 || scores.any { it < .72f }) return false
            fun protected(s: String) = s.filterNot { it.han() || it.isWhitespace() }.map { it.fold() }
            if (protected(original) != protected(tight)) return false
            if (original.any(Char::isDigit) && original.filter(Char::isLetterOrDigit) != tight.filter(Char::isLetterOrDigit)) return false
            return other.average() + .06 < scores.average() || other.any { it < .50f }
        }

        private fun compare(original:String, tight:String, scores:FloatArray):LineReview {
            val keep = LineReview(original)
            if (tight.isBlank() || original==tight) return keep
            val a=original.filterNot(Char::isWhitespace).map { it.fold() }.joinToString("")
            val b=tight.filterNot(Char::isWhitespace).map { it.fold() }.joinToString("")
            if (a==b) return keep
            // Ignore punctuation between Chinese words only. Decimal points, operators,
            // answer letters and units must never be hidden by normalization.
            if (!answer.containsMatchIn(original) && prose(a) == prose(b)) return keep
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
