package dev.knotkt.syncdb

import kotlinx.serialization.Serializable

@Serializable
data class CachedEntityRecord(
    val namespace: String,
    val entityId: String,
    val sortKey: Long,
    val payloadJson: String,
    val updatedAt: Long,
)

@Serializable
data class PendingOutboxRecord(
    val clientMutationId: String,
    val mutationKind: String,
    val payloadJson: String,
    val attemptCount: Int = 0,
    val lastError: String? = null,
    val createdAt: Long,
) {
    val kind: String
        get() = mutationKind

    val createdAtEpochMillis: Long
        get() = createdAt
}

@Serializable
data class LocalDraftRecord(
    val draftId: String,
    val category: String,
    val content: String,
    val metadataJson: String = "{}",
    val updatedAt: Long,
) {
    val updatedAtEpochMillis: Long
        get() = updatedAt
}
