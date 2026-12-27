package com.examhelper.shua.data.importjob

import com.examhelper.shua.data.model.JsonCodec
import com.examhelper.shua.data.parse.ChunkPlanner
import com.examhelper.shua.data.parse.LlmQuestionParser
import com.examhelper.shua.data.storage.OcrCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Single-consumer warmup. The ordinary scheduler remains the only writer of parsed JSONL. */
internal class EarlyChunks(private val dir: File, private val profile: String) {
    // Pending pages are optional: when AI falls behind, let the normal scheduler take over.
    private val updates = Channel<String>(capacity=12)
    private var length = 0
    @Volatile var completed = 0
        private set
    @Volatile private var stopped = false

    fun append(delta:String, blocked:Boolean) {
        length += delta.length
        if (blocked || length>5_000_000) stopped=true
        if (!stopped && updates.trySend(delta).isFailure) stopped=true
    }

    fun close() {
        stopped = true
        updates.close()
    }

    @Serializable
    private data class Saved(val questions:List<LlmQuestionParser.QuestionDto>,val failed:Boolean,val offline:Boolean=false)

    private fun entry(index:Int, text:String):File {
        val key=OcrCache.fingerprint((profile+"\n"+text).toByteArray())
        return File(dir,"early-$index-$key.json")
    }

    fun read(index:Int,text:String):Result<List<LlmQuestionParser.QuestionDto>>? {
        val f=entry(index,text)
        if (!f.exists()) return null
        val saved=runCatching { JsonCodec.json.decodeFromString(Saved.serializer(),f.readText()) }.getOrNull()
        if(saved?.offline==true) return Result.failure(EmptyModelResultException())
        if(saved==null || saved.failed) return Result.failure(IllegalStateException("提前解析未完成，请手动补齐失败段"))
        return Result.success(saved.questions)
    }

    companion object {
        // Only the explicit retry button clears interrupted or failed requests.
        fun retryFailed(dir:File) {
            dir.listFiles()?.filter { it.name.startsWith("early-") && it.extension=="json" }?.forEach { f ->
                val saved=runCatching { JsonCodec.json.decodeFromString(Saved.serializer(),f.readText()) }.getOrNull()
                if (saved==null || saved.failed) f.delete()
            }
        }
    }

    fun consumed(index:Int,text:String) { entry(index,text).delete() }

    suspend fun run(size:Int, parse:suspend (String)->Result<List<LlmQuestionParser.QuestionDto>>) {
        val prefix=StringBuilder()
        var threshold=size
        for(delta in updates) {
            if(stopped) break
            prefix.append(delta)
            if(prefix.length<threshold) continue
            threshold=prefix.length+size/2
            for(chunk in ChunkPlanner.stablePrefix(prefix.toString(),size).drop(completed)) {
                if(stopped) return
                val target=entry(chunk.index,chunk.text)
                if(!target.exists()) {
                    // Reserve before sending. A crash or cancellation must not silently repeat a paid request.
                    if(!target.createNewFile()) return
                    val result=parse(chunk.text)
                    val error=result.exceptionOrNull()
                    if(error is CancellationException) throw error
                    val saved=Saved(result.getOrNull().orEmpty(),error!=null,
                        error is EmptyModelResultException || error is com.examhelper.shua.data.parse.IncompleteModelResponseException)
                    val tmp=File(dir,"early.tmp")
                    tmp.writeText(JsonCodec.json.encodeToString(Saved.serializer(),saved))
                    Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING)
                    if(error!=null) return
                } else if(read(chunk.index,chunk.text)?.isSuccess!=true) return
                completed++
            }
        }
    }
}
