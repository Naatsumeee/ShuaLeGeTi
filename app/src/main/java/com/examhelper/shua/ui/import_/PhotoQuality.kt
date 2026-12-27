package com.examhelper.shua.ui.import_

import kotlin.math.*

internal data class PhotoQuality(val degrees: Float, val warning: String) {
    companion object {
        // Preview luminance only. Demand several independent text lines before rotating a page.
        fun inspect(w: Int, h: Int, pixels: IntArray): PhotoQuality {
            val gray = IntArray(w*h) { i ->
                val c = pixels[i]
                ((c shr 16 and 255)*77 + (c shr 8 and 255)*150 + (c and 255)*29) shr 8
            }
            val histogram = IntArray(256)
            val background = IntArray(36)
            val edges = ArrayList<Int>()
            var sharp = 0
            var gradients = 0
            for (y in 1 until h-1) for (x in 1 until w-1) {
                val i = y*w+x
                val g = gray[i]
                histogram[g]++
                val tile = y*6/h*6 + x*6/w
                background[tile] = max(background[tile], g)
                val diff = gray[i-w] - g
                if (abs(diff) > 10) gradients++
                if (abs(diff) > 55) sharp++
                if (diff > 45 && g < 175 && x in w/10 until w-w/10) edges.add(i)
            }
            fun quantile(f: Double): Int {
                var n = max(1, ((w-2)*(h-2)*f).toInt())
                for (i in histogram.indices) {
                    n -= histogram[i]
                    if (n <= 0) return i
                }
                return 255
            }
            background.sort()
            val warnings = buildList {
                if (quantile(.01) >= 248) add("可能过曝或空白")
                else if (quantile(.95)-quantile(.01) < 60) add("对比度低")
                if (gradients > w && sharp*25 < gradients) add("可能模糊")
                if (background[31]-background[4] > 60) add("光照不均")
            }
            val angle = if (w < 180 || edges.size !in w/2..w*h/9) 0f else {
                val scores = (-10..10).associateWith { step ->
                    val slope = tan(Math.toRadians(step*.5))
                    val rows = IntArray(h+w)
                    for (i in edges) rows[i/w + w/2 - ((i%w-w/2)*slope).roundToInt()]++
                    val peaks = rows.indices.filter { rows[it] >= max(6,w/40) }
                    var last = -10
                    var lines = 0
                    for (r in peaks) if (r-last > 6) { lines++; last = r }
                    if (lines < 3) 0.0 else rows.sumOf { it.toDouble()*it }
                }
                val best = scores.maxBy { it.value }
                if (abs(best.key) in 2..9 && best.value > scores.getValue(0)*1.3 &&
                    best.value > scores.values.sorted()[10]*1.25) best.key*.5f else 0f
            }
            return PhotoQuality(angle, warnings.joinToString(" · "))
        }
    }
}
