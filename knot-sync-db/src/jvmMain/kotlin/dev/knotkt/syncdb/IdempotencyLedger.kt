package dev.knotkt.syncdb

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Thread-safe bounded LRU server-side `clientMutationId -> responseJson` deduplication ledger.
 *
 * Scopes entries by `(scopeKey, clientMutationId)` so distinct users cannot collide, guarantees
 * single-flight execution for concurrent duplicate mutations, and avoids caching failed computations.
 */
class IdempotencyLedger(
    private val maxSize: Int = 4096,
) {
    init {
        require(maxSize > 0) { "maxSize must be positive, got $maxSize" }
    }

    private data class LedgerKey(
        val scopeKey: String,
        val clientMutationId: String,
    )

    private val lock = ReentrantLock()
    private val lruCache = object : LinkedHashMap<LedgerKey, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LedgerKey, String>?): Boolean =
            size > maxSize
    }
    private val inFlight = ConcurrentHashMap<LedgerKey, CompletableFuture<String>>()

    fun get(
        scopeKey: String,
        clientMutationId: String,
    ): String? {
        val key = LedgerKey(scopeKey, clientMutationId)
        return lock.withLock { lruCache[key] }
    }

    fun getOrPut(
        scopeKey: String,
        clientMutationId: String,
        compute: () -> String,
    ): String {
        require(scopeKey.isNotBlank()) { "scopeKey must not be blank" }
        require(clientMutationId.isNotBlank()) { "clientMutationId must not be blank" }

        val key = LedgerKey(scopeKey, clientMutationId)
        lock.withLock {
            lruCache[key]?.let { return it }
        }

        val ownedFuture = CompletableFuture<String>()
        val existingFuture = inFlight.putIfAbsent(key, ownedFuture)
        if (existingFuture != null) {
            return try {
                existingFuture.get()
            } catch (error: ExecutionException) {
                throw (error.cause ?: error)
            }
        }

        return try {
            val existingCached = lock.withLock { lruCache[key] }
            val computed = existingCached ?: compute().also { value ->
                lock.withLock {
                    lruCache[key] = value
                }
            }
            ownedFuture.complete(computed)
            computed
        } catch (error: Throwable) {
            ownedFuture.completeExceptionally(error)
            throw error
        } finally {
            inFlight.remove(key, ownedFuture)
        }
    }

    fun size(): Int = lock.withLock { lruCache.size }

    fun clear() {
        lock.withLock {
            lruCache.clear()
        }
    }
}
