package com.examhelper.shua.data.ocr

import kotlinx.serialization.Serializable

@Serializable
data class ReviewRegion(val left:Float,val top:Float,val right:Float,val bottom:Float, val line: String? = null) {
    companion object {
        fun replaceUnique(page: String, original: String, candidate: String): String? {
            if (original.isBlank() || candidate.isBlank() || listOf(original, candidate).any {
                    "[[" in it || "]]" in it || '\n' in it || '\r' in it
                }) return null
            val match = Regex("(?m)^" + Regex.escape(original) + "$").findAll(page).singleOrNull() ?: return null
            return page.replaceRange(match.range, candidate)
        }

        fun from(box:Box,w:Int,h:Int,rotated:Boolean): ReviewRegion? {
            if (w<=0 || h<=0) return null
            val l=box.left.coerceIn(0,w).toFloat()/w
            val r=box.right.coerceIn(0,w).toFloat()/w
            val t=box.top.coerceIn(0,h).toFloat()/h
            val b=box.bottom.coerceIn(0,h).toFloat()/h
            if (l>=r || t>=b) return null
            return if (rotated) ReviewRegion(1-r,1-b,1-l,1-t) else ReviewRegion(l,t,r,b)
        }
    }
}
