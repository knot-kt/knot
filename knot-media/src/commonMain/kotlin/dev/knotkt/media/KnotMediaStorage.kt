package dev.knotkt.media

import dev.knotkt.contracts.MediaDescriptor
import dev.knotkt.contracts.MediaKind

data class StoredMediaPayload(
    val descriptor: MediaDescriptor,
    val bytes: ByteArray,
)

interface MediaStoragePort {
    fun put(
        ownerUserId: String,
        kind: MediaKind,
        mimeType: String,
        bytes: ByteArray,
        durationMillis: Long? = null,
        caption: String? = null,
    ): MediaDescriptor

    fun get(objectKey: String): StoredMediaPayload?
}

object MediaValidationPolicy {
    const val MAX_IMAGE_BYTES: Long = 10L * 1024L * 1024L
    const val MAX_AUDIO_BYTES: Long = 15L * 1024L * 1024L

    private val allowedImageMimes = setOf("image/jpeg", "image/png", "image/webp")
    private val allowedAudioMimes = setOf("audio/mp4", "audio/aac", "audio/mpeg", "audio/ogg", "audio/3gpp", "audio/wav")

    fun validate(kind: MediaKind, mimeType: String, sizeBytes: Long) {
        require(sizeBytes > 0) { "MEDIA_EMPTY" }
        val normalized = mimeType.trim().lowercase()
        when (kind) {
            MediaKind.IMAGE -> {
                require(normalized in allowedImageMimes) { "UNSUPPORTED_IMAGE_MIME:$normalized" }
                require(sizeBytes <= MAX_IMAGE_BYTES) { "IMAGE_TOO_LARGE" }
            }
            MediaKind.AUDIO -> {
                require(normalized in allowedAudioMimes) { "UNSUPPORTED_AUDIO_MIME:$normalized" }
                require(sizeBytes <= MAX_AUDIO_BYTES) { "AUDIO_TOO_LARGE" }
            }
        }
    }
}

class InMemoryMediaStorage : MediaStoragePort {
    private var seq = 1000L
    private val blobs = mutableMapOf<String, StoredMediaPayload>()

    override fun put(
        ownerUserId: String,
        kind: MediaKind,
        mimeType: String,
        bytes: ByteArray,
        durationMillis: Long?,
        caption: String?,
    ): MediaDescriptor {
        MediaValidationPolicy.validate(kind, mimeType, bytes.size.toLong())
        seq += 1
        val ext = mimeType.substringAfter("/", "bin").substringBefore(";")
        val key = "${kind.name.lowercase()}/${ownerUserId}_$seq.$ext"
        val descriptor = MediaDescriptor(
            objectKey = key,
            kind = kind,
            mimeType = mimeType.trim().lowercase(),
            sizeBytes = bytes.size.toLong(),
            durationMillis = durationMillis,
            caption = caption,
        )
        blobs[key] = StoredMediaPayload(descriptor, bytes.copyOf())
        return descriptor
    }

    override fun get(objectKey: String): StoredMediaPayload? = blobs[objectKey]
}

class MediaPreviewCache(private val maxEntries: Int = 64) {
    private val map = LinkedHashMap<String, ByteArray>()

    fun get(objectKey: String): ByteArray? = map[objectKey]

    fun put(objectKey: String, bytes: ByteArray) {
        if (map.size >= maxEntries && !map.containsKey(objectKey)) {
            val eldest = map.keys.firstOrNull()
            if (eldest != null) map.remove(eldest)
        }
        map[objectKey] = bytes
    }

    fun clear() = map.clear()
}
