package com.examhelper.shua.data.llm

import com.examhelper.shua.data.db.LlmProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class ChatMessage(
    val role: String,
    val content: String,
    /**
     * 推理型模型（DeepSeek reasoner / v4-pro 等）的思维链字段。
     * 只用于**读取**响应：若 content 为空而它有内容，说明模型的输出预算被思考耗尽，
     * 这是「深度解题概率性没有结果」的典型成因之一，必须能分辨出来而不是报「未返回内容」。
     */
    @SerialName("reasoning_content") val reasoningContent: String? = null
)

/**
 * 思考强度（DeepSeek 官方口径，2026-11 文档核实）。
 *
 * `reasoning_effort` 只有 `none / low / high / max` 四个值：
 * - `none` 关闭思考模式；
 * - **`medium` 会被官方映射成 `high`**，所以这里不提供 medium 档 ——
 *   给用户一个「看着更低、实际一样贵」的选项比不给更糟；
 * - 官方默认是 `high`（不传 `reasoning_effort` 就默认开思考）。
 *
 * 这一条是实测出来的，不是猜的：同一段 5613 字的分块文本，
 * 不传参数（默认 high）时 8192 输出预算**被思考全额吃光**、`finish=length`、
 * 一道题都没解析出来；关掉思考后同样输入只需 6132 token 就 `finish=stop`、出 46 题。
 */
enum class ReasoningEffort(val apiValue: String, val label: String) {
    NONE("none", "Off"),
    LOW("low", "Low"),
    HIGH("high", "High"),
    MAX("max", "Max");

    companion object {
        fun fromName(raw: String?): ReasoningEffort =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LOW
    }
}

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double? = null,
    @SerialName("response_format") val responseFormat: ResponseFormat? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    /**
     * 思考强度。`null` = 不传该字段（保持端点默认行为）。
     *
     * 必须能单独省略：不支持的端点（Ollama / 部分中转）收到未知字段有的会 400，
     * 所以调用方拿不到明确支持时就该传 null，让 [LlmClient] 的重试逻辑兜住。
     */
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    val stream: Boolean = false,
    /** 流式请求顺带要用量统计；不支持的端点会忽略它 */
    @SerialName("stream_options") val streamOptions: StreamOptions? = null
) {
    @Serializable
    data class ResponseFormat(val type: String = "json_object")
}

/** SSE 一帧解析出来的东西 */
internal data class SseFrame(
    val content: String? = null,
    val reasoning: String? = null,
    val finishReason: String? = null,
    val usage: ChatUsage? = null,
    val error: String? = null,
    val done: Boolean = false
)

/**
 * SSE 行解析（与网络分离，便于单测）。
 *
 * 各家实现的差异都在这里吸收：
 * - 心跳注释行 `: keep-alive`、空行 → 忽略；
 * - `data: [DONE]` → done；
 * - 部分中转把 `data:` 后面不加空格，或用 `event:` 行 → 都能过；
 * - usage 只在最后一帧出现（且 DSH 要求的 include_usage 不一定被支持）。
 */
internal object SseParser {
    fun parse(line: String, json: Json): SseFrame? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(":")) return null
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return SseFrame(done = true)
        val chunk = runCatching { json.decodeFromString<StreamChunk>(payload) }.getOrNull()
            ?: return null
        chunk.error?.let { return SseFrame(error = it.message ?: "API 错误") }
        val choice = chunk.choices.firstOrNull()
        val delta = choice?.delta
        return SseFrame(
            content = delta?.content?.takeIf { it.isNotEmpty() },
            reasoning = delta?.reasoningContent?.takeIf { it.isNotEmpty() },
            finishReason = choice?.finishReason,
            usage = chunk.usage?.takeIf { it.promptTokens > 0 || it.completionTokens > 0 }
        )
    }
}

@Serializable
data class StreamOptions(@SerialName("include_usage") val includeUsage: Boolean)

/** SSE 增量帧里的 delta：正文与思维链可能分别下发 */
@Serializable
internal data class StreamDelta(
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null
)

@Serializable
internal data class StreamChoice(
    val index: Int = 0,
    val delta: StreamDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
internal data class StreamChunk(
    val choices: List<StreamChoice> = emptyList(),
    val usage: ChatUsage? = null,
    val error: ChatCompletionResponse.ApiError? = null
)

/** 计费用量（DeepSeek 原生字段 + OpenAI 兼容 prompt_tokens_details 回退） */
@Serializable
data class ChatUsage(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    @SerialName("prompt_cache_hit_tokens") val cacheHitTokens: Int = 0,
    @SerialName("prompt_cache_miss_tokens") val cacheMissTokens: Int = 0,
    @SerialName("prompt_tokens_details") val promptTokensDetails: PromptTokensDetails? = null
) {
    @Serializable
    data class PromptTokensDetails(@SerialName("cached_tokens") val cachedTokens: Int = 0)

    /** 归一化命中数：DeepSeek 原生字段优先，缺失时回退 OpenAI 的 cached_tokens */
    fun normalizedCacheHit(): Int =
        if (cacheHitTokens > 0) cacheHitTokens else (promptTokensDetails?.cachedTokens ?: 0)
}

class ChatResult(
    val content: String,
    val usage: ChatUsage,
    /**
     * 结束原因。`length` 表示被 max_tokens 截断 —— 深度解题这类长回答必须能识别出来：
     * 截断的解析看起来"有内容"，但会被当作完整结果写库覆盖原解析，比直接失败更糟。
     */
    val finishReason: String? = null
) {
    val truncated: Boolean get() = finishReason == "length"
}

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val choices: List<Choice> = emptyList(),
    val usage: ChatUsage? = null,
    val error: ApiError? = null
) {
    @Serializable
    data class Choice(
        val index: Int = 0,
        val message: ChatMessage? = null,
        @SerialName("finish_reason") val finishReason: String? = null
    )

    @Serializable
    data class ApiError(val message: String? = null, val type: String? = null)
}

class LlmException(
    message: String,
    cause: Throwable? = null,
    val httpCode: Int? = null
) : Exception(message, cause)

/**
 * OpenAI 兼容 /chat/completions 客户端。
 * 适用于 DeepSeek / GLM / Kimi / Qwen / OpenAI / Gemini-OpenAI端点 / Ollama 等。
 */
class LlmClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        // 非流式请求要等整段响应体到达才返回，readTimeout 就是「总等待上限」。
        // 深度解题走推理型模型 + 4096 输出预算，实际耗时经常超过 3 分钟；
        // 早先的 180s 会在长回答上稳定超时，表现为「有时能生成、有时不能」。
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // 不设 callTimeout：它会把重试等待也算进去，反而更容易误杀长请求
        .build(),
    private val usageRecorder: suspend (LlmProvider, AiUsageContext, ChatUsage) -> Unit = { _, _, _ -> }
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val importClient by lazy {
        client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    }
    private val openCodeSessionId: String = "ses_${UUID.randomUUID().toString().replace("-", "")}"

    suspend fun chat(
        provider: LlmProvider,
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean = false,
        temperature: Double? = provider.temperature.toDouble(),
        maxTokens: Int? = null,
        usageContext: AiUsageContext = AiUsageContext()
    ): String = chatWithUsage(provider, systemPrompt, userPrompt, jsonMode, temperature, maxTokens, usageContext = usageContext).content

    suspend fun chatWithUsage(
        provider: LlmProvider,
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean = false,
        temperature: Double? = provider.temperature.toDouble(),
        maxTokens: Int? = null,
        reasoningEffort: ReasoningEffort? = null,
        usageContext: AiUsageContext = AiUsageContext()
    ): ChatResult = chatWithMessages(
        provider = provider,
        messages = listOf(
            ChatMessage("system", systemPrompt),
            ChatMessage("user", userPrompt)
        ),
        jsonMode = jsonMode,
        temperature = temperature,
        maxTokens = maxTokens,
        reasoningEffort = reasoningEffort,
        usageContext = usageContext
    )

    /**
     * 多轮对话：把已经整理好的消息列表原样发送（system 必须在最前）。
     * 用于做题页的「追问 AI」——需要保留上下文才能连续追问。
     */
    suspend fun chatWithMessages(
        provider: LlmProvider,
        messages: List<ChatMessage>,
        jsonMode: Boolean = false,
        temperature: Double? = provider.temperature.toDouble(),
        maxTokens: Int? = null,
        reasoningEffort: ReasoningEffort? = null,
        usageContext: AiUsageContext = AiUsageContext()
    ): ChatResult = withContext(Dispatchers.IO) {
        var activeTemp = temperature
        var bypassAutoTemp = false
        val result = runCatching {
            chatOnce(provider, messages, jsonMode, activeTemp, maxTokens, reasoningEffort, bypassAutoTemp)
        }.recoverCatching { first ->
            if (first !is LlmException) throw first
            val (retryForTemp, suggestedTemp) = if (hasExplicitCustomTemperature(provider.requestParamsJson)) {
                false to null
            } else {
                suggestedRetryTemperature(first.message)
            }
            if (retryForTemp) {
                activeTemp = suggestedTemp
                bypassAutoTemp = true
                val tempRetry = runCatching {
                    chatOnce(provider, messages, jsonMode, activeTemp, maxTokens, reasoningEffort, bypassAutoTemp)
                }
                if (tempRetry.isSuccess) return@recoverCatching tempRetry.getOrThrow()
            }
            // 仅当错误属于参数不支持 / 400 / 422 客户端参数拒绝时才降级可选字段；
            // 429 / 5xx / 超时 / 空响应体绝不剥离 reasoning_effort=NONE，避免静默切回 high 思考烧预算。
            if (!shouldFallbackOptionalParams(first)) throw first
            // 两级降级，顺序不能反：
            // 先去掉 reasoning_effort —— 不认这个字段的端点（Ollama、部分中转）
            // 会直接 400。它是最"新"的参数，也最可能不被支持。
            runCatching {
                chatOnce(provider, messages, jsonMode, activeTemp, maxTokens, null, bypassAutoTemp)
            }.recoverCatching {
                if (it is LlmException && shouldFallbackOptionalParams(it)) {
                    chatOnce(provider, messages, false, activeTemp, null, null, bypassAutoTemp)
                } else throw it
            }.getOrThrow()
        }.getOrThrow()
        runCatching { usageRecorder(provider, usageContext, result.usage) }
        result
    }

    /**
     * 流式对话（SSE）：每收到一小段正文就通过 [onDelta] 抛给调用方，界面因此能逐字显示。
     *
     * 兼容性优先：
     * - 端点支持 `stream: true` → 按 `data:` 行逐帧解析；
     * - 端点忽略 stream、直接回整包 JSON（不少中转如此）→ 自动退化为一次性回调，结果一致；
     * - 思维链（`reasoning_content`）单独走 [onReasoning]，与正文分开渲染。
     */
    suspend fun chatStream(
        provider: LlmProvider,
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean = false,
        temperature: Double? = provider.temperature.toDouble(),
        maxTokens: Int? = null,
        reasoningEffort: ReasoningEffort? = null,
        usageContext: AiUsageContext = AiUsageContext(),
        onReasoning: (String) -> Unit = {},
        onDelta: (String) -> Unit = {}
    ): ChatResult = chatStreamMessages(
        provider = provider,
        messages = listOf(
            ChatMessage("system", systemPrompt),
            ChatMessage("user", userPrompt)
        ),
        jsonMode = jsonMode,
        temperature = temperature,
        maxTokens = maxTokens,
        reasoningEffort = reasoningEffort,
        usageContext = usageContext,
        onReasoning = onReasoning,
        onDelta = onDelta
    )

    suspend fun chatStreamMessages(
        provider: LlmProvider,
        messages: List<ChatMessage>,
        jsonMode: Boolean = false,
        temperature: Double? = provider.temperature.toDouble(),
        maxTokens: Int? = null,
        reasoningEffort: ReasoningEffort? = null,
        usageContext: AiUsageContext = AiUsageContext(),
        onReasoning: (String) -> Unit = {},
        onDelta: (String) -> Unit = {}
    ): ChatResult = withContext(Dispatchers.IO) {
        // 已经吐出过正文就不要重试了：重试会把同一段话再说一遍，
        // 界面上表现为「回答重复了两遍」，比直接报错更让人困惑。
        val importing = usageContext.category == AiUsageCategory.IMPORT_PARSE
        var emitted = false
        val trackDelta: (String) -> Unit = { d -> emitted = true; onDelta(d) }
        var activeTemp = temperature
        var bypassAutoTemp = false
        val result = runCatching {
            streamOnce(
                provider, messages, jsonMode, activeTemp, maxTokens, reasoningEffort,
                onReasoning, trackDelta, importing = importing, bypassAutoTemperature = bypassAutoTemp
            )
        }.recoverCatching { first ->
            // 部分兼容端点不认 response_format / max_tokens / stream_options，
            // 去掉这些可选字段再试一次（仍保留 stream，流式是本次的核心诉求）。
            if (first !is LlmException || emitted || (importing && first.httpCode !in listOf(400,422))) throw first
            val (retryForTemp, suggestedTemp) = if (hasExplicitCustomTemperature(provider.requestParamsJson)) {
                false to null
            } else {
                suggestedRetryTemperature(first.message)
            }
            if (retryForTemp) {
                activeTemp = suggestedTemp
                bypassAutoTemp = true
                val tempRetry = runCatching {
                    streamOnce(
                        provider, messages, jsonMode, activeTemp, maxTokens, reasoningEffort,
                        onReasoning, trackDelta, importing = importing, bypassAutoTemperature = bypassAutoTemp
                    )
                }
                if (tempRetry.isSuccess) return@recoverCatching tempRetry.getOrThrow()
                if (importing) throw tempRetry.exceptionOrNull() ?: first
                if (emitted) throw first
            }
            if (!shouldFallbackOptionalParams(first)) throw first
            // 第一级：只去掉 reasoning_effort（新参数，最可能不被支持）
            val second = runCatching {
                streamOnce(
                    provider, messages, jsonMode, activeTemp, maxTokens, null,
                    onReasoning, trackDelta, importing = importing, bypassAutoTemperature = bypassAutoTemp
                )
            }
            if (second.isSuccess) return@recoverCatching second.getOrThrow()
            val secondErr = second.exceptionOrNull()
            // 第二级：连 response_format / max_tokens / stream_options 一起去掉
            if (emitted || secondErr !is LlmException || (importing && secondErr.httpCode !in listOf(400,422)) || !shouldFallbackOptionalParams(secondErr)) {
                throw (secondErr ?: first)
            }
            streamOnce(
                provider, messages, false, activeTemp, null, null,
                onReasoning, trackDelta, importing = importing, includeStreamOptions = false, bypassAutoTemperature = bypassAutoTemp
            )
        }.getOrThrow()
        runCatching { usageRecorder(provider, usageContext, result.usage) }
        result
    }

    private suspend fun streamOnce(
        provider: LlmProvider,
        messages: List<ChatMessage>,
        jsonMode: Boolean,
        temperature: Double?,
        maxTokens: Int?,
        reasoningEffort: ReasoningEffort?,
        onReasoning: (String) -> Unit,
        onDelta: (String) -> Unit,
        importing: Boolean = false,
        includeStreamOptions: Boolean = true,
        bypassAutoTemperature: Boolean = false
    ): ChatResult {
        val effectiveTemp = if (bypassAutoTemperature) {
            temperature
        } else {
            resolveEffectiveTemperature(provider.model, temperature)
        }
        val body = ChatCompletionRequest(
            model = provider.model,
            messages = messages,
            temperature = effectiveTemp,
            responseFormat = if (jsonMode) ChatCompletionRequest.ResponseFormat() else null,
            maxTokens = maxTokens,
            reasoningEffort = reasoningEffort?.apiValue,
            stream = true,
            streamOptions = if (includeStreamOptions) StreamOptions(includeUsage = true) else null
        )
        val payload = buildRequestPayload(json, body, provider.requestParamsJson)
        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${provider.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .applyProviderHeaders(provider, openCodeSessionId)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        return executeCancellable(request, importing) { resp ->
            if (!resp.isSuccessful) {
                throw LlmException(
                    "HTTP ${resp.code}: ${resp.body?.string().orEmpty().take(300)}",
                    httpCode = resp.code
                )
            }
            val source = resp.body?.source() ?: throw LlmException("响应为空")
            // SSE 可以在 data 帧前带空行、心跳注释或 event 字段。不能只看
            // 物理第一行，否则合法的事件流会被误当成整包 JSON。
            var first = source.readUtf8Line()
            while (first != null) {
                val trimmed = first.trimStart('\uFEFF', ' ', '\t')
                if (trimmed.isNotEmpty() &&
                    !trimmed.startsWith(":") &&
                    !trimmed.startsWith("event:") &&
                    !trimmed.startsWith("id:") &&
                    !trimmed.startsWith("retry:")
                ) {
                    break
                }
                first = source.readUtf8Line()
            }
            first ?: throw LlmException("模型未返回内容")

            // 非 SSE：端点不支持流式，整包 JSON 一次到达 → 一次性回调，语义与流式一致
            if (!first.trimStart('\uFEFF', ' ', '\t').startsWith("data:")) {
                val whole = first + "\n" + source.readString(Charsets.UTF_8)
                val parsed = runCatching { json.decodeFromString<ChatCompletionResponse>(whole) }
                    .getOrElse { throw LlmException("响应解析失败: ${whole.take(200)}", it) }
                parsed.error?.let { throw LlmException(it.message ?: "API 错误") }
                val choice = parsed.choices.firstOrNull() ?: throw LlmException("模型未返回内容")
                val content = choice.message?.content.orEmpty()
                choice.message?.reasoningContent?.takeIf { it.isNotBlank() }?.let(onReasoning)
                if (content.isBlank()) {
                    throw LlmException("模型未返回内容")
                }
                onDelta(content)
                return@executeCancellable ChatResult(content, parsed.usage ?: ChatUsage(), choice.finishReason)
            }

            val content = StringBuilder()
            val reasoning = StringBuilder()
            var finishReason: String? = null
            var usage = ChatUsage()
            var done = false

            fun handleLine(line: String) {
                val frame = SseParser.parse(line, json) ?: return
                frame.error?.let { throw LlmException(it) }
                frame.usage?.let { usage = it }
                frame.finishReason?.let { finishReason = it }
                frame.reasoning?.let {
                    reasoning.append(it)
                    onReasoning(it)
                }
                frame.content?.let {
                    content.append(it)
                    onDelta(it)
                }
                if (frame.done) done = true
            }

            handleLine(first)
            while (!done) {
                val line = source.readUtf8Line() ?: break
                handleLine(line)
            }

            if (content.isBlank()) {
                throw LlmException(
                    if (reasoning.isNotBlank())
                        "模型只输出了思考过程未给出正文（可能被 max_tokens 截断），请重试"
                    else "模型未返回内容"
                )
            }
            ChatResult(content.toString(), usage, finishReason)
        }
    }

    private suspend fun chatOnce(
        provider: LlmProvider,
        messages: List<ChatMessage>,
        jsonMode: Boolean,
        temperature: Double?,
        maxTokens: Int?,
        reasoningEffort: ReasoningEffort? = null,
        bypassAutoTemperature: Boolean = false
    ): ChatResult {
        val effectiveTemp = if (bypassAutoTemperature) {
            temperature
        } else {
            resolveEffectiveTemperature(provider.model, temperature)
        }
        val body = ChatCompletionRequest(
            model = provider.model,
            messages = messages,
            temperature = effectiveTemp,
            responseFormat = if (jsonMode) ChatCompletionRequest.ResponseFormat() else null,
            maxTokens = maxTokens,
            reasoningEffort = reasoningEffort?.apiValue
        )
        val payload = buildRequestPayload(json, body, provider.requestParamsJson)
        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${provider.apiKey}")
            .header("Content-Type", "application/json")
            .applyProviderHeaders(provider, openCodeSessionId)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        return executeCancellable(request) { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw LlmException("HTTP ${resp.code}: ${text.take(300)}", httpCode = resp.code)
            }
            val parsed = runCatching { json.decodeFromString<ChatCompletionResponse>(text) }
                .getOrElse { throw LlmException("响应解析失败: ${text.take(200)}", it) }
            parsed.error?.let { throw LlmException(it.message ?: "API 错误") }
            val choice = parsed.choices.firstOrNull()
                ?: throw LlmException("模型未返回内容")
            val content = choice.message?.content.orEmpty()
            val reasoning = choice.message?.reasoningContent.orEmpty()
            if (content.isBlank()) {
                // 推理型模型偶发把整段预算花在思维链上 → content 为空但 reasoning 有内容。
                // 这时重试（换一次请求通常就能拿到正文）比让用户看到「未返回内容」更合理，
                // 抛 LlmException 也能被上层 isRetryable 捕捉到。
                throw LlmException(
                    if (reasoning.isNotBlank())
                        "模型只输出了思考过程未给出正文（可能被 max_tokens 截断），请重试"
                    else "模型未返回内容"
                )
            }
            ChatResult(content, parsed.usage ?: ChatUsage(), choice.finishReason)
        }
    }

    /**
     * OkHttp 的阻塞 execute 不响应协程取消。改用 enqueue，并在取消时 call.cancel()，
     * 这样「停止生成」、批次超时和切后台回收都能立即打断 socket。
     */
    private suspend fun executeCancellable(
        request: Request,
        importing: Boolean = false,
        parser: (Response) -> ChatResult
    ): ChatResult = suspendCancellableCoroutine { continuation ->
        val call = (if (importing) importClient else client).newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(LlmException("网络请求失败：${e.message}", e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    response.close()
                    return
                }
                val result = runCatching { response.use(parser) }
                if (!continuation.isActive) return
                result.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { error ->
                        continuation.resumeWithException(
                            error as? LlmException
                                ?: LlmException(error.message ?: "响应解析失败", error)
                        )
                    }
                )
            }
        })
    }

    companion object {
        const val DEFAULT_OPENCODE_USER_AGENT = "opencode/1.0.0"
        private val KIMI_FIXED_TEMP_REGEX = Regex("""(?:^|[-_])kimi[-_]?k\d""")
        private val prettyJson = Json { prettyPrint = true; isLenient = true }

        internal fun requiresFixedOrOmittedTemperature(model: String): Boolean {
            val normalized = model.trim().lowercase().substringAfterLast('/')
            return KIMI_FIXED_TEMP_REGEX.containsMatchIn(normalized)
        }

        internal fun resolveEffectiveTemperature(model: String, requestedTemperature: Double?): Double? =
            if (requiresFixedOrOmittedTemperature(model)) null else requestedTemperature

        internal fun shouldFallbackOptionalParams(err: LlmException): Boolean {
            if (err.httpCode == 400 || err.httpCode == 422) return true
            if (err.httpCode != null) return false
            val msg = err.message?.lowercase().orEmpty()
            return listOf(
                "unsupported",
                "unknown parameter",
                "unrecognized",
                "invalid_request",
                "reasoning_effort",
                "response_format",
                "stream_options"
            ).any { msg.contains(it) }
        }

        internal fun suggestedRetryTemperature(errorMessage: String?): Pair<Boolean, Double?> {
            val msg = errorMessage?.lowercase() ?: return false to null
            if (!msg.contains("temperature")) return false to null
            return when {
                msg.contains("only 1 is allowed") || msg.contains("must be 1") -> true to 1.0
                msg.contains("invalid temperature") ||
                    msg.contains("unsupported") ||
                    msg.contains("not supported") -> true to null
                else -> false to null
            }
        }

        internal fun parseCustomRequestParams(raw: String?): Result<JsonObject?> {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return Result.success(null)
            return runCatching {
                val elem = prettyJson.parseToJsonElement(trimmed)
                elem as? JsonObject ?: throw IllegalArgumentException("自定义参数必须是 JSON 对象（{...}）")
            }
        }

        private fun hasExplicitCustomTemperature(raw: String?): Boolean =
            parseCustomRequestParams(raw).getOrNull()?.containsKey("temperature") == true

        fun defaultRequestParamsTemplate(model: String, temperature: Float = 0.2f): String =
            if (requiresFixedOrOmittedTemperature(model)) {
                "{\n  \"temperature\": null\n}"
            } else {
                val formatted = temperature.toDouble().let {
                    if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
                }
                "{\n  \"temperature\": $formatted\n}"
            }

        internal fun buildRequestPayload(
            json: Json,
            base: ChatCompletionRequest,
            customParamsJson: String?
        ): String {
            val baseObj = json.encodeToJsonElement(base).jsonObject
            val merged = linkedMapOf<String, JsonElement>()
            baseObj.forEach { (k, v) ->
                if (v !is JsonNull) merged[k] = v
            }
            val custom = parseCustomRequestParams(customParamsJson).getOrNull()
            custom?.forEach { (k, v) ->
                if (k == "messages") return@forEach
                if (v is JsonNull) merged.remove(k) else merged[k] = v
            }
            return json.encodeToString(JsonObject.serializer(), JsonObject(merged))
        }

        internal fun Request.Builder.applyProviderHeaders(
            provider: LlmProvider,
            sessionId: String
        ): Request.Builder {
            if (provider.openCodeHeaderEnabled) {
                val ua = provider.openCodeUserAgent?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_OPENCODE_USER_AGENT
                header("User-Agent", ua)
                header("x-opencode-session", sessionId)
            }
            return this
        }
    }

    /** 测试连通性：发一句 "ping" 要求回复 pong */
    suspend fun testConnection(provider: LlmProvider): Result<String> = runCatching {
        chat(
            provider,
            systemPrompt = "You are a connectivity test. Reply with exactly: PONG",
            userPrompt = "ping",
            temperature = 0.0,
            usageContext = AiUsageContext(AiUsageCategory.CONNECTION_TEST)
        ).trim().take(50)
    }
}
