package com.examhelper.shua.data.ocr

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException

internal object LocalLineRepair {
    private val option = Regex("""^([A-D])[.．、]\s*(\d+(?:\.\d+)?)\s*([\u4e00-\u9fff]{0,4})$""")
    private val numbered = Regex("""^\d{1,4}[.．、]""")
    private val variable = Regex("""×\s*的值""")

    /** Only use adjacent, complete choice groups. A unit is a hint, never the replacement. */
    fun missingUnits(text:String):Map<String,String> {
        val groups = mutableMapOf<String,String>()
        val lines=text.lines().map { it.trim() }
        val counts=lines.groupingBy { it }.eachCount()
        for (i in 0..lines.size-4) {
            if (!lines[i].startsWith('A')) continue
            val rows=(0..3).mapNotNull { j ->
                option.matchEntire(lines[i+j])?.groupValues?.takeIf { it[1].single()=='A'+j }
            }
            if (rows.size!=4) continue
            val unit=rows.map { it[3] }.groupingBy { it }.eachCount()
                .entries.firstOrNull { it.key.isNotEmpty() && it.value==3 }?.key ?: continue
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

    suspend fun repair(
        page:OcrPageResult, engine:RapidOcrEngine, source:Bitmap,
        render:(suspend (Box,Float)->Bitmap)?
    ):OcrPageResult {
        val units=missingUnits(page.text)
        val targets=page.blocks.indices.mapNotNull { i ->
            val rank=priority(page.blocks[i],units)
            if(rank>0) i to rank else null
        }.sortedByDescending { it.second }.take(5)
        if (com.examhelper.shua.BuildConfig.DEBUG)
            android.util.Log.d("LocalLineRepair","candidates="+targets.size+" units="+units.size)
        if (targets.isEmpty()) return page
        val blocks=page.blocks.toMutableList()
        var changed=false
        for ((i,rank) in targets) {
            val old=blocks[i]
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
                if(confirmed!=null) {
                    blocks[i]=old.copy(text=confirmed.text,suspect=true,disputed=true,restored=true)
                    changed=true
                } else if(rank>=3 || read!=null && read.text.length>old.text.length) {
                    blocks[i]=old.copy(suspect=true,disputed=true)
                }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { blocks[i]=old.copy(suspect=true,disputed=true) }
        }
        val text=if (changed) MlKitOcrEngine.rebuildReadingOrder(blocks,page.pageWidth,page.layout) else page.text
        return page.copy(text=text,blocks=blocks)
    }
}
