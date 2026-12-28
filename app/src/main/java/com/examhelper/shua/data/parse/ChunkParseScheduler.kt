package com.examhelper.shua.data.parse

import com.examhelper.shua.data.model.ParsedLine
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

data class ChunkWorkResult(
    val index: Int,
    val lines: List<ParsedLine>?,
    val error: String? = null
)

/** One warm-up, rendezvous dispatch and a single result consumer for both import paths. */
internal suspend fun <T,R> scheduleChunks(
    concurrency: Int,
    warmupRequired: Boolean,
    produce: suspend (suspend (T) -> Unit) -> Unit,
    parse: suspend (T) -> R,
    onResult: suspend (R) -> Unit
) = coroutineScope {
    val work = Channel<T>()
    val results = Channel<R>(concurrency.coerceAtLeast(1))
    val owner = this
    val writer = launch {
        try { for (result in results) onResult(result) }
        catch (e: CancellationException) { owner.cancel(e); throw e }
    }
    val workers = List(concurrency.coerceIn(1,8)) {
        launch {
            try { for (item in work) results.send(parse(item)) }
            catch (e: CancellationException) { owner.cancel(e); throw e }
        }
    }
    var warm = warmupRequired
    try {
        produce { item ->
            currentCoroutineContext().ensureActive()
            if (warm) {
                warm = false
                onResult(parse(item))
            } else work.send(item)
        }
        work.close()
        workers.joinAll()
        results.close()
        writer.join()
    } finally {
        work.cancel()
        results.cancel()
    }
}

suspend fun runChunkScheduler(
    indices: List<Int>,
    concurrency: Int,
    warmupRequired: Boolean,
    parse: suspend (Int) -> ChunkWorkResult,
    onResult: suspend (ChunkWorkResult) -> Unit
) = scheduleChunks(concurrency, warmupRequired, { send -> indices.forEach { send(it) } }, parse, onResult)