package com.examhelper.shua

import com.examhelper.shua.data.parse.*
import com.examhelper.shua.data.importjob.EarlyChunks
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

    @Test fun saveReuseAndStopAtReview() = runBlocking {
        val queue=EarlyChunks(tmp.root,"model")
        val submitted=mutableListOf<String>()
        val worker=launch(start=CoroutineStart.UNDISPATCHED) {
            queue.run(120) {
                submitted+=it
                Result.success(listOf(LlmQuestionParser.QuestionDto(stem="已完成")))
            }
        }
        queue.append(pages.take(9).joinToString(""),false)
        yield()
        assertTrue(submitted.isNotEmpty())
        val before=submitted.size
        queue.append(pages.drop(9).joinToString(""),true)
        queue.close()
        worker.join()
        assertEquals(before,submitted.size)
        val resumed=EarlyChunks(tmp.root,"model")
        assertEquals("已完成",resumed.read(0,submitted.first())!!.getOrThrow().first().stem)
        assertNull(resumed.read(0,submitted.first()+"edited"))
        assertNull(EarlyChunks(tmp.root,"different").read(0,submitted.first()))
        resumed.consumed(0,submitted.first())
        assertNull(resumed.read(0,submitted.first()))
    }

    @Test fun failureDoesNotRepeatAutomatically() = runBlocking {
        val queue=EarlyChunks(tmp.root,"model")
        var count=0
        val worker=launch(start=CoroutineStart.UNDISPATCHED) {
            queue.run(120) {
                count++
                Result.failure(IllegalArgumentException("test"))
            }
        }
        val text=pages.joinToString("")
        queue.append(text,false)
        worker.join()
        assertEquals(1,count)
        val first=ChunkPlanner.stablePrefix(text,120).first()
        assertTrue(queue.read(0,first.text)!!.isFailure)
        EarlyChunks.retryFailed(tmp.root)
        assertNull(queue.read(0,first.text))
        queue.close()
    }
}
