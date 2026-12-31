package com.examhelper.shua

import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.FutureTask
import androidx.work.*
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.examhelper.shua.data.db.ImportJob
import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.importjob.ImportPipelineWorker
import com.examhelper.shua.data.importjob.ReviewStore
import com.examhelper.shua.data.model.JsonCodec
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
// Isolate the process-wide Room singleton from other Robolectric tests whose
// SQLite connections have already been torn down.
@Config(application = ShuaApp::class, instrumentedPackages = ["com.examhelper.shua.data.db"])
class ImportWorkerIntegrationTest {
    private fun completed() = object : FutureTask<Void>(Runnable {}, null), ListenableFuture<Void> {
        override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
    }.apply { run() }

    @Test(timeout = 60000)
    fun savedOcrThroughWorkerAndLoopback() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as ShuaApp
        app.agreements.load()
        val db = app.container.database
        val calls = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    it.soTimeout = 5000
                    val input = java.io.DataInputStream(it.getInputStream().buffered())
                    val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n")) header.append(input.readUnsignedByte().toChar())
                    val length = Regex("""(?i)content-length:\s*(\d+)""").find(header)!!.groupValues[1].toInt()
                    calls.add(ByteArray(length).also(input::readFully).decodeToString())
                    val ids = Regex("""分段样本(\d+)""").findAll(calls.last())
                        .map { match -> match.groupValues[1].toInt() }.toList()
                    val questions = if (ids.isEmpty()) {
                        """{"type":"single","number":4,"stem":"第四题","options":[{"key":"A","text":"甲"},{"key":"B","text":"乙"}],"answer":null}"""
                    } else ids.joinToString(",") { n ->
                        """{"type":"single","number":$n,"stem":"分段样本$n","options":[{"key":"A","text":"甲"},{"key":"B","text":"乙"}],"answer":"A"}"""
                    }
                    val content = org.json.JSONObject.quote("""{"questions":[$questions]}""")
                    val data = """{"choices":[{"message":{"role":"assistant","content":$content},"finish_reason":"stop"}],"usage":{"prompt_tokens":30,"completion_tokens":20}}""".toByteArray()
                    val stream = it.getOutputStream()
                    stream.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " +
                        data.size + "\r\nConnection: close\r\n\r\n").toByteArray())
                    stream.write(data)
                }
            }
        }
        try {
            val provider = db.providerDao().insert(LlmProvider(name="test",baseUrl="http://127.0.0.1:"+server.localPort+"/v1",apiKey="local",model="fake"))
            for (option in listOf(0, 10, 21)) {
                val review = option == 10
                val id = UUID.randomUUID().toString()
                val store = ReviewStore(app,id)
                store.initializeOptions(option)
                store.raw.writeText("[[PG:1]]\n4. 第四题\nA.甲\nB.乙\n誉素答案\n9 10 A B\n题号答案\n1A 2B 3C 4D\n11C12D")
                if (option == 21) {
                    store.raw.writeText((1..124).joinToString("\n") { page ->
                        "[[PG:$page]]\n" + (1..8).joinToString("\n") { j ->
                            val n = (page-1)*8+j
                            "$n. 分段样本$n，检查恢复后的题序和重复请求。\nA.甲\nB.乙\n答案：A"
                        }
                    })
                }
                db.importJobDao().upsert(ImportJob(id,"test","test.pdf"))
                val input = workDataOf("jobId" to id, "bankName" to "test", "providerId" to provider)
                val executor = Executor { it.run() }
                suspend fun runWorker(): ImportJob {
                    val params = WorkerParameters(UUID.randomUUID(), input, emptyList(),
                        WorkerParameters.RuntimeExtras(), 0, 0, executor, Dispatchers.IO,
                        WorkManagerTaskExecutor(executor), Configuration.Builder().build().workerFactory,
                        ProgressUpdater { _,_,_ -> completed() }, ForegroundUpdater { _,_,_ -> completed() })
                    ImportPipelineWorker(app, params).doWork()
                    return requireNotNull(db.importJobDao().getById(id))
                }
                val before = calls.size
                if (option == 0) {
                    assertFalse(app.agreements.valid)
                    assertEquals("INGEST", runWorker().stage)
                    assertEquals(before, calls.size)
                    app.agreements.accept(true)
                }
                if (review) {
                    assertEquals("REVIEW", runWorker().stage)
                    assertEquals(before, calls.size)
                    store.prepare(store.raw.readText(), emptyMap())
                }
                val job = runWorker()
                assertEquals(job.message, "DONE", job.stage)
                if (option == 21) {
                    val plan = store.plan(store.raw.readText()).filter { it.text.isNotBlank() }
                    val count = plan.size
                    assertTrue(count >= 3)
                    fun assertNoReplay() {
                        val sent = calls.drop(before)
                        assertEquals(count, sent.size)
                        assertEquals(count, sent.distinct().size)
                    }
                    assertNoReplay()
                    val expected = JsonCodec.readParsedLines(store.parsed)
                    assertEquals((1..992).map { "分段样本$it" }, expected.map { it.stem })
                    assertTrue(expected.all { it.answer == "A" })
                    // Incomplete writer output with all receipts durable.
                    store.parsed.writeText(JsonCodec.encodeParsedLines(expected.take(1)))
                    assertEquals("DONE", runWorker().stage)
                    assertEquals(expected, JsonCodec.readParsedLines(store.parsed))
                    assertNoReplay()
                    // Unknown middle request must never be silently reissued.
                    store.dir.listFiles()!!.single { it.name.startsWith("early-1-") }.writeText("")
                    store.parsed.writeText("")
                    val partial = runWorker()
                    assertTrue(partial.parseReportJson.orEmpty().contains("结果未知"))
                    val kept = JsonCodec.readParsedLines(store.parsed)
                    assertEquals(expected.filterNot { it.chunkIndex == 1 }, kept)
                    assertNoReplay()
                    assertEquals(count, db.aiUsageDao().forImport("import:$id").size)
                    continue
                }
                assertEquals(before + 1, calls.size)
                assertFalse("4D" in calls.last() || "11C12D" in calls.last())
                assertTrue(JsonCodec.readParsedLines(store.parsed).single().answer.isNullOrBlank())
                val receipt = store.dir.listFiles()!!.single { it.name.startsWith("early-0-") && it.extension == "json" }
                val saved = receipt.readBytes()
                assertTrue(saved.isNotEmpty())

                // Recreate the worker after a durable reply but before the JSONL append.
                store.parsed.writeText("")
                assertEquals("DONE", runWorker().stage)
                assertEquals(1, JsonCodec.readParsedLines(store.parsed).size)
                assertEquals(before + 1, calls.size)
                assertEquals(1, db.aiUsageDao().forImport("import:$id").size)

                if (review) {
                    // A legacy JSONL row for unsafe text must survive for manual reconciliation.
                    val rows = store.parsed.readText()
                    assertTrue(receipt.delete())
                    val blocked = runWorker()
                    assertEquals("FAILED", blocked.stage)
                    assertTrue(blocked.errorMessage.orEmpty().contains("停止自动重发"))
                    assertEquals(rows, store.parsed.readText())
                } else {
                    // Empty reservation after process loss: billing outcome unknown.
                    store.parsed.writeText("")
                    receipt.writeText("")
                    assertEquals("FAILED", runWorker().stage)
                    assertEquals(0L, receipt.length())
                }
                assertEquals(before + 1, calls.size)
                assertEquals(1, db.aiUsageDao().forImport("import:$id").size)
            }
        } finally {
            server.close()
        }
    }
}
