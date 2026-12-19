package dev.knotkt.substrate

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

class DeepSeekKoogGatewayTest {

    @Serializable
    data class TopicSuggestion(
        val tags: List<String>,
        val safeForFeed: Boolean,
    )

    private fun withEphemeralHttpServer(
        handler: (HttpExchange) -> Unit,
        block: suspend (baseUrl: String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/chat/completions") { exchange ->
            handler(exchange)
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            runBlocking {
                block(baseUrl)
            }
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test
    fun fallsBackImmediatelyWithoutNetworkCallWhenApiKeyIsMissing() {
        val requestCounter = AtomicInteger(0)
        withEphemeralHttpServer(
            handler = { exchange ->
                requestCounter.incrementAndGet()
                exchange.sendResponseHeaders(500, -1)
                exchange.close()
            },
        ) { baseUrl ->
            DeepSeekKoogGateway(
                apiKey = "   ",
                baseUrl = baseUrl,
                timeoutMillis = 1_000L,
            ).use { gateway ->
                gateway.isLiveModelConfigured shouldBe false
                val (suggestion, meta) = gateway.inferStructured(
                    json = SubstrateJson.Default,
                    systemPrompt = "Classify campus post tags.",
                    userPrompt = "Looking for robotics teammates",
                    schemaHint = """{"tags":["string"],"safeForFeed":true}""",
                    fallback = { TopicSuggestion(tags = listOf("campus", "general"), safeForFeed = true) },
                )

                meta.usedFallback shouldBe true
                suggestion.tags.shouldContainExactly("campus", "general")
                requestCounter.get() shouldBe 0
            }
        }
    }

    @Test
    fun enforcesWireLevelPiiRedactionAndParsesStructuredJsonOverKoogPrompt() {
        val capturedWireBody = AtomicReference("")
        val capturedAuthHeader = AtomicReference("")

        withEphemeralHttpServer(
            handler = { exchange ->
                capturedAuthHeader.set(exchange.requestHeaders.getFirst("Authorization") ?: "")
                capturedWireBody.set(exchange.requestBody.readBytes().decodeToString())
                val responseJson = """
                    {
                      "id": "chatcmpl-knot-1",
                      "choices": [
                        {
                          "index": 0,
                          "message": {
                            "role": "assistant",
                            "content": "```json\n{\"tags\":[\"robotics\",\"teamup\"],\"safeForFeed\":true}\n```"
                          }
                        }
                      ]
                    }
                """.trimIndent()
                val bytes = responseJson.encodeToByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            },
        ) { baseUrl ->
            DeepSeekKoogGateway(
                apiKey = "sk-test-deepseek-live",
                baseUrl = baseUrl,
                modelId = "deepseek-chat",
                timeoutMillis = 3_000L,
            ).use { gateway ->
                gateway.isLiveModelConfigured shouldBe true
                val (suggestion, meta) = gateway.inferStructured(
                    json = SubstrateJson.Default,
                    systemPrompt = "Operator contact leak@sues.edu.cn must also be scrubbed.",
                    userPrompt = "我是学号021117222，手机13812345678，token=knot_secret_98765，招募机器人竞赛队友！",
                    schemaHint = """{"tags":["string"],"safeForFeed":true}""",
                    fallback = { TopicSuggestion(tags = listOf("fallback"), safeForFeed = true) },
                )

                meta.usedFallback shouldBe false
                suggestion.tags.shouldContainExactly("robotics", "teamup")
                suggestion.safeForFeed shouldBe true

                capturedAuthHeader.get() shouldBe "Bearer sk-test-deepseek-live"
                val wireBody = capturedWireBody.get()
                wireBody shouldContain """"response_format":{"type":"json_object"}"""
                wireBody shouldNotContain "021117222"
                wireBody shouldNotContain "13812345678"
                wireBody shouldNotContain "leak@sues.edu.cn"
                wireBody shouldNotContain "knot_secret_98765"
                wireBody shouldContain PiiRedactor.REDACTED_ID
                wireBody shouldContain PiiRedactor.REDACTED_PHONE
                wireBody shouldContain PiiRedactor.REDACTED_EMAIL
                wireBody shouldContain PiiRedactor.REDACTED_TOKEN
            }
        }
    }

    @Test
    fun fallsBackCleanlyOnMalformedJsonOrSchemaMismatch() {
        val responseContent = AtomicReference("THIS IS NOT JSON")

        withEphemeralHttpServer(
            handler = { exchange ->
                val escaped = responseContent.get().replace("\"", "\\\"")
                val envelope = """{"choices":[{"message":{"role":"assistant","content":"$escaped"}}]}"""
                val bytes = envelope.encodeToByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            },
        ) { baseUrl ->
            DeepSeekKoogGateway(
                apiKey = "sk-test-malformed",
                baseUrl = baseUrl,
                timeoutMillis = 2_000L,
            ).use { gateway ->
                // 1. Non-JSON text falls back inside completeStructuredJson
                val rawResult = gateway.completeStructuredJson(
                    systemPrompt = "Extract tags",
                    sanitizedUserPrompt = "Study group",
                    schemaHintJson = """{"tags":[]}""",
                    fallbackJson = { """{"tags":["fallback-raw"],"safeForFeed":true}""" },
                )
                rawResult.usedFallback shouldBe true
                rawResult.rawJson shouldBe """{"tags":["fallback-raw"],"safeForFeed":true}"""

                // 2. Syntactically valid JSON that violates target Kotlin data class falls back inside inferStructured
                responseContent.set("""{"unexpectedField":42}""")
                val (typed, meta) = gateway.inferStructured(
                    json = SubstrateJson.Default,
                    systemPrompt = "Extract tags",
                    userPrompt = "Study group",
                    schemaHint = """{"tags":["string"],"safeForFeed":true}""",
                    fallback = { TopicSuggestion(tags = listOf("schema-fallback"), safeForFeed = true) },
                )
                meta.usedFallback shouldBe true
                typed.tags.shouldContainExactly("schema-fallback")
            }
        }
    }

    @Test
    fun tripsCircuitBreakerTimeoutAndReturnsFallbackWithoutThrowing() {
        withEphemeralHttpServer(
            handler = { exchange ->
                try {
                    Thread.sleep(650L)
                    val bytes = """{"choices":[{"message":{"content":"{}"}}]}""".encodeToByteArray()
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                } catch (_: Exception) {
                    runCatching { exchange.close() }
                }
            },
        ) { baseUrl ->
            DeepSeekKoogGateway(
                apiKey = "sk-test-timeout",
                baseUrl = baseUrl,
                timeoutMillis = 120L,
            ).use { gateway ->
                val result = gateway.completeStructuredJson(
                    systemPrompt = "Slow model check",
                    sanitizedUserPrompt = "Hello",
                    schemaHintJson = """{"ok":true}""",
                    fallbackJson = { """{"ok":true,"source":"circuit_breaker_fallback"}""" },
                )
                result.usedFallback shouldBe true
                result.rawJson shouldBe """{"ok":true,"source":"circuit_breaker_fallback"}"""
            }
        }
    }
}
