package com.examhelper.shua

import com.examhelper.shua.data.db.LlmProvider
import com.examhelper.shua.data.llm.ChatCompletionRequest
import com.examhelper.shua.data.llm.ChatMessage
import com.examhelper.shua.data.llm.LlmClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

class LlmRequestParamsTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `kimi k-series models omit temperature automatically`() {
        assertTrue(LlmClient.requiresFixedOrOmittedTemperature("kimi-k3.1-pro"))
        assertTrue(LlmClient.requiresFixedOrOmittedTemperature("kimi-k3"))
        assertTrue(LlmClient.requiresFixedOrOmittedTemperature("kimi-k2.5"))
        assertTrue(LlmClient.requiresFixedOrOmittedTemperature("moonshot/kimi-k3.1-pro"))
        assertFalse(LlmClient.requiresFixedOrOmittedTemperature("deepseek-flash"))
        assertFalse(LlmClient.requiresFixedOrOmittedTemperature("gpt-4o"))

        assertNull(LlmClient.resolveEffectiveTemperature("kimi-k3.1-pro", 0.1))
        assertEquals(0.1, LlmClient.resolveEffectiveTemperature("deepseek-flash", 0.1)!!, 1e-6)
    }

    @Test
    fun `buildRequestPayload merges overrides, removes null keys, and protects messages`() {
        val base = ChatCompletionRequest(
            model = "kimi-k3.1-pro",
            messages = listOf(ChatMessage("user", "hi")),
            temperature = null,
            reasoningEffort = "low"
        )
        val defaultPayload = json.parseToJsonElement(
            LlmClient.buildRequestPayload(json, base, null)
        ).jsonObject
        assertFalse(defaultPayload.containsKey("temperature"))
        assertEquals("low", defaultPayload["reasoning_effort"]!!.jsonPrimitive.content)

        val customPayload = json.parseToJsonElement(
            LlmClient.buildRequestPayload(
                json,
                base,
                """{"temperature": 1, "top_p": 0.95, "reasoning_effort": null, "messages": null}"""
            )
        ).jsonObject
        assertEquals("1", customPayload["temperature"]!!.jsonPrimitive.content)
        assertEquals("0.95", customPayload["top_p"]!!.jsonPrimitive.content)
        assertFalse(customPayload.containsKey("reasoning_effort"))
        assertTrue(customPayload.containsKey("messages"))
    }

    @Test
    fun `suggestedRetryTemperature parses kimi invalid temperature 400 error`() {
        val err = """HTTP 400: {"error":{"message":"invalid temperature: only 1 is allowed for this model","type":"invalid_request_error"}}"""
        val (retry, temp) = LlmClient.suggestedRetryTemperature(err)
        assertTrue(retry)
        assertEquals(1.0, temp!!, 1e-6)
    }

    @Test
    fun `chat retries with temperature 1 when server rejects non-1 temperature`() = runBlocking {
        val seenBodies = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            repeat(2) { attempt ->
                runCatching {
                    server.accept().use { socket ->
                        val input = socket.getInputStream().bufferedReader()
                        var len = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                len = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        val buf = CharArray(len)
                        var read = 0
                        while (read < len) {
                            val n = input.read(buf, read, len - read)
                            if (n <= 0) break
                            read += n
                        }
                        val reqBody = String(buf, 0, read)
                        seenBodies += reqBody
                        val (status, respBody) = if (attempt == 0 && !reqBody.contains("\"temperature\":1")) {
                            "400 Bad Request" to """{"error":{"message":"invalid temperature: only 1 is allowed for this model","type":"invalid_request_error"}}"""
                        } else {
                            "200 OK" to """{"choices":[{"message":{"role":"assistant","content":"PONG"},"finish_reason":"stop"}]}"""
                        }
                        socket.getOutputStream().bufferedWriter().use { out ->
                            out.write("HTTP/1.1 $status\r\n")
                            out.write("Content-Type: application/json\r\n")
                            out.write("Content-Length: ${respBody.toByteArray().size}\r\n")
                            out.write("Connection: close\r\n\r\n")
                            out.write(respBody)
                        }
                    }
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val res = LlmClient().chat(
                provider = LlmProvider(
                    name = "custom",
                    baseUrl = "http://127.0.0.1:${server.localPort}",
                    apiKey = "k",
                    model = "custom-strict-temp-model"
                ),
                systemPrompt = "s",
                userPrompt = "u",
                temperature = 0.2
            )
            assertEquals("PONG", res)
            assertEquals(2, seenBodies.size)
            assertTrue(seenBodies[0].contains("\"temperature\":0.2"))
            assertTrue(seenBodies[1].contains("\"temperature\":1.0") || seenBodies[1].contains("\"temperature\":1"))
        } finally {
            server.close()
            thread.interrupt()
        }
    }
}
