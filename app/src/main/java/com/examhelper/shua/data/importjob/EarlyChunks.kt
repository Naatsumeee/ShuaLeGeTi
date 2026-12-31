package com.examhelper.shua.data.importjob

import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.parse.*
import com.examhelper.shua.data.storage.OcrCache
import com.examhelper.shua.data.llm.LlmException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.Serializable
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger

/** Only an explicit HTTP rate rejection permits a retry. Never replay a lost response. */
internal suspend fun guardedParse(
    wait: suspend (Long) -> Unit = { delay(it) },
    send: suspend () -> Answers
): Result<Answers> {
    var attempts = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        try {
            val items = send()
            return if (items.isEmpty()) Result.failure(EmptyModelResultException()) else Result.success(items)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if ((e as? LlmException)?.httpCode != 429 || attempts >= 2) return Result.failure(e)
            wait(if (attempts++ == 0) 1500L else 5000L)
        }
    }
}

internal typealias Answers = List<LlmQuestionParser.QuestionDto>

/** The channel carries a high-water mark, never page contents. Skipped notifications are harmless. */
internal class EarlyChunks(private val dir: File, private val profile: String, private val compact: Boolean = false, private val grouped: Boolean = false) {
    private val updates = Channel<Long>(Channel.CONFLATED)
    @Volatile var severe = false
        private set
    @Volatile private var waitingForGrid = false
    @Volatile var paused: String? = null
        private set
    @Volatile var completed = 0
        private set
    @Volatile var questions = 0
        private set
    val active = AtomicInteger()
    private val tails = sortedMapOf<Int,String>()
    @Synchronized fun delta(index:Int, value:String) {
        tails[index] = (tails[index].orEmpty() + value).takeLast(1200)
    }
    @Synchronized fun preview():String? = tails.entries.joinToString("\n\n") {
        "分段 ${it.key+1}\n" + it.value.takeLast(1200 / tails.size)
    }.takeLast(1200).ifBlank { null }

    @Volatile private var total: Int? = null

    fun status(limited: Boolean): String {
        val reason = when {
            severe -> " · 暂停提前解析，等待识别完成"
            waitingForGrid -> " · 等待完整答案表"
            limited -> " · 资源紧张，暂停派发"
            else -> paused?.let { " · $it" }.orEmpty()
        }
        return "AI 已完成 $completed${total?.let { "/$it" }.orEmpty()} 段 · 处理中 ${active.get()} 段 · 暂计 $questions 题$reason"
    }

    fun waitingStatus(): String = when {
        paused != null -> "OCR 已完成 · $paused"
        severe -> "OCR 已完成 · 正在保存已发出的分段"
        active.get() > 0 -> "OCR 已完成 · AI 正在处理 ${active.get()} 段"
        else -> "OCR 已完成 · 正在整理分段"
    }

    fun publish(bytes:Long, blocked:Boolean) {
        if (blocked) severe = true
        updates.trySend(bytes)
    }
    private var finalText: String? = null
    private var finalPlan: List<ChunkPlanner.Chunk>? = null
    fun close(text: String? = null, plan: List<ChunkPlanner.Chunk>? = null) {
        finalPlan = plan
        finalText = text
        updates.close()
    }

    @Serializable
    private data class Saved(val questions:Answers,val failed:Boolean,val offline:Boolean=false,
                             val reason:String?=null)

    fun unsafeLegacyInput(old: ChunkPlanner.Chunk, safe: String, hasParsedRows: Boolean): Boolean =
        old.text != safe && !entry(old.index, safe).exists() &&
            (hasParsedRows || entry(old.index, old.text).exists())

    private fun entry(index:Int, text:String):File {
        val key=OcrCache.fingerprint((profile+"\n"+text).toByteArray())
        return File(dir,"early-$index-$key.json")
    }
    fun read(index:Int,text:String):Result<Answers>? {
        val f=entry(index,text)
        if (!f.exists()) return null
        val saved=decode(f)
        if(saved?.offline==true) return Result.failure(EmptyModelResultException())
        if(saved==null || saved.failed) return Result.failure(IllegalStateException(saved?.reason ?: UNKNOWN))
        return Result.success(saved.questions)
    }

    companion object {
        const val UNKNOWN = "上次请求结果未知，可能已计费，请确认后补发"
        private fun decode(file: File) = runCatching {
            JsonCodec.json.decodeFromString(Saved.serializer(),file.readText())
        }.getOrNull()
        fun retryFailed(dir:File, selected:Set<Int>? = null) {
            dir.listFiles()?.filter { it.name.startsWith("early-") && it.extension=="json" }?.forEach { f ->
                val index = f.name.removePrefix("early-").substringBefore("-").toIntOrNull()
                if (selected != null && index !in selected) return@forEach
                val saved=decode(f)
                if (saved==null || saved.failed) f.delete()
            }
        }
    }

    /** A zero-length reservation left by process death is deliberately not retryable. */
    suspend fun request(index:Int, text:String, parse:suspend () -> Result<Answers>):Result<Answers> {
        read(index,text)?.let { return it }
        paused?.let { return Result.failure(IllegalStateException(it)) }
        currentCoroutineContext().ensureActive()
        val target = entry(index,text)
        if (!target.createNewFile()) return read(index,text) ?: Result.failure(IllegalStateException(UNKNOWN))
        active.incrementAndGet()
        try {
            val result = try { parse() } catch (e: Exception) { Result.failure(e) }
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            val status = (error as? LlmException)?.httpCode
            val offline = error is EmptyModelResultException
            val reason = when {
                error == null || offline -> null
                error is IncompleteModelResponseException -> "模型输出不完整，可能已计费，请确认后补发"
                status in listOf(401,402,403) || error.message.orEmpty().contains("Insufficient Balance",true) ->
                    "模型鉴权或余额异常，已暂停新请求"
                status == 429 -> "模型请求受限，已暂停新请求"
                status in listOf(400,404,422) -> "模型地址或参数异常，已暂停新请求"
                else -> UNKNOWN
            }
            if (reason != null && error !is IncompleteModelResponseException) paused = reason
            val saved=Saved(result.getOrNull().orEmpty(),error!=null,offline,reason)
            target.replaceTextAtomically(JsonCodec.json.encodeToString(Saved.serializer(),saved))
            return if (reason == null) result else Result.failure(IllegalStateException(reason))
        } finally {
            active.decrementAndGet()
            synchronized(this) { tails.remove(index) }
        }
    }

    suspend fun run(raw:File, size:Int, concurrency:Int,
                    limited:()->Boolean = { false },
                    finished:suspend ()->Unit = {},
                    parse:suspend (Int,String)->Result<Answers>) {
        val cursor = ChunkPlanner.Cursor(size, compact, grouped)
        var length = 0
        val warmFailed = java.util.concurrent.atomic.AtomicBoolean()
        RandomAccessFile(raw,"r").use { input ->
            scheduleChunks<ChunkPlanner.Chunk,Int>(concurrency,true,produce = { send ->
                var submitted = 0
                for (end in updates) {
                    if (severe || paused != null) break
                    if (limited()) continue
                    if (end <= input.filePointer) continue
                    // Each committed offset ends on a UTF-8 page boundary.
                    val bytes = ByteArray((end - input.filePointer).toInt())
                    input.readFully(bytes)
                    val delta = bytes.decodeToString()
                    // A valid grid is not an OCR failure. Wait for the final plan so a
                    // header split across pages cannot release unvalidated cells.
                    if (AnswerGrid.hasHeader(delta)) {
                        waitingForGrid = true
                        break
                    }
                    length += delta.length
                    if (length > 5_000_000) break
                    for (chunk in cursor.append(delta)) {
                        if (severe || paused != null) break
                        send(chunk)
                        submitted++
                    }
                }
                val final = finalText
                if (submitted > 0 && !waitingForGrid && !severe && paused == null && final != null &&
                    final.length <= 5_000_000 && !limited()) {
                    val plan = finalPlan ?: ChunkPlanner.importPlan(final, size, compact, grouped)
                    total = plan.size
                    for (chunk in plan.drop(submitted)) {
                        if (paused != null) break
                        send(chunk)
                    }
                }
            }, parse = { chunk ->
                if (severe || warmFailed.get() || limited() || paused != null) -1 else {
                    val result = request(chunk.index,chunk.text) { parse(chunk.index,chunk.text) }
                    if (chunk.index == 0 && result.isFailure && paused == null) {
                        warmFailed.set(true)
                        close()
                    }
                    result.getOrNull()?.size ?: -1
                }
            }, onResult = { count ->
                if (count >= 0) { completed++; questions += count }
                finished()
            })
        }
    }
}