package com.examhelper.shua

import com.examhelper.shua.data.importjob.OcrPressure
import com.examhelper.shua.data.ingest.OcrPageQueue
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class OcrBudgetTest {
    @Test fun pressureNeedsCooldownAndSustainedHeadroom() {
        val budget = OcrPressure()
        val mb = 1024L * 1024
        fun update(ms: Long, free: Int = 1500, thermal: Int = 0, low: Boolean = false) =
            budget.update(ms, free * mb, 300 * mb, low, thermal)

        assertFalse(update(0))
        assertTrue(update(10, 599))
        assertEquals(OcrPressure.Reason.MEMORY, budget.reason)
        assertTrue(update(10000))
        assertTrue(update(30000))
        assertTrue(update(31000, free = 660))
        assertTrue(update(32000))
        assertFalse(update(37000))
        assertTrue(update(40000, thermal = 3))
        assertEquals(OcrPressure.Reason.THERMAL, budget.reason)
        assertTrue(update(71000, thermal = 2))
        assertTrue(update(72000))
        assertFalse(update(77000))
        assertTrue(update(80000, low = true))
    }

    @Test fun pressureBeforeRenderingAndRecoveryWithoutMissingPages() = runBlocking {
        val pages = listOf(3, 5, 6, 8, 11)
        var limited = true
        val queue = OcrPageQueue(pages) { limited }
        val started = mutableListOf<Int>()
        val resume = CompletableDeferred<Unit>()
        val idle = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        val workers = List(2) {
            launch {
                queue.consume(idle = { idle.complete(Unit) }) { page ->
                    started += page
                    peak = maxOf(peak, ++active)
                    if (page == 3) resume.await()
                    delay(10)
                    active--
                }
            }
        }
        withTimeout(2500) {
            idle.await()
            assertEquals(listOf(3), started)
            limited = false
            while (started.size == 1) delay(10)
            resume.complete(Unit)
            workers.joinAll()
        }
        assertEquals(2, peak)
        assertEquals(pages, started)
    }

    @Test fun pressureMidPageDrainsExistingWorkBeforeAdmittingMore() = runBlocking {
        var limited = false
        val queue = OcrPageQueue((1..6).toList()) { limited }
        val firstPair = CompletableDeferred<Unit>()
        val holdSecond = CompletableDeferred<Unit>()
        val idle = CompletableDeferred<Unit>()
        val claimed = mutableListOf<Int>()
        val finished = mutableListOf<Int>()
        val workers = List(2) {
            launch {
                queue.consume(idle = { idle.complete(Unit) }) { page ->
                    claimed += page
                    when (page) {
                        1 -> firstPair.await()
                        2 -> {
                            limited = true
                            firstPair.complete(Unit)
                            holdSecond.await()
                        }
                        else -> assertEquals(page - 1, finished.size)
                    }
                    finished += page
                }
            }
        }
        withTimeout(2500) {
            idle.await()
            assertEquals(listOf(1,2), claimed)
            assertEquals(listOf(1), finished)
            holdSecond.complete(Unit)
            workers.joinAll()
        }
        assertEquals((1..6).toList(), finished)
    }

    @Test fun cancelWhileWaitingDoesNotClaimAnotherPage() = runBlocking {
        val queue = OcrPageQueue(listOf(1,2)) { true }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { queue.consume { awaitCancellation() } }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { queue.consume { fail("pressure") } }
        second.cancelAndJoin()
        first.cancelAndJoin()
        val left = mutableListOf<Int>()
        queue.consume { left += it }
        assertEquals(listOf(2), left)
    }
}