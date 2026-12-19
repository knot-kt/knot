package dev.knotkt.substrate

import kotlinx.serialization.json.Json

interface SubstrateAiGateway {
    val providerName: String
    val isLiveModelConfigured: Boolean

    suspend fun completeStructuredJson(
        systemPrompt: String,
        sanitizedUserPrompt: String,
        schemaHintJson: String,
        fallbackJson: () -> String,
    ): SubstrateInferenceResult
}

data class SubstrateInferenceResult(
    val rawJson: String,
    val usedFallback: Boolean,
    val provider: String,
    val latencyMillis: Long,
)

/**
 * Scrubs [userPrompt] through [PiiRedactor], requests structured JSON from [SubstrateAiGateway],
 * and decodes into [T]. If live inference falls back or schema deserialization fails, seamlessly
 * returns [fallback] with `usedFallback = true` so core business flows never fail.
 */
suspend inline fun <reified T> SubstrateAiGateway.inferStructured(
    json: Json = SubstrateJson.Default,
    systemPrompt: String,
    userPrompt: String,
    schemaHint: String,
    crossinline fallback: () -> T,
): Pair<T, SubstrateInferenceResult> {
    val scrubbedUserPrompt = PiiRedactor.scrub(userPrompt)
    val inference = completeStructuredJson(
        systemPrompt = systemPrompt,
        sanitizedUserPrompt = scrubbedUserPrompt,
        schemaHintJson = schemaHint,
        fallbackJson = { json.encodeToString(fallback()) },
    )
    return runCatching {
        json.decodeFromString<T>(inference.rawJson) to inference
    }.getOrElse {
        val fallbackValue = fallback()
        val fallbackEncoded = json.encodeToString(fallbackValue)
        fallbackValue to inference.copy(
            rawJson = fallbackEncoded,
            usedFallback = true,
        )
    }
}
