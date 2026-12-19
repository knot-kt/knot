package dev.knotkt.contracts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NodeHealth(
    val status: String,
    val service: String,
    val version: String = "1.0.0",
    val substrateMode: String = "ready",
)

@Serializable
data class KnotApiError(
    val code: String,
    val message: String,
)

@Serializable
data class CursorPage<T>(
    val items: List<T>,
    val nextCursor: String? = null,
)

@Serializable
data class MutationEnvelope<T>(
    val clientMutationId: String,
    val payload: T,
    val createdAtEpochMillis: Long,
)

@Serializable
enum class AuthChannel {
    PHONE,
    EMAIL,
    BUILT_IN,
}

@Serializable
enum class AuthMode {
    /** Phone or Email + Verification Code (OTP). External SMS/SMTP can be plugged via OtpVerifierPort. */
    OTP_CODE,
    /** Direct Phone or Email account sign-in without external cloud SMS dependency. */
    DIRECT_ACCOUNT,
    /** Built-in preset account shipped inside the client for zero-friction immediate connection. */
    BUILT_IN_PRESET,
}

@Serializable
data class BuiltInAccountSpec(
    val presetId: String,
    val identifier: String,
    val channel: AuthChannel = AuthChannel.BUILT_IN,
    val displayName: String,
    val avatarLabel: String,
    val tagline: String,
)

@Serializable
data class RequestOtpRequest(
    val identifier: String,
    val channel: AuthChannel = AuthChannel.PHONE,
)

@Serializable
data class RequestOtpResponse(
    val identifier: String,
    val channel: AuthChannel,
    val expiresInSeconds: Int,
    val previewCode: String? = null,
)

@Serializable
data class SignInRequest(
    val mode: AuthMode,
    val identifier: String,
    val channel: AuthChannel = AuthChannel.PHONE,
    val secretOrCode: String = "",
    val presetId: String? = null,
)

@Serializable
data class AuthSession(
    val userId: String,
    val accessToken: String,
    val displayName: String,
    val avatarLabel: String = displayName.take(1).ifBlank { "K" },
    val channel: AuthChannel = AuthChannel.PHONE,
    val isBuiltIn: Boolean = false,
    val issuedAtEpochMillis: Long = 0L,
)

@Serializable
enum class MediaKind {
    IMAGE,
    AUDIO,
}

@Serializable
data class MediaDescriptor(
    val objectKey: String,
    val kind: MediaKind,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMillis: Long? = null,
    val caption: String? = null,
)

@Serializable
sealed class RealtimeFrame {
    @Serializable
    @SerialName("event")
    data class EventFrame(
        val topic: String,
        val eventId: String,
        val payloadJson: String,
        val createdAtEpochMillis: Long,
    ) : RealtimeFrame()

    @Serializable
    @SerialName("ack")
    data class AckFrame(
        val clientMutationId: String,
        val serverEntityId: String,
        val acceptedAtEpochMillis: Long,
    ) : RealtimeFrame()

    @Serializable
    @SerialName("ping")
    data class PingFrame(
        val epochMillis: Long,
    ) : RealtimeFrame()
}
