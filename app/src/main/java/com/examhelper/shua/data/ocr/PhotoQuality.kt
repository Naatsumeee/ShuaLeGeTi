package com.examhelper.shua.data.ocr

import kotlin.math.*

internal data class PhotoQuality(val degrees: Float, val warning: String) {
    companion object {
        /** Inverse of DocumentScanner's fit-to-page rotation. Review overlays and figure crops
         * always refer to the unfiltered input, even when a retry was enlarged or deskewed. */
        fun restore(page: OcrPageResult, width: Int, height: Int, degrees: Float): OcrPageResult {
            if (degrees == 0f && width == page.pageWidth && height == page.pageHeight) return page
            val a = Math.toRadians(degrees.toDouble())
            val c = cos(a)
            val s = sin(a)
            val scale = min(width / (width * c + height * abs(s)), height / (height * c + width * abs(s)))
            fun box(rect: Box): Box {
                val x = (rect.left + rect.right) * .5 * width / page.pageWidth - width * .5
                val y = (rect.top + rect.bottom) * .5 * height / page.pageHeight - height * .5
                val cx = (x*c-y*s)/scale + width*.5
                val cy = (x*s+y*c)/scale + height*.5
                val w = rect.width * .5 * width / page.pageWidth
                val h = rect.height * .5 * height / page.pageHeight
                val dx = (w*c+h*abs(s))/scale
                val dy = (h*c+w*abs(s))/scale
                return Box(floor(cx-dx).toInt().coerceIn(0,width),floor(cy-dy).toInt().coerceIn(0,height),
                    ceil(cx+dx).toInt().coerceIn(0,width),ceil(cy+dy).toInt().coerceIn(0,height))
            }
            val old = page.layout
            return page.copy(pageWidth=width,pageHeight=height,
                blocks=page.blocks.map { it.copy(box=it.box?.let(::box)) },
                layout=old.copy(regions=old.regions.map { it.copy(box=box(it.box)) },
                    noiseBoxes=old.noiseBoxes.map(::box), tableBoxes=old.tableBoxes.map(::box),
                    formulaBoxes=old.formulaBoxes.map(::box), figureBoxes=old.figureBoxes.map(::box),
                    columnCuts=old.columnCuts.map { (it.toDouble()*width/page.pageWidth).roundToInt() }))
        }

        fun preview(src: android.graphics.Bitmap): PhotoQuality {
            val scale = minOf(1f, 600f / max(src.width, src.height))
            val small = android.graphics.Bitmap.createScaledBitmap(src, max(1,(src.width*scale).toInt()),
                max(1,(src.height*scale).toInt()), true)
            return try {
                val pixels = IntArray(small.width * small.height)
                small.getPixels(pixels,0,small.width,0,0,small.width,small.height)
                inspect(small.width,small.height,pixels)
            } finally { if (small !== src) small.recycle() }
        }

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
            var cast = 0
            val clipped = IntArray(36)
            for (y in 1 until h-1) for (x in 1 until w-1) {
                val i = y*w+x
                val g = gray[i]
                histogram[g]++
                val tile = y*6/h*6 + x*6/w
                if (g >= 251) clipped[tile]++
                if (g > 150 && abs((pixels[i] shr 16 and 255) - (pixels[i] and 255)) > 35) cast++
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
                if (quantile(.01) >= 248) add("可能过曝或空白，请重拍")
                else if (quantile(.95)-quantile(.01) < 60) add("对比度低")
                if (gradients > w && sharp*25 < gradients) add("可能模糊，建议对焦后重拍")
                if (cast > w*h/3) add("纸面偏色")
                if (clipped.count { it > w*h/40 } in 1..5 && quantile(.5) < 215)
                    add("局部可能反光，请调整角度重拍")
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
