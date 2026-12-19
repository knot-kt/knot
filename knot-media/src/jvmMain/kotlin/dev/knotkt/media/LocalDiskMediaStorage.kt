package dev.knotkt.media

import dev.knotkt.contracts.MediaDescriptor
import dev.knotkt.contracts.MediaKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class LocalDiskMediaStorage(
    private val rootDir: Path,
) : MediaStoragePort {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Serializable
    private data class SidecarMeta(val descriptor: MediaDescriptor)

    init {
        Files.createDirectories(rootDir)
    }

    override fun put(
        ownerUserId: String,
        kind: MediaKind,
        mimeType: String,
        bytes: ByteArray,
        durationMillis: Long?,
        caption: String?,
    ): MediaDescriptor {
        MediaValidationPolicy.validate(kind, mimeType, bytes.size.toLong())
        val safeOwner = ownerUserId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val ext = mimeType.substringAfter("/", "bin").substringBefore(";").replace(Regex("[^A-Za-z0-9]"), "")
        val fileName = "${safeOwner}_${UUID.randomUUID()}.$ext"
        val subDir = kind.name.lowercase()
        val targetDir = rootDir.resolve(subDir)
        Files.createDirectories(targetDir)
        val objectKey = "$subDir/$fileName"
        val dataPath = rootDir.resolve(objectKey).normalize()
        require(dataPath.startsWith(rootDir.normalize())) { "INVALID_OBJECT_KEY" }

        val descriptor = MediaDescriptor(
            objectKey = objectKey,
            kind = kind,
            mimeType = mimeType.trim().lowercase(),
            sizeBytes = bytes.size.toLong(),
            durationMillis = durationMillis,
            caption = caption,
        )
        Files.write(dataPath, bytes)
        Files.writeString(rootDir.resolve("$objectKey.meta.json"), json.encodeToString(SidecarMeta(descriptor)))
        return descriptor
    }

    override fun get(objectKey: String): StoredMediaPayload? {
        if (objectKey.contains("..")) return null
        val dataPath = rootDir.resolve(objectKey).normalize()
        if (!dataPath.startsWith(rootDir.normalize()) || !Files.exists(dataPath)) return null
        val metaPath = rootDir.resolve("$objectKey.meta.json")
        val bytes = Files.readAllBytes(dataPath)
        val descriptor = if (Files.exists(metaPath)) {
            json.decodeFromString<SidecarMeta>(Files.readString(metaPath)).descriptor
        } else {
            MediaDescriptor(
                objectKey = objectKey,
                kind = if (objectKey.startsWith("audio/")) MediaKind.AUDIO else MediaKind.IMAGE,
                mimeType = if (objectKey.endsWith(".png")) "image/png" else "application/octet-stream",
                sizeBytes = bytes.size.toLong(),
            )
        }
        return StoredMediaPayload(descriptor, bytes)
    }
}
