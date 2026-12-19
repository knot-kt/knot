package dev.knotkt.substrate

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

fun interface SubstrateHandler<E : SubstrateEvent> {
    suspend fun handle(event: E, context: SubstrateContext)
}

data class SubstrateContext(
    val ai: SubstrateAiGateway,
    val redactor: PiiRedactor = PiiRedactor,
    val json: Json = SubstrateJson.Default,
)

/**
 * Zero-UI-Intrusion Invisible AI Dispatch Substrate node.
 *
 * Core HTTP/WebSocket handlers call [publish], which synchronously persists the serialized
 * [SubstrateEvent] into [TransactionalOutboxStore] in sub-millisecond time and wakes the
 * asynchronous background worker coroutine. Unit tests can also invoke [drainNow] for
 * deterministic synchronous draining.
 */
class SubstrateDispatchNode(
    private val outboxStore: TransactionalOutboxStore,
    private val aiGateway: SubstrateAiGateway,
    private val redactor: PiiRedactor = PiiRedactor,
    @PublishedApi
    internal val json: Json = SubstrateJson.Default,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val batchSize: Int = 32,
    autoStartWorker: Boolean = true,
) : AutoCloseable {

    private class RegisteredEntry<E : SubstrateEvent>(
        val serializer: KSerializer<E>,
        val handler: SubstrateHandler<E>,
    ) {
        suspend fun decodeAndInvoke(
            payloadJson: String,
            json: Json,
            context: SubstrateContext,
        ) {
            val event = json.decodeFromString(serializer, payloadJson)
            handler.handle(event, context)
        }
    }

    private val context = SubstrateContext(
        ai = aiGateway,
        redactor = redactor,
        json = json,
    )
    private val handlers = ConcurrentHashMap<String, RegisteredEntry<*>>()
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)
    private val drainMutex = Mutex()
    private val workerJob: Job? = if (autoStartWorker) startBackgroundWorker() else null

    fun <E : SubstrateEvent> register(
        eventType: String,
        serializer: KSerializer<E>,
        handler: SubstrateHandler<E>,
    ) {
        require(eventType.isNotBlank()) { "eventType must not be blank" }
        handlers[eventType] = RegisteredEntry(serializer = serializer, handler = handler)
    }

    inline fun <reified E : SubstrateEvent> register(
        eventType: String,
        handler: SubstrateHandler<E>,
    ) {
        register(eventType = eventType, serializer = serializer<E>(), handler = handler)
    }

    fun <E : SubstrateEvent> publish(
        event: E,
        serializer: KSerializer<E>,
    ): OutboxEventRecord {
        val payloadJson = json.encodeToString(serializer, event)
        val record = OutboxEventRecord(
            id = event.eventId,
            eventType = event.eventType,
            payloadJson = payloadJson,
            status = OutboxStatus.PENDING,
            attempts = 0,
            createdAtEpochMillis = event.occurredAtEpochMillis,
        )
        outboxStore.append(record)
        wakeChannel.trySend(Unit)
        return record
    }

    inline fun <reified E : SubstrateEvent> publish(event: E): OutboxEventRecord =
        publish(event = event, serializer = serializer<E>())

    /**
     * Synchronously drains all currently claimable pending outbox events in deterministic FIFO
     * batches. Safe to invoke concurrently alongside the background worker coroutine.
     */
    suspend fun drainNow(): Int =
        drainMutex.withLock {
            var processedCount = 0
            while (currentCoroutineContext().isActive) {
                val batch = outboxStore.claimPendingBatch(limit = batchSize)
                if (batch.isEmpty()) {
                    break
                }
                for (record in batch) {
                    val entry = handlers[record.eventType]
                    if (entry == null) {
                        outboxStore.markFailed(
                            eventId = record.id,
                            reason = "No SubstrateHandler registered for eventType='${record.eventType}'",
                        )
                        continue
                    }
                    try {
                        entry.decodeAndInvoke(
                            payloadJson = record.payloadJson,
                            json = json,
                            context = context,
                        )
                        outboxStore.markProcessed(record.id)
                        processedCount += 1
                    } catch (cancelled: CancellationException) {
                        if (!currentCoroutineContext().isActive) {
                            throw cancelled
                        }
                        outboxStore.markFailed(
                            eventId = record.id,
                            reason = cancelled.message ?: "Handler cancelled",
                        )
                    } catch (error: Throwable) {
                        outboxStore.markFailed(
                            eventId = record.id,
                            reason = error.message ?: error::class.simpleName,
                        )
                    }
                }
            }
            processedCount
        }

    private fun startBackgroundWorker(): Job =
        scope.launch {
            // Drain any pre-existing durable outbox records from prior node runs on startup
            runCatching { drainNow() }
            for (signal in wakeChannel) {
                if (!currentCoroutineContext().isActive) break
                runCatching { drainNow() }
            }
        }

    override fun close() {
        wakeChannel.close()
        workerJob?.cancel()
    }
}
