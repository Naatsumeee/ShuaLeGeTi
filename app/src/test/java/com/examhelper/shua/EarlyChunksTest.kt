package com.examhelper.shua

import com.examhelper.shua.data.parse.*
import com.examhelper.shua.data.importjob.*
import com.examhelper.shua.data.ocr.PageRules
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class EarlyChunksTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pages = (1..22).map { p ->
        "[[PG:$p]]\n" + (if (p==9 || p==19) "第"+p+"章 案例\n" else "") +
            (1..4).joinToString("\n") { "$it. 问题$p\nA. 甲\nB. 乙\nC. 丙\nD. 丁" }+"\n"
    }
    @Test fun stableWindowsSurviveNewChaptersAndFinalAnswers() {
        val full=ChunkPlanner.plan(pages.joinToString("")+"参考答案\n1. A 2. B",120)
        for(i in pages.indices) {
            val stable=ChunkPlanner.stablePrefix(pages.take(i+1).joinToString(""),120)
            if(i>10) assertTrue(stable.isNotEmpty())
            assertEquals(full.take(stable.size),stable)
        }
        assertTrue(ChunkPlanner.stablePrefix("1. "+"题".repeat(600),120).isEmpty())
    }

    private fun success(text:String) = Result.success(listOf(LlmQuestionParser.QuestionDto(stem=text)))

    @Test fun incrementalSectionsAndArbitraryPageCuts() {
        val text = "第一章 临床\nA3/A4型题\n（1～3题共用题干）\n"+pages.joinToString("")+
            "B1型题\n（1～3题共用备选答案）\nA.甲\nB.乙\n参考答案\n1.A 2.B"
        val full = ChunkPlanner.plan(text,120)
        for (step in listOf(1,17,64,439,1024)) {
            val cursor = ChunkPlanner.Cursor(120)
            val emitted = text.chunked(step).flatMap { cursor.append(it) }
            assertTrue(emitted.size > 2)
            assertEquals(full.take(emitted.size), emitted)
        }
    }

    @Test fun slowWarmupBacklogReordersAndRestoresWithoutReplay() = runBlocking {
        val raw = tmp.newFile()
        val queue = EarlyChunks(tmp.root,"model")
        val first = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val calls = mutableListOf<Int>()
        val returns = mutableListOf<Int>()
        var peak = 0
        val worker = launch {
            queue.run(raw,120,3) { i, input ->
                calls += i
                peak = maxOf(peak,queue.active.get())
                if (i==0) { first.complete(Unit); proceed.await() }
                if (i==1) delay(35) else delay(1)
                returns += i
                success(input)
            }
        }
        for ((i,p) in pages.withIndex()) {
            raw.appendText(p)
            queue.publish(raw.length(),false)
            if (i==7) withTimeout(3000) { first.await() }
        }
        assertEquals(listOf(0),calls)
        queue.close(raw.readText())
        proceed.complete(Unit)
        worker.join()
        val plan = ChunkPlanner.plan(raw.readText(),120)
        assertEquals(plan.indices.toList(),calls.sorted())
        assertEquals(3,peak)
        assertTrue(returns.indexOf(2)<returns.indexOf(1))
        val restored = EarlyChunks(tmp.root,"model")
        for (part in plan) {
            val saved = restored.request(part.index,part.text) { error("replayed") }
            assertEquals(part.text, saved.getOrThrow().single().stem)
        }
        assertNull(restored.read(0,plan.first().text+"edited"))
        assertNull(EarlyChunks(tmp.root,"different").read(0,plan.first().text))
    }

    @Test fun interruptionAndExplicitRetry() = runBlocking {
        val q=EarlyChunks(tmp.root,"model")
        val entered=CompletableDeferred<Unit>()
        val task=launch { q.request(0,"a") { entered.complete(Unit); awaitCancellation() } }
        entered.await()
        task.cancelAndJoin()
        val resumed=EarlyChunks(tmp.root,"model")
        assertTrue(resumed.request(0,"a"){ error("duplicate") }.isFailure)
        resumed.request(1,"b") { success("keep") }
        EarlyChunks.retryFailed(tmp.root)
        assertNull(resumed.read(0,"a"))
        assertEquals("keep",resumed.read(1,"b")!!.getOrThrow().single().stem)
    }

    @Test fun onlyRateRejectionRetries() = runBlocking {
        var count=0
        val lost=guardedParse({error("wait")}) { count++;throw java.net.SocketTimeoutException() }
        assertTrue(lost.isFailure)
        assertEquals(1,count)
        val waits=mutableListOf<Long>()
        guardedParse({waits+=it}) { throw com.examhelper.shua.data.llm.LlmException("limited",httpCode=429) }
        assertEquals(listOf(1500L,5000L),waits)
        val q=EarlyChunks(tmp.root,"account")
        q.request(0,"x") { Result.failure(com.examhelper.shua.data.llm.LlmException("denied",httpCode=401)) }
        assertTrue(q.request(1,"y") {error("should pause")}.isFailure)
    }

    @Test fun durablePageAndRiskGate() {
        val raw=tmp.newFile()
        val mark=tmp.newFile()
        val cp=ImportCheckpoint(raw,mark)
        cp.commit(3,"[[PG:3]]\n甲\n")
        raw.appendText("[[PG:4]]\n截断")
        assertEquals(4 to "[[PG:3]]\n甲\n",cp.restore(3))
        assertEquals("[[PG:3]]\n甲\n",raw.readText())
        val risk="!请核对数字、符号或否定词，1 行识别存疑"
        assertFalse(PageRules.pauseDispatch(risk))
        assertTrue(PageRules.pauseDispatch("$risk · !正文区域几乎未识别出文字"))
    }

    @Test fun brokenGridWaitsForSafePlanAndPreservesReceipts() = runBlocking {
        val text = pages.take(3).joinToString("") + "参考答案\nA\nB\n15\n16\n题号 答案\n2 D\n3 A\n"
        val raw = tmp.newFile().apply { writeText(text) }
        val queue = EarlyChunks(tmp.root, "model")
        val old = ChunkPlanner.importPlan(text, 10000, true).single()
        val safe = AnswerGrid.safeChunks(text, listOf(old)).single()
        assertFalse("2 D" in safe.text)
        val requests = mutableListOf<String>()
        queue.publish(raw.length(), false)
        queue.close(text)
        queue.run(raw, 120, 2) { _, input -> requests += input; success(input) }
        assertTrue(requests.isEmpty())
        assertFalse(queue.severe)
        assertFalse(queue.unsafeLegacyInput(old, safe.text, false))
        assertTrue(queue.unsafeLegacyInput(old, safe.text, true))
        repeat(2) {
            queue.request(0, safe.text) { requests += safe.text; success(safe.text) }
        }
        assertEquals(listOf(safe.text), requests)
        assertFalse(queue.unsafeLegacyInput(old, safe.text, true))
        val previous = EarlyChunks(tmp.root, "previous")
        previous.request(0, text) { success(text) }
        assertTrue(previous.unsafeLegacyInput(old, safe.text, false))
        assertFalse(previous.unsafeLegacyInput(old, text, true))
    }

    @Test fun pressureResumesButSeriousAuditStopsNewCalls() = runBlocking {
        val raw=tmp.newFile().apply {writeText(pages.joinToString(""))}
        val queue=EarlyChunks(tmp.root,"model")
        var limited=true
        val calls=mutableListOf<Int>()
        val reader=launch(start=CoroutineStart.UNDISPATCHED) {
            queue.run(raw,120,2,{limited}) { index,input ->
                calls+=index
                queue.publish(raw.length(),true)
                success(input)
            }
        }
        queue.publish(raw.length(),false)
        yield()
        assertTrue(calls.isEmpty())
        limited=false
        queue.publish(raw.length(),false)
        withTimeout(3000) { reader.join() }
        assertEquals(listOf(0),calls)
    }
}