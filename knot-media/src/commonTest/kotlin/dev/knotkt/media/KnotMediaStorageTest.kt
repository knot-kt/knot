package dev.knotkt.media

import dev.knotkt.contracts.MediaKind
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class KnotMediaStorageTest {
    @Test
    fun inMemoryStorageValidatesMimeAndRoundTripsBytes() {
        val store = InMemoryMediaStorage()
        val payload = byteArrayOf(1, 2, 3, 4, 5, 6)
        val desc = store.put("u-1", MediaKind.IMAGE, "image/png", payload, caption = "Campus photo")

        val loaded = store.get(desc.objectKey).shouldNotBeNull()
        loaded.descriptor.caption shouldBe "Campus photo"
        loaded.bytes.toList() shouldBe payload.toList()

        shouldThrow<IllegalArgumentException> {
            store.put("u-1", MediaKind.IMAGE, "application/x-msdownload", payload)
        }
    }
}
