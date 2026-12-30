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
                    val data = """{"choices":[{"message":{"role":"assistant","content":"{\"questions\":[{\"type\":\"single\",\"number\":4,\"stem\":\"第四题\",\"options\":[{\"key\":\"A\",\"text\":\"甲\"},{\"key\":\"B\",\"text\":\"乙\"}],\"answer\":null}]}"},"finish_reason":"stop"}],"usage":{"prompt_tokens":30,"completion_tokens":20}}""".toByteArray()
                    val stream = it.getOutputStream()
                    stream.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " +
                        data.size + "\r\nConnection: close\r\n\r\n").toByteArray())
                    stream.write(data)
                }
            }
        }
        try {
            val provider = db.providerDao().insert(LlmProvider(name="test",baseUrl="http://127.0.0.1:"+server.localPort+"/v1",apiKey="local",model="fake"))
            for (review in listOf(false, true)) {
                val id = UUID.randomUUID().toString()
                val store = ReviewStore(app,id)
                store.initializeOptions(if (review) 10 else 0)
                store.raw.writeText("[[PG:1]]\n4. 第四题\nA.甲\nB.乙\n誉素答案\n9 10 A B\n题号答案\n1A 2B 3C 4D\n11C12D")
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
                if (review) {
                    assertEquals("REVIEW", runWorker().stage)
                    assertEquals(before, calls.size)
                    store.prepare(store.raw.readText(), emptyMap())
                }
                val job = runWorker()
                assertEquals(job.message, "DONE", job.stage)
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
