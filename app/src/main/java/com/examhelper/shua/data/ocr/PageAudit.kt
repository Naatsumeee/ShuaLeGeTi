package com.examhelper.shua.data.ocr

import android.graphics.*
import com.examhelper.shua.data.diagnostics.*
import java.util.concurrent.ConcurrentHashMap

object PageRules {
    val marker = Regex("""(?m)^\[\[PG:(\d+)]]\r?$""")
    fun split(raw: String): Map<Int,String> {
        val marks = marker.findAll(raw).toList()
        if (marks.isEmpty() || marks.first().range.first != 0) return mapOf(1 to raw)
        return marks.mapIndexed { i,m ->
            m.groupValues[1].toInt() to raw.substring(m.range.last+1,
                marks.getOrNull(i+1)?.range?.first ?: raw.length).trim('\n','\r')
        }.toMap()
    }
    fun suspect(text:String, body:Boolean, poor:Boolean):String = when {
        body && text.count { it.isLetterOrDigit() } < 5 -> "!正文区域几乎未识别出文字"
        text.count { it == '\uFFFD' || it.category == CharCategory.PRIVATE_USE } > text.length / 20 -> "疑似乱码"
        poor -> "部分文字可信度低"
        else -> ""
    }
    fun structure(text:String):String {
        val ids = Regex("""(?m)^\s*(\d{1,4})[.、．]""").findAll(text).map { it.groupValues[1].toInt() }.toList()
        if (ids.zipWithNext().any { (a,b) -> b-a in 2..20 }) return "疑似题号跳跃"
        if (Regex("""A[.、．][^A-D]{1,80}C[.、．]""").containsMatchIn(text)) return "疑似选项缺失"
        return ""
    }
    fun trust(text:String, bodyChars:Int, image:Boolean, neighbor:Int) =
        text.length >= 20 && bodyChars >= 8 && !(image && text.length < maxOf(100,neighbor/4))
}

fun enhanced(src:Bitmap, hd:Boolean):Bitmap {
    val factor = minOf(if (hd) 1.4 else 1.0, kotlin.math.sqrt(6000000.0 / src.width / src.height))
    val out = Bitmap.createBitmap((src.width*factor).toInt().coerceAtLeast(1),
        (src.height*factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    if (!hd) {
        val m = ColorMatrix().apply { setSaturation(0f) }
        m.postConcat(ColorMatrix(floatArrayOf(1.35f,0f,0f,0f,-45f,0f,1.35f,0f,0f,-45f,0f,0f,1.35f,0f,-45f,0f,0f,0f,1f,0f)))
        paint.colorFilter = ColorMatrixColorFilter(m)
    }
    Canvas(out).drawBitmap(src,null,Rect(0,0,out.width,out.height),paint)
    return out
}

class PageAudit {
    val notes = ConcurrentHashMap<Int,String>()
    var mode = 0
    var enabled = false
    var throttle: () -> Boolean = { false }
    var save: (Int,String)->Unit = { _,_ -> }
    private val gate = kotlinx.coroutines.sync.Mutex()
    private fun printed(b:Bitmap):Boolean {
        var rows = 0
        for (y in 12..88) {
            var hits = 0
            for (x in 5..95) if (Color.green(b.getPixel(x*b.width/100,y*b.height/100)) < 165) hits++
            if (hits in 4..48) rows++
        }
        return rows >= 18
    }
    suspend fun page(n:Int,b:Bitmap,engine:OcrProvider,photo:Boolean,consume:(Bitmap,OcrPageResult)->String):String {
        if (!enabled) return consume(b,engine.recognize(b,photo))
        val limited = throttle()
        if (limited) gate.lock()
        try {
            if (limited) kotlinx.coroutines.delay(180)
            val start = android.os.SystemClock.elapsedRealtime()
            val first = engine.recognize(b,photo)
            val body = first.text.count { it.isLetterOrDigit() } < 5 && first.layout.figureBoxes.isEmpty() && printed(b)
            fun reason(r:OcrPageResult) = PageRules.suspect(r.text,body,r.poor)
            var note = reason(first)
            var result:String? = null
            if (note.isNotBlank() && !limited && !throttle()) {
                LocalDiagnostics.record(DiagnosticEvent.OCR_RETRY)
                val hd = first.poor && b.width.toLong()*b.height < 3500000
                val alt = if(body && !photo) Bitmap.createBitmap(b,0,0,b.width,b.height,Matrix().apply { postRotate(180f) },true) else enhanced(b,hd)
                try {
                    val retry = try { engine.recognize(alt,true) }
                        catch(e:kotlinx.coroutines.CancellationException){ throw e }
                        catch(_:Exception){ null }
                    if (retry != null && reason(retry).isEmpty() &&
                        retry.text.isNotBlank() && retry.text.length >= first.text.length*0.9 &&
                        (!body || retry.text.count { it.isLetterOrDigit() } >= 15) &&
                        PageRules.structure(retry.text).isEmpty()) {
                        result = consume(alt,retry)
                        note = "+已优化 · 原因：$note"
                    }
                } finally { alt.recycle() }
            }
            val text = result ?: consume(b,first)
            LocalDiagnostics.page(OcrSample(n,b.width,b.height,android.os.SystemClock.elapsedRealtime()-start,first.poor))
            notes[n] = note
            save(n,note+"|"+(android.os.SystemClock.elapsedRealtime()-start)+"ms · "+b.width+"×"+b.height)
            return text
        } finally { if (limited) gate.unlock() }
    }
}
