package com.examhelper.shua

import com.examhelper.shua.data.importjob.*
import com.examhelper.shua.data.llm.LlmClient
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.model.*
import com.examhelper.shua.data.parse.*
import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class PipelineReplayTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun streamTimeoutDoesNotSplitOrReplay() = runBlocking {
        val attempts=java.util.concurrent.atomic.AtomicInteger()
        val mock=OkHttpClient.Builder().addInterceptor {
            attempts.incrementAndGet()
            throw SocketTimeoutException("lost after send")
        }.build()
        val parser=LlmQuestionParser(LlmClient(mock))
        val provider=LlmProvider(name="mock",baseUrl="https://example.invalid",apiKey="test",model="test")
        val raw=(1..500).joinToString("\n") { "$it. example" }
        repeat(2) {
            val q=EarlyChunks(tmp.root,"p")
            assertTrue(q.request(0,raw) {
                guardedParse { parser.parseChunkText(provider,raw) {} }
            }.isFailure)
        }
        assertEquals(1,attempts.get())
    }

    @Test fun actualScanReplayWithMockModel() = replayScan(false)
    @Test fun groupedScanReplayWithMockModel() = replayScan(true)

    private fun replayScan(grouped: Boolean) = runBlocking {
        val file = listOf(File("../.shots/app_raw13.txt"),File(".shots/app_raw13.txt")).firstOrNull { it.exists() }
        Assume.assumeNotNull(file)
        val text=file!!.readText()
        val pieces=text.split(Regex("(?m)(?=^\\[\\[PG:)")).filter { it.isNotEmpty() }
        val plan=ChunkPlanner.importPlan(text,LlmQuestionParser.CHUNK_SIZE,true,grouped)
        val calls=mutableListOf<Pair<Int,String>>()
        val disk=tmp.newFile()
        val queue=EarlyChunks(tmp.root,"scan",true,grouped)
        val ready=CompletableDeferred<Unit>()
        val consumer=launch {
            queue.run(disk,LlmQuestionParser.CHUNK_SIZE,3) { index,body ->
                calls+=index to body
                ready.complete(Unit)
                delay(5)
                Result.success(listOf(LlmQuestionParser.QuestionDto(stem="question $index")))
            }
        }
        for (page in pieces) {
            disk.appendText(page)
            queue.publish(disk.length(),false)
            yield()
        }
        withTimeout(2000) { ready.await() }
        queue.close(text)
        consumer.join()
        assertEquals(plan.map { it.index to it.text },calls.sortedBy { it.first })
        println("scan pages=${pieces.size} chunks=${plan.size} mock calls=${calls.size} characters=${calls.sumOf {it.second.length}} grouped=$grouped")
    }

    @Test fun compactPlanStartsBeforeTenThousandCharactersAndPreservesLegacyReceipts() {
        val pages = (1..16).map { n ->
            "[[PG:$n]]\n" + (1..4).joinToString("") { j ->
                "${(n-1)*4+j}. " + "题干".repeat(86) + "\nA.甲\nB.乙\n"
            }
        }
        val prefix = pages.take(10).joinToString("")
        val text = pages.joinToString("") + "第二章 练习\n65. 后续题\n参考答案\n1.A 2.B"
        val old = ChunkPlanner.importPlan(text,6000,false)
        assertEquals(ChunkPlanner.plan(text,6000), old)
        assertTrue(ChunkPlanner.Cursor(6000).append(prefix).isEmpty())
        val plan = ChunkPlanner.importPlan(text,6000,true)
        val first = ChunkPlanner.Cursor(6000,true).append(prefix).single()
        assertEquals(plan.first(),first)
        assertTrue(first.text.length < 7000)
        for (step in listOf(79, 731, 2000)) {
            val cursor = ChunkPlanner.Cursor(6000,true)
            val emitted = text.chunked(step).flatMap(cursor::append)
            assertEquals(plan.take(emitted.size),emitted)
        }
    }

    @Test fun endAnswersAfterOutOfOrderCompletion() {
        val options=listOf(QuestionOption("A","甲"),QuestionOption("B","乙"))
        val chapter="第一章 基础"
        val raw="$chapter\n1. 第一题\nA.甲 B.乙\n[[PG:2]]\n2. 第二题\nA.甲 B.乙\n参考答案\n1.B 2.A"
        val lines=listOf(2,1).map { ParsedLine(it-1,0,chapter,number=it,stem="第${it}题",options=options,page=it) }
        val bound=LlmQuestionParser.finalizeLines(lines,raw)
        assertEquals(listOf(1,2),bound.map { it.page })
        assertEquals(listOf("B","A"),bound.map { it.answer })
    }
}