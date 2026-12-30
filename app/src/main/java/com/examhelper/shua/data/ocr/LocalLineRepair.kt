package com.examhelper.shua.data.ocr

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException

internal object LocalLineRepair {
    private val option = Regex("""^([A-D])[.．、]\s*(\d+(?:\.\d+)?)\s*([\u4e00-\u9fff]{0,4})$""")
    private val numbered = Regex("""^\d{1,4}[.．、]""")
    private val variable = Regex("""×\s*的值""")

    /** Only use adjacent, complete choice groups. A unit is a hint, never the replacement. */
    fun critical(a:String,b:String):Boolean {
        if (b.isBlank() || a==b) return false
        fun tokens(s:String)=s.filterNot(Char::isWhitespace).map {
            if (it in '！'..'～') it - 0xfee0 else it
        }.joinToString("")
        fun signature(s:String)=criticalToken.findAll(tokens(s)).map { it.value }.toList()
        return signature(a)!=signature(b) || FormulaGuard.sensitiveChange(a,b)
    }
    // The existing variable repair needs two matching uses and a tight crop.
    // It may resolve ×/x only. Never clear an independent numeric or negation conflict.
    fun unresolvedKey(original: String, alternate: String, review: LineReview): Boolean {
        if (!review.uncertain || !critical(original, alternate)) return false
        if (!review.restored) return true
        val x = original.replace(Regex("""×(?=\s*(?:[+\-]\s*\d+\s*=|的值))"""), "x")
        return x == original || x != review.text || critical(x, alternate)
    }

    // This only classifies a disagreement. Never rewrite the OCR result or
    // accept a bare C in the retained text, a product, or a changed operand.
    private val tempSuffix = Regex("""(?<=\d)C(?=[，,。；;？?]|$)""")
    private val equation = Regex("""(?<![\d.a-zA-Z])×(?=[+-]\d+=\d)""")
    fun notationOnly(original: String, alternate: String): Boolean {
        if (('℃' !in original && '×' !in original) || "答案" in original || "答案" in alternate) return false
        fun fold(s: String) = FormulaGuard.units(s).filterNot(Char::isWhitespace)
            .replace('．', '.').replace('，', ',').trimEnd('？', '?')
        if ('℃' in original && "体温" in original && 'C' in alternate) {
            val a = fold(original)
            val b = fold(alternate)
            if (a.count { it == '℃' } >= 2 && tempSuffix.containsMatchIn(b) &&
                a.replace("升高", "升") == tempSuffix.replace(b, "℃").replace("升高", "升")) return true
        }
        if ('×' in original && 'x' in alternate && "的值" in original) {
            val a = fold(original)
            val b = fold(alternate)
            return equation.containsMatchIn(a) && "×的值" in a &&
                equation.replace(a, "x").replace("×的值", "x的值") == b.replace("×的值", "x的值")
        }
        return false
    }

    // Rereads of the same crop are not independent. Only soften a demonstrably
    // truncated alternate when the full line survives a separate HD render.
    fun clippedAlternative(full: String, alternate: String, scores: FloatArray, other: FloatArray): Boolean {
        if (full.length < 8 || scores.size != full.length || scores.any { it < .85f } ||
            alternate.length !in 4 until full.length || other.size != alternate.length ||
            other.none { it < .65f } || "答案" in full) return false
        val lost = when {
            full.endsWith(alternate) -> full.dropLast(alternate.length)
            full.startsWith(alternate) -> full.drop(alternate.length)
            else -> return false
        }
        // Never downgrade a missing sign, decimal, unit or negation. Only a lost question ID.
        return lost.matches(Regex("""\d{1,4}[.．、]\s*""")) && full.endsWith(alternate) &&
            alternate.first() in '\u4e00'..'\u9fff'
    }

    internal fun hdConfirms(block: OcrBlock, text: String, scores: FloatArray): Boolean =
        block.clippedNumber && block.critical && text == block.text && scores.size == text.length &&
            scores.all { it >= .85f }

    private val criticalToken=Regex("""(?:参考)?答案[:：]?[A-H]{1,8}|[0-9]+(?:[.][0-9]+)?|[不无非未否错除禁勿忌±+−-]""")

    fun missingUnits(text:String, repeated:MutableSet<String> = mutableSetOf()):Map<String,String> {
        val groups = mutableMapOf<String,String>()
        val lines=text.lines().map { it.trim() }
        val counts=lines.groupingBy { it }.eachCount()
        for (i in 0..lines.size-4) {
            if (!lines[i].startsWith('A')) continue
            val rows=(0..3).mapNotNull { j ->
                option.matchEntire(lines[i+j])?.groupValues?.takeIf { it[1].single()=='A'+j }
            }
            if (rows.size!=4) continue
            // A repeated digit one place shorter than all peers warrants review only.
            for (row in rows) {
                val digits=row[2]
                if (digits.length in 2..6 && digits.all { it==digits.first() } && counts[row[0]]==1 &&
                    rows.count { it[3]==row[3] && it[2].length==digits.length+1 && '.' !in it[2] }==3)
                    repeated.add(row[0])
            }
            val unit=rows.map { it[3] }.groupingBy { it }.eachCount()
                .entries.firstOrNull { (full,count) ->
                    full.isNotEmpty() && (count==3 || count==2 && full.length>=2 &&
                        rows.count { it[3]==full.dropLast(1) }==2)
                }?.key ?: continue
            for (row in rows) if (counts[row[0]]==1 && row[3]!=unit && unit.startsWith(row[3]))
                groups[row[0]]=unit
        }
        return groups
    }

    fun confirm(text:String, candidate:String, scores:FloatArray, unit:String?):LineReview? {
        if (candidate.isBlank() || candidate.length!=scores.size) return null
        if (unit!=null) {
            val a=option.matchEntire(text.trim())?.groupValues ?: return null
            val b=option.matchEntire(candidate.trim())?.groupValues ?: return null
            if (a[1]!=b[1] || a[2]!=b[2] || b[3]!=unit || !unit.startsWith(a[3]) ||
                scores.takeLast(unit.length).any { it<.76f } || scores.average()<.86) return null
            return LineReview(text.trimEnd()+b[3].drop(a[3].length),true,true)
        }
        return LineReview.check(text,candidate,scores).takeIf { it.restored }?.copy(uncertain=true)
    }

    private fun priority(block:OcrBlock, units:Map<String,String>):Int {
        val text=block.text.trim()
        val box=block.box ?: return 0
        if (box.height<9 || box.width<20 || box.width>box.height*48 || block.restored) return 0
        if (text in units) return 4
        if (variable.containsMatchIn(text)) return 3
        if ((!block.irregular && !block.weakInterior) || !numbered.containsMatchIn(text) || text.count { it in '\u4e00'..'\u9fff' }<4) return 0
        return if (block.disputed) 2 else 1
    }

    internal fun hasDisagreement(original: String, candidate: String?, rank: Int): Boolean {
        if (candidate.isNullOrBlank()) return false
        fun folded(s: String) = buildString {
            for (c in s) if (!c.isWhitespace()) append(if (c in '！'..'～') c - 0xfee0 else c)
        }
        val a = folded(FormulaGuard.normalize(original))
        val b = folded(FormulaGuard.normalize(candidate))
        return a != b && (rank >= 3 || b.length >= a.length || critical(original, candidate))
    }

    // A failed read supplies no contrary text. Preserve any earlier, independent disagreement.
    private fun OcrBlock.unverified() = copy(suspect = true, disputed = true,
        weakAlternative = weakAlternative || (!disputed && !critical))

    suspend fun repair(
        page:OcrPageResult, engine:RapidOcrEngine, source:Bitmap,
        render:(suspend (Box,Float)->Bitmap)?
    ):OcrPageResult {
        val repeated=mutableSetOf<String>()
        val units=missingUnits(page.text,repeated)
        val reviewed=page.copy(blocks=page.blocks.map {
            when {
                it.text.trim() in repeated -> it.copy(suspect=true,disputed=true,critical=true,notationOnly=false)
                it.text.trim() in units && engine.tier.repairLimit == 0 -> it.unverified()
                else -> it
            }
        })
        // FAST has no HD rereads. Preserve unit warnings but skip the page-wide target sort.
        if (engine.tier.repairLimit == 0) return reviewed
        val targets=page.blocks.indices.mapNotNull { i ->
            val block = page.blocks[i]
            val box = block.box
            val formula = box != null && box.height in 9..180 && box.width in 20..2200 &&
                page.layout.formulaBoxes.any { FormulaGuard.overlaps(box, it) }
            val rank = maxOf(if (formula) 3 else 0, priority(block,units))
            if(rank>0) i to rank else null
        }.sortedByDescending { it.second }.take(engine.tier.repairLimit)
        if (com.examhelper.shua.BuildConfig.DEBUG)
            android.util.Log.d("LocalLineRepair","candidates="+targets.size+" units="+units.size)
        if (targets.isEmpty()) return reviewed
        val blocks=reviewed.blocks.toMutableList()
        var changed=false
        for ((i,rank) in targets) {
            var old=blocks[i]
            val b=old.box!!
            val pad=(b.height/5).coerceIn(2,16)
            val rect=Box((b.left-pad).coerceAtLeast(0),b.top.coerceAtLeast(0),
                (b.right+pad).coerceAtMost(source.width),b.bottom.coerceAtMost(source.height))
            if(rect.width !in 20..2200 || rect.height !in 9..180) continue
            try {
                // Separate crowded glyphs when both crops agreed despite a weak interior character.
                val stretch=if (old.weakInterior && !old.irregular && rank<=2) 1.24f else 1f
                val patch=render?.invoke(rect,stretch) ?: Bitmap.createBitmap(source,rect.left,rect.top,rect.width,rect.height)
                val read=try { engine.readLine(patch) } finally { if (patch!==source) patch.recycle() }
                val confirmed=read?.let { confirm(old.text,it.text,it.charScores,units[old.text.trim()]) }
                if (read!=null && (confirmed?.let { unresolvedKey(old.text, read.text, it) }
                        ?: critical(old.text, read.text))) {
                    old=old.copy(suspect=true,disputed=true,critical=true,
                        notationOnly = (!old.critical || old.notationOnly) && notationOnly(old.text, read.text))
                    blocks[i]=old
                }
                if (render != null && read != null && hdConfirms(old, read.text, read.charScores)) {
                    blocks[i] = old.copy(critical = false, weakAlternative = true)
                } else if(confirmed!=null) {
                    blocks[i]=old.copy(text=FormulaGuard.normalize(confirmed.text),suspect=true,disputed=true,restored=true,weakAlternative=false)
                    changed=true
                } else if (read?.text.isNullOrBlank()) {
                    blocks[i] = old.unverified()
                } else if (hasDisagreement(old.text,read?.text,rank)) {
                    blocks[i]=old.copy(suspect=true,disputed=true,weakAlternative=false)
                }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { blocks[i]=old.unverified() }
        }
        val text=if (changed) MlKitOcrEngine.rebuildReadingOrder(blocks,page.pageWidth,page.layout) else page.text
        return page.copy(text=text,blocks=blocks)
    }
}
