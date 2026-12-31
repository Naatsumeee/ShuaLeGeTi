package com.examhelper.shua.data.ocr

import android.graphics.*
import com.examhelper.shua.data.diagnostics.*
import java.util.concurrent.ConcurrentHashMap

object PageRules {
    // Tens digit: 0 automatic, 1 inspect before parsing, 2 overlap with AI.
    fun reviewRequested(optionCode: Int) = optionCode in 10..12

    // Keep the on-disk prefix readable by earlier versions. Details after | are diagnostic only.
    private const val KEY_WARNING = "!请核对数字、符号或否定词"
    private fun flags(note: String) = note.substringBefore('|').splitToSequence(" · ").filter { it.startsWith('!') }
    fun requiresReview(note: String) = flags(note).any()
    fun pauseDispatch(note: String) = flags(note).any { !it.startsWith(KEY_WARNING) }

    // Compare whole lines in the same physical row. Repeated text elsewhere on the page
    // is not evidence, nor is a match that drops a decimal point, operator or answer letter.
    internal fun corroborated(block: OcrBlock, lines: List<OcrBlock>): Boolean {
        val rect = block.box ?: return false
        if (!block.disputed || rect.height <= 0 || rect.width <= 0) return false
        fun normalize(s: String) = FormulaGuard.units(s).filterNot(Char::isWhitespace).map {
            if (it in '！'..'～') it - 0xfee0 else it
        }.joinToString("")
        val original = normalize(block.text)
        if (original.length < 4) return false
        val sameRow = lines.filter { line ->
            // A repaired line may be verified, but never by itself or another disputed read.
            if (line === block || line.disputed || line.restored) return@filter false
            val box = line.box ?: return@filter false
            kotlin.math.abs(box.centerY - rect.centerY) <= minOf(rect.height, box.height) / 2 &&
                box.centerX in rect.left..rect.right && box.height in rect.height / 2..rect.height * 2
        }.sortedBy { it.box!!.left }
        if (sameRow.isEmpty()) return false
        val margin = rect.height
        if (kotlin.math.abs(sameRow.first().box!!.left - rect.left) > margin ||
            kotlin.math.abs(sameRow.last().box!!.right - rect.right) > margin) return false
        val other = normalize(sameRow.joinToString("") { it.text })
        if (original == other) return true
        // Chinese prose punctuation can vary between engines. Keep every number,
        // answer letter, decimal point, sign, unit and negation in the comparison.
        fun prose(s: String) = s.replace(Regex("""(?<=[一-龥])[,，。；;:：](?=[一-龥])"""), "")
        return prose(original) == prose(other)
    }

    private fun unresolved(b: OcrBlock) = !b.restored && (b.critical || b.disputed && !b.weakAlternative)

    // A small document imprint with a file identifier may itself have OCR
    // mistakes. Keep it visible, but do not present it as a question conflict.
    private val imprintPattern = Regex("""^([^0-9?？=℃]{4,})[）)]\s*/\s*[a-zA-Z][a-zA-Z0-9_.-]{2,}$""")
    // Running header: document label / file identifier / page number.
    private val pageLabel = Regex("""^[一-鿿]{2,12}\s*/\s*[A-Za-z][\w.-]{2,}\s*/\s*\d{1,4}$""")
    private val questionPrefix = Regex("""^\s*(?:[A-Ha-h][.．、:：]|[一二三四五六七八九十]+、)""")
    private fun imprint(block: OcrBlock, height: Int): Boolean {
        val box = block.box ?: return false
        if (height <= 0 || box.height !in 1..(height / 40)) return false
        val text = block.text.trim()
        if ("答案" in text || questionPrefix.containsMatchIn(text)) return false
        if (box.bottom <= height * .12f && pageLabel.matches(text)) return true
        return box.top >= height * .94f &&
            ('（' in text || '(' in text) && imprintPattern.matches(text)
    }

    // Even two identical crops can drop a verb in a prohibition. Flag a
    // dangling preposition before an object, never guess the missing verb.
    private val brokenProhibition = Regex("""(?:不能|不得|禁止|不可)\s*于\s*(?:该|此|本品|患者|儿童|孕妇|病人)""")

    // A row of options or several crops of a single formula must not become multiple failures.
    // Keep separate columns independent; legacy blocks without coordinates count individually.
    fun conflict(blocks: List<OcrBlock>, layout: PageLayout = PageLayout.NONE, pageHeight: Int = 0): String {
        fun incomplete(block: OcrBlock) = LineReview.incompleteVariable(block.text) ||
            ('于' in block.text && brokenProhibition.containsMatchIn(block.text))
        if (blocks.none { it.disputed || it.critical || incomplete(it) }) return ""
        val rows = blocks.filter { it.box != null }.groupBy { LayoutAnalyzer.columnOf(it.box!!,layout) }
            .values.flatMap { MlKitOcrEngine.visualRows(it) } +
            blocks.filter { it.box == null }.map { listOf(it) }
        val disputed = rows.count { row -> row.any { it.disputed || it.critical } }
        val strong = rows.count { row -> row.any(::unresolved) }
        val keys = rows.count { row -> row.any {
            incomplete(it) || (it.critical && !it.restored && !it.notationOnly && !imprint(it, pageHeight))
        } }
        val restoredKeys = rows.count { row -> row.any { it.critical && it.restored } }
        // Grouping several clean option boxes must not lower the original evidence threshold.
        val widespread = strong >= 3 && strong * 5 >= rows.size &&
            blocks.count(::unresolved) * 5 >= blocks.size
        return when {
            widespread -> "!多行识别不一致，$strong/${rows.size} 行仍有分歧，请对照原图"
            keys > 0 -> "$KEY_WARNING，$keys 行需重点核对"
            strong > 0 -> "有 $disputed 行疑似漏字或误识别，请核对"
            restoredKeys > 0 -> "已修正的 $restoredKeys 行关键内容仍可对照原图"
            blocks.all { !it.disputed || it.restored } -> ""
            disputed > 0 -> "有 $disputed 行复读可信度较低，已保留原文"
            else -> ""
        }
    }

    fun needsVerification(blocks: List<OcrBlock>, layout: PageLayout = PageLayout.NONE): Boolean =
        blocks.any { it.critical } ||
            blocks.count(::unresolved) >= 3 && pauseDispatch(conflict(blocks, layout))

    // The independent verifier cannot clear short or unlocated lines. Keep their
    // warnings, but avoid loading another full-page recognizer solely for these.
    internal fun shouldVerify(tier: OcrTier, page: OcrPageResult): Boolean {
        if (tier == OcrTier.FAST) return false
        if (tier == OcrTier.BALANCED && page.blocks.none {
                it.disputed && it.box != null && it.box.height > 0 && it.box.width > 0 &&
                    it.text.count { c -> !c.isWhitespace() } >= 4
            }) return false
        return tier.verify(needsVerification(page.blocks, page.layout))
    }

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
    private val question = Regex("""(?m)^[ \t]*(\d{1,4})[.、．)）]""")
    private val option = Regex("""(?:^|\s)([A-F])[ \t]*(?:[.、．)）:：]|(?=\d))""")
    private val answer = Regex("""(?:参考)?答案\s*[:：]?\s*([A-F]+)""")

    fun structure(text:String):String {
        if (com.examhelper.shua.data.parse.AnswerGrid.damaged(text))
            return "!答案表题号与答案未能对齐，请核对原图"
        // A valid answer row contains letters followed by the next question number.
        // Do not treat it as a sequence of options belonging to the last question.
        val body = com.examhelper.shua.data.parse.AnswerGrid.normalize(text, omitTables = true)
        val starts = question.findAll(body).toList()
        val parts = if (starts.isEmpty()) listOf(body) else starts.mapIndexed { i,m ->
            body.substring(m.range.first,starts.getOrNull(i+1)?.range?.first ?: body.length)
        }
        var short = 0
        for (part in parts) {
            val key = answer.find(part)
            val labels = option.findAll(part.substring(0,key?.range?.first ?: part.length))
                .map { it.groupValues[1].single() }.toList()
            if (key!=null && option.containsMatchIn(part.substring(key.range.last+1)) && labels.size>=2)
                return "答案后出现孤立选项，请检查分栏"
            if (labels.size<2) continue
            if (labels.first()!='A') return "选项未从 A 开始，请核对"
            if (labels.zipWithNext().any { (a,b) -> b != a+1 }) return "选项缺失或顺序异常"
            if (key!=null && key.groupValues[1].any { it !in labels }) return "参考答案对应的选项缺失"
            if (labels==listOf('A','B','C')) short++
        }
        if (short>=3) return "多题仅识别到 A–C，请核对末项"
        val ids = starts.map { it.groupValues[1].toInt() }
        if (ids.zipWithNext().any { (a,b) -> b-a in 2..20 }) return "疑似题号跳跃"
        return ""
    }

    fun compareLayer(layer:String,visible:String):String {
        fun keys(s:String) = answer.findAll(s).map { it.groupValues[1] }.toList()
        if (visible.isBlank() || visible.length * 2 < layer.length) return "!原图识别内容明显少于文字层，请核对"
        if (layer.length * 3 < visible.length && visible.length>=80) return "+文字层残缺，已从原图补全"
        val a = keys(layer)
        val b = keys(visible)
        if (a != b && (a.isNotEmpty() || b.isNotEmpty())) {
            return if (a.size==b.size && a.indices.count { a[it]!=b[it] } >= 2)
                "+文字层答案冲突，已改用原图 OCR"
            else "文字层与原图答案不一致，请核对"
        }
        fun numbers(s:String)=Regex("""\d+""").findAll(s).map { it.value }.toList()
        if (numbers(layer)!=numbers(visible)) return "文字层与原图数字不一致，请核对"
        fun words(s:String)=s.filter { it.isLetterOrDigit() }
        return if(words(layer)!=words(visible)) "文字层与原图文字有差异，请核对" else ""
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
    val verifyLayers = ConcurrentHashMap<Int,String>()
    val notes = ConcurrentHashMap<Int,String>()
    var mode = 0
    var enabled = false
    var throttle: () -> Boolean = { false }
    var saveRegions: (Int,List<ReviewRegion>)->Unit = { _,_ -> }
    var save: (Int,String)->Unit = { _,_ -> }
    private val verifierGate = kotlinx.coroutines.sync.Mutex()
    private suspend fun independentLines(bitmap: Bitmap): List<OcrBlock> {
        verifierGate.lock()
        try {
            if (throttle()) return emptyList()
            val verifier = MlKitOcrEngine()
            return try { verifier.linesForReview(bitmap) } finally { verifier.close() }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return emptyList() // Fail closed: retain all warnings if the verifier is unavailable.
        } finally { verifierGate.unlock() }
    }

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
    suspend fun page(n:Int,b:Bitmap,engine:OcrProvider,photo:Boolean,
                     render:(suspend (Box,Float)->Bitmap)?=null,consume:(Bitmap,OcrPageResult)->String):String {
        if (!enabled) return consume(b,engine.recognize(b,photo))
        val limited = throttle()
        if (limited) gate.lock()
        try {
            if (limited) kotlinx.coroutines.delay(180)
            val start = android.os.SystemClock.elapsedRealtime()
            val tier = (engine as? RapidOcrEngine)?.tier ?: OcrTier.PRECISE
            val quality = if (photo && !limited && engine is RapidOcrEngine) PhotoQuality.preview(b) else null
            val first = engine.recognize(b,photo)
            val firstEnd = android.os.SystemClock.elapsedRealtime()
            val body = first.text.count { it.isLetterOrDigit() } < 5 && first.layout.figureBoxes.isEmpty() && printed(b)
            fun reason(r:OcrPageResult) = PageRules.suspect(r.text,body,r.poor)
            var note = reason(first)
            var result:String? = null
            var selected = first
            val uneven = quality != null && (quality.warning.isNotEmpty() || quality.degrees != 0f)
            if ((note.isNotBlank() || uneven && first.blocks.any { it.suspect }) &&
                tier.retry(body || note.startsWith("!") || uneven && first.poor && tier == OcrTier.BALANCED) && !limited && !throttle()) {
                LocalDiagnostics.record(DiagnosticEvent.OCR_RETRY)
                val hd = first.poor && b.width.toLong()*b.height < 3500000
                val adjust = uneven && b.width.toLong()*b.height <= 3500000
                var degrees = if (adjust) quality?.degrees ?: 0f else 0f
                val alt = when {
                    adjust -> {
                        val copy = Bitmap.createBitmap(b.width,b.height,Bitmap.Config.ARGB_8888)
                        val scanner = com.benjaminwan.ocrlibrary.DocumentScanner
                        val ok = try {
                            scanner.processPage(b,copy,null,scanner.MODE_COLOR_WHITEBOARD,0,degrees)
                        } catch (_: RuntimeException) { false }
                        if (ok) copy else {
                            degrees = 0f
                            copy.recycle()
                            enhanced(b,hd)
                        }
                    }
                    body && !photo -> Bitmap.createBitmap(b,0,0,b.width,b.height,Matrix().apply { postRotate(180f) },true)
                    else -> enhanced(b,hd)
                }
                try {
                    val retry = try { engine.recognize(alt,true) }
                        catch(e:kotlinx.coroutines.CancellationException){ throw e }
                        catch(_:Exception){ null }
                    val changedKey = retry != null && !body && LocalLineRepair.critical(first.text,retry.text)
                    if (changedKey) note = listOf(note, "复读的关键内容有差异，已保留初次识别，请核对")
                        .filter(String::isNotBlank).joinToString(" · ")
                    if (retry != null && reason(retry).isEmpty() &&
                        retry.text.isNotBlank() && retry.text.length >= first.text.length*0.9 &&
                        (!body || retry.text.count { it.isLetterOrDigit() } >= 15) &&
                        !changedKey &&
                        PageRules.structure(retry.text).isEmpty()) {
                        selected = if (photo) PhotoQuality.restore(retry,b.width,b.height,degrees) else retry
                        result = consume(if (photo) b else alt,selected)
                        note = "+已优化 · 原因：" + note.ifBlank { "照片质量" }
                    }
                } finally { alt.recycle() }
            }
            val retryEnd = android.os.SystemClock.elapsedRealtime()
            if (result==null && !limited && engine is RapidOcrEngine && !throttle()) {
                selected = LocalLineRepair.repair(first,engine,b,render)
            }
            val localEnd = android.os.SystemClock.elapsedRealtime()
            var verified = 0
            if (!photo && !limited && result == null && engine is RapidOcrEngine &&
                PageRules.shouldVerify(tier, selected) && !throttle()) {
                val lines = independentLines(b)
                if (lines.isNotEmpty()) {
                    selected = selected.copy(blocks = selected.blocks.map { block ->
                        if (PageRules.corroborated(block, lines)) {
                            verified++
                            block.copy(disputed = false, critical = false, suspect = false)
                        } else block
                    })
                }
            }
            val verifyEnd = android.os.SystemClock.elapsedRealtime()
            val formulas = FormulaGuard.uncertain(selected)
            val formulaNote = if (formulas.isEmpty()) "" else "公式或上下标待核对，请查看原图"
            val text = result ?: consume(b,selected)
            val layer = verifyLayers.remove(n)
            val comparison = layer?.let { PageRules.compareLayer(it,selected.text) }.orEmpty()
            val order = selected.layout
            val repair = if(order.repairedOptions) "+已恢复同行选项顺序" else ""
            val restored = selected.blocks.count { it.restored }
            val correction = if(restored>0) "+已复核修正 $restored 行" else ""
            val conflict = PageRules.conflict(selected.blocks, selected.layout, selected.pageHeight)
            val fastSuspects = if (tier == OcrTier.FAST) selected.blocks.count { it.suspect } else 0
            val fastNote = if (fastSuspects > 0) "快速档有 $fastSuspects 行疑似漏字或误识，请核对原图及数字、单位、否定词" else ""
            val checked = if (verified > 0) "+双引擎核对一致 $verified 行" else ""
            val findings = listOf(note,quality?.warning.orEmpty(),formulaNote,PageRules.structure(selected.text),comparison,repair,conflict,fastNote,correction,checked).filter { it.isNotBlank() }
            val warnings = findings.filterNot { it.startsWith('+') }.sortedByDescending { it.startsWith('!') }
            note = (warnings + findings.filter { it.startsWith('+') }).joinToString(" · ")
            val source = if(engine is RapidOcrEngine) "RapidOCR · ${tier.label}" else "ML Kit"
            val columns = when(order.columnCount) { 1 -> "单栏"; 3 -> "三栏"; else -> "双栏" }
            val detail = listOfNotNull(source,columns,if(layer!=null) "已核对文字层" else null).joinToString(" · ")
            LocalDiagnostics.page(OcrSample(n,b.width,b.height,android.os.SystemClock.elapsedRealtime()-start,first.poor))
            notes[n] = note
            val seconds = (android.os.SystemClock.elapsedRealtime()-start)/1000.0
            val rotated = result!=null && body && !photo
            fun region(box: Box) = ReviewRegion.from(box,selected.pageWidth,selected.pageHeight,rotated)
            val targets = selected.blocks.filter { block ->
                block.suspect || block.box?.let { b -> formulas.any { FormulaGuard.overlaps(b, it) } } == true
            }.mapNotNull { block -> block.box?.let(::region)?.copy(line = block.text) }
            saveRegions(n, (targets + formulas.mapNotNull(::region)).distinct().take(60))
            if (com.examhelper.shua.BuildConfig.DEBUG) {
                android.util.Log.i("OcrAuditTiming",
                    "OcrAuditTiming: page=$n tier=$tier first=${firstEnd-start}ms retry=${retryEnd-firstEnd}ms " +
                        "local=${localEnd-retryEnd}ms verify=${verifyEnd-localEnd}ms total=${android.os.SystemClock.elapsedRealtime()-start}ms")
                android.util.Log.i("OcrRisk", "page=$n tier=$tier limited=$limited blocks=${selected.blocks.size} " +
                    "disputed=${selected.blocks.count { it.disputed }} critical=${selected.blocks.count { it.critical }} " +
                    "keysUnrestored="+selected.blocks.count { it.critical && !it.restored }+" " +
                    "restored=$restored verified=$verified severe=${PageRules.pauseDispatch(note)} review=${PageRules.requiresReview(note)} " +
                    "clippedNumber=${selected.blocks.count { it.clippedNumber }} weakAlt=${selected.blocks.count { it.weakAlternative }}")
            }
            save(n,note+"|"+detail+" · "+String.format(java.util.Locale.ROOT,"%.2f 秒",seconds))
            return text
        } finally { if (limited) gate.unlock() }
    }
}
