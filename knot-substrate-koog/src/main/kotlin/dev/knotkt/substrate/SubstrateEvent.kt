package dev.knotkt.substrate

import kotlinx.serialization.json.Json

/**
 * Domain event published synchronously to the local transactional outbox for invisible
 * off-critical-path AI enrichment, tagging, matching, or moderation.
 */
interface SubstrateEvent {
    val eventId: String
    val eventType: String
    val occurredAtEpochMillis: Long
}

object SubstrateJson {
    val Default: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}
