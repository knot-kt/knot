package dev.knotkt.substrate

import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.message.Message
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.util.UUID
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Production [SubstrateAiGateway] integrating JetBrains Koog ([Prompt] DSL, [LLModel],
 * [LLMProvider.DeepSeek], [OpenAIClientSettings]) with DeepSeek's OpenAI-compatible JSON endpoint.
 *
 * Guarantees:
 * 1. Every prompt segment passes through [PiiRedactor.scrub] BEFORE network transmission.
 * 2. Every remote call is bounded by `withTimeout(timeoutMillis)`.
 * 3. Missing API keys, HTTP/network errors, timeouts, or malformed JSON seamlessly execute
 *    `fallbackJson()` and return `usedFallback = true` without ever throwing or blocking core flows.
 */
class DeepSeekKoogGateway(
    private val apiKey: String? =
        System.getenv("KNOT_DEEPSEEK_API_KEY")
            ?: System.getenv("DEEPSEEK_API_KEY"),
    private val baseUrl: String =
        System.getenv("DEEPSEEK_BASE_URL") ?: "https://api.deepseek.com",
    private val modelId: String = "deepseek-chat",
    private val timeoutMillis: Long = 8_000L,
    private val redactor: PiiRedactor = PiiRedactor,
    private val json: Json = SubstrateJson.Default,
    httpClient: HttpClient? = null,
) : SubstrateAiGateway, AutoCloseable {

    private val ownsHttpClient: Boolean = httpClient == null
    private val client: HttpClient = httpClient ?: HttpClient(CIO) {
        expectSuccess = false
    }

    val koogSettings: OpenAIClientSettings = OpenAIClientSettings(
        baseUrl = baseUrl.trimEnd('/'),
        chatCompletionsPath = "/chat/completions",
    )

    val koogModel: LLModel = LLModel(
        provider = LLMProvider.DeepSeek,
        id = modelId,
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Temperature,
            LLMCapability.Schema.JSON.Basic,
        ),
    )

    override val providerName: String = "deepseek-koog"

    override val isLiveModelConfigured: Boolean
        get() = !apiKey.isNullOrBlank()

    fun buildSanitizedKoogPrompt(
        systemPrompt: String,
        sanitizedUserPrompt: String,
        schemaHintJson: String,
    ): Prompt {
        val cleanSystem = redactor.scrub(systemPrompt)
        val cleanUser = redactor.scrub(sanitizedUserPrompt)
        val cleanSchema = redactor.scrub(schemaHintJson)

        return prompt("knot-substrate-${UUID.randomUUID()}") {
            system(
                buildString {
                    appendLine(cleanSystem.trim())
                    appendLine()
                    appendLine("Return ONLY valid JSON conforming to the following schema hint (no prose, no markdown):")
                    append(cleanSchema.trim())
                },
            )
            user(cleanUser)
        }
    }

    override suspend fun completeStructuredJson(
        systemPrompt: String,
        sanitizedUserPrompt: String,
        schemaHintJson: String,
        fallbackJson: () -> String,
    ): SubstrateInferenceResult {
        val mark = TimeSource.Monotonic.markNow()
        val koogPrompt = buildSanitizedKoogPrompt(
            systemPrompt = systemPrompt,
            sanitizedUserPrompt = sanitizedUserPrompt,
            schemaHintJson = schemaHintJson,
        )

        val resolvedKey = apiKey?.trim().orEmpty()
        if (resolvedKey.isEmpty()) {
            return SubstrateInferenceResult(
                rawJson = fallbackJson(),
                usedFallback = true,
                provider = providerName,
                latencyMillis = mark.elapsedNow().inWholeMilliseconds,
            )
        }

        val remoteJsonResult = try {
            withTimeout(timeoutMillis) {
                executeKoogPromptOverOpenAiJsonEndpoint(
                    koogPrompt = koogPrompt,
                    bearerKey = resolvedKey,
                )
            }
        } catch (_: TimeoutCancellationException) {
            null
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) {
                throw cancelled
            }
            null
        } catch (_: Throwable) {
            null
        }

        val latency = mark.elapsedNow().inWholeMilliseconds
        return if (remoteJsonResult != null) {
            SubstrateInferenceResult(
                rawJson = remoteJsonResult,
                usedFallback = false,
                provider = providerName,
                latencyMillis = latency,
            )
        } else {
            SubstrateInferenceResult(
                rawJson = fallbackJson(),
                usedFallback = true,
                provider = providerName,
                latencyMillis = latency,
            )
        }
    }

    private suspend fun executeKoogPromptOverOpenAiJsonEndpoint(
        koogPrompt: Prompt,
        bearerKey: String,
    ): String {
        val wireMessages = koogPrompt.messages.map { message ->
            val role = when (message.role) {
                Message.Role.System -> "system"
                Message.Role.Assistant -> "assistant"
                else -> "user"
            }
            OpenAiWireMessage(
                role = role,
                content = redactor.scrub(message.textContent()),
            )
        }

        val requestPayload = OpenAiChatCompletionRequest(
            model = koogModel.id,
            messages = wireMessages,
            temperature = 0.1,
            responseFormat = OpenAiResponseFormat(type = "json_object"),
        )

        val endpointUrl = "${koogSettings.baseUrl.trimEnd('/')}/${koogSettings.chatCompletionsPath.trimStart('/')}"
        val httpResponse = client.post(endpointUrl) {
            header(HttpHeaders.Authorization, "Bearer $bearerKey")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(requestPayload))
        }

        if (!httpResponse.status.isSuccess()) {
            error("DeepSeek HTTP ${httpResponse.status.value}")
        }

        val rawBody = httpResponse.bodyAsText()
        val decoded = json.decodeFromString<OpenAiChatCompletionResponse>(rawBody)
        val rawAssistantText = decoded.choices.firstOrNull()?.message?.content?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("Empty assistant content from DeepSeek")

        val unwrappedJson = stripOptionalMarkdownFence(rawAssistantText)

        // Append assistant completion onto Koog Prompt transcript and verify structured JSON root
        val completedTranscript = prompt(koogPrompt) {
            assistant(unwrappedJson)
        }
        val assistantPayload = completedTranscript.messages.last().textContent().trim()
        val parsedElement = json.parseToJsonElement(assistantPayload)
        check(parsedElement is JsonObject || parsedElement is JsonArray) {
            "Expected JSON object or array from structured completion"
        }
        return assistantPayload
    }

    override fun close() {
        if (ownsHttpClient) {
            client.close()
        }
    }

    companion object {
        internal fun stripOptionalMarkdownFence(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val withoutOpening = trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .trimStart()
            return withoutOpening.removeSuffix("```").trim()
        }
    }

    @Serializable
    private data class OpenAiChatCompletionRequest(
        val model: String,
        val messages: List<OpenAiWireMessage>,
        val temperature: Double = 0.1,
        @SerialName("response_format")
        val responseFormat: OpenAiResponseFormat = OpenAiResponseFormat(),
    )

    @Serializable
    private data class OpenAiResponseFormat(
        val type: String = "json_object",
    )

    @Serializable
    private data class OpenAiWireMessage(
        val role: String,
        val content: String,
    )

    @Serializable
    private data class OpenAiChatCompletionResponse(
        val choices: List<OpenAiChoice> = emptyList(),
    )

    @Serializable
    private data class OpenAiChoice(
        val message: OpenAiAssistantMessage? = null,
    )

    @Serializable
    private data class OpenAiAssistantMessage(
        val role: String? = null,
        val content: String? = null,
    )
}
