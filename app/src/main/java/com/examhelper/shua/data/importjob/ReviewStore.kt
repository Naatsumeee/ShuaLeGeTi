package com.examhelper.shua.data.importjob

import android.content.Context
import com.examhelper.shua.data.storage.*
import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.ocr.PageRules
import com.examhelper.shua.data.parse.*
import java.io.File
import com.examhelper.shua.data.ocr.ReviewRegion
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

class ReviewStore(val ctx:Context,val id:String) {
    val dir = AppStorage.reviewDir(ctx,id)
    val raw = AppStorage.importRawFile(ctx,id)
    val parsed = AppStorage.importParsedFile(ctx,id)
    val report = File(dir,"pages")
    val options = File(dir,"options")
    private val compactPlan = File(dir, "plan-v2")
    private val groupedPlan = File(dir, "plan-v3")
    val grouped get() = groupedPlan.exists()
    val compact get() = grouped || compactPlan.exists()

    companion object {
        fun readTier(dir: File): com.examhelper.shua.data.ocr.OcrTier {
            val file = File(dir, "ocr-tier")
            return com.examhelper.shua.data.ocr.OcrTier.parse(if (file.exists()) file.readText().trim() else null)
        }
    }
    private val tierFile = File(dir, "ocr-tier")
    val hasTier get() = tierFile.exists()
    val tier get() = readTier(dir)

    fun initializeOptions(value: Int, tier: com.examhelper.shua.data.ocr.OcrTier = com.examhelper.shua.data.ocr.OcrTier.PRECISE) {
        if (!options.exists() && !hasTier) tierFile.replaceTextAtomically(tier.name)
        if (!compactPlan.exists() && !options.exists()) groupedPlan.createNewFile()
        options.replaceTextAtomically(value.toString())
    }
    val original = File(dir,"chunks")
    val previous = File(dir,"previous")
    val profile = File(dir,"profile")
    val ready = File(dir,"approved")
    fun saveRegions(n:Int,regions:List<ReviewRegion>) {
        val file=File(dir,"regions$n")
        if(regions.isEmpty()) file.delete() else file.writeText(JsonCodec.json.encodeToString(regions))
    }
    fun regions(n:Int):List<ReviewRegion> = runCatching {
        JsonCodec.json.decodeFromString<List<ReviewRegion>>(File(dir,"regions$n").readText())
    }.getOrDefault(emptyList())
    fun finish() {
        if (previous.exists() && report.exists()) {
            val before=PageRules.split(File(dir,"previousRaw").readText())
            val notes=notes()
            val updated=pages().map { (n,t) ->
                val info=if(t!=before[n]) "已校对|"+t.length+" 字" else notes[n].orEmpty()
                "$n:$info"
            }
            report.writeText(updated.joinToString("\n"))
        }
        previous.delete()
        File(dir,"previousRaw").delete()
    }
    fun rollback():Boolean {
        val old=File(dir,"previousRaw")
        if(!previous.isFile || !old.isFile) return false
        previous.copyTo(parsed,true)
        old.copyTo(raw,true)
        original.delete()
        previous.delete()
        old.delete()
        return true
    }
    val mode get() = if(options.exists()) options.readText().toInt() % 10 else 0
    val reviewRequested get() = options.exists() && PageRules.reviewRequested(options.readText().toInt())
    val overlapAi get() = options.exists() && options.readText().toInt() in 20..21
    fun note(n:Int) = File(dir,"p$n")
    fun pages() = PageRules.split(raw.readText())
    fun notes() = if(report.exists()) report.readLines().associate {
        it.substringBefore(':').toInt() to it.substringAfter(':')
    } else emptyMap()
    fun assess(text:String):Boolean {
        val pages = PageRules.split(text)
        val lines = pages.map { (n,t) ->
            val record = note(n).takeIf { it.exists() }?.readText().orEmpty()
            val reason = record.substringBefore('|').ifBlank {
                if(mode==2 && t.isBlank()) "!未提取到文字" else PageRules.structure(t)
            }
            "$n:$reason|"+record.substringAfter('|',"PDF 文字层")
        }
        report.writeText(lines.joinToString("\n"))
        return reviewRequested
    }
    fun plan(text: String) = com.examhelper.shua.data.parse.AnswerGrid.safeChunks(text, originalPlan(text))
    fun originalPlan(text:String) = ChunkPlanner.importPlan(text, LlmQuestionParser.CHUNK_SIZE, compact, grouped)
    fun keys(text:String) = plan(text).map {
        OcrCache.fingerprint((it.section.orEmpty()+"\n"+it.text).toByteArray())
    }
    fun mapping(text:String):Map<Int,Int> {
        if (!original.exists() || !profile.exists()) return emptyMap()
        val old=raw.readText()
        val globals=Regex("""(?m)^.*(?:参考答案|答案汇总|答案表|第.{1,8}[章节篇]|(?:\d{1,4}[.、 ]?[A-E]+\s*){3,}).*$""")
        if(globals.findAll(old).map { it.value }.toList()!=globals.findAll(text).map { it.value }.toList())return emptyMap()
        val before=keys(old)
        val after=keys(text)
        val unique=after.withIndex().groupBy { it.value }.filterValues { it.size==1 }
        val completed=JsonCodec.readParsedLines(original).map { it.chunkIndex }.toSet()
        val counts=before.groupingBy { it }.eachCount()
        return before.mapIndexedNotNull { i,key ->
            val j=unique[key]?.single()?.index ?: return@mapIndexedNotNull null
            if(i in completed && counts[key]==1 && before.getOrNull(i-1)==after.getOrNull(j-1) &&
                before.getOrNull(i+1)==after.getOrNull(j+1)) i to j else null
        }.toMap()
    }
    fun prepare(text:String,map:Map<Int,Int>) {
        if(raw.readText()!=text) {
            require(text.length<=5000000 && text.isNotBlank())
            val reuse = if(map.isEmpty()) "" else JsonCodec.readParsedLines(original).mapNotNull { line ->
                map[line.chunkIndex]?.let { JsonCodec.encodeParsedLines(listOf(line.copy(chunkIndex=it))).trim() }
            }.joinToString("\n",postfix="\n")
            if(parsed.exists() && parsed.length()>1) {
                parsed.copyTo(previous,true)
                raw.copyTo(File(dir,"previousRaw"),true)
            }
            if(!previous.exists() && report.exists()) {
                val before=pages()
                val notes=notes()
                val updated=PageRules.split(text).map { (n,t) ->
                    val info=if(t!=before[n]) "已校对|"+t.length+" 字" else notes[n].orEmpty()
                    "$n:$info"
                }
                report.writeText(updated.joinToString("\n"))
            }
            val tmp = File(dir,"new")
            tmp.writeText(text)
            try {
                if(parsed.exists()) parsed.writeText(reuse)
                java.nio.file.Files.move(tmp.toPath(),raw.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch(e:Exception) {
                rollback()
                throw e
            }
        }
        dir.mkdirs()
        ready.writeText("ok")
    }
}

class DeviceBudget(ctx:Context) {
    private val am=ctx.getSystemService(android.app.ActivityManager::class.java)
    private val power=ctx.getSystemService(android.os.PowerManager::class.java)
    @Volatile var wasLimited=false
        private set
    private val pressure = OcrPressure()
    private var sampledAt = -1000L
    @Volatile var status = "正常"
        private set

    @Synchronized fun limited(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - sampledAt < 500L) return pressure.reason != null
        sampledAt = now
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val thermal = if (android.os.Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
        val previous = pressure.reason
        val limited = pressure.update(now, mem.availMem, mem.threshold, mem.lowMemory, thermal)
        if (com.examhelper.shua.BuildConfig.DEBUG && previous != pressure.reason) {
            android.util.Log.i("OcrPressure", "elapsedMs=$now from=${previous ?: "NORMAL"} to=${pressure.reason ?: "NORMAL"} " +
                "availableBytes=${mem.availMem} thresholdBytes=${mem.threshold} low=${mem.lowMemory} thermal=$thermal")
        }
        if (limited && previous == null) {
            wasLimited = true
            com.examhelper.shua.data.diagnostics.LocalDiagnostics.record(com.examhelper.shua.data.diagnostics.DiagnosticEvent.OCR_LIMITED)
        }
        status = when (pressure.reason) {
            OcrPressure.Reason.MEMORY -> "内存保护 · 限速"
            OcrPressure.Reason.THERMAL -> "温控保护 · 限速"
            null -> "正常"
        }
        return limited
    }

    // This is the ceiling. Transient pressure is applied per page, not frozen at startup.
    fun level():Int = if(am.isLowRamDevice || Runtime.getRuntime().availableProcessors()<6) 1 else 2
}
