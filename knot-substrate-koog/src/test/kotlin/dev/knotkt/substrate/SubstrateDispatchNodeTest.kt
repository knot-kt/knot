package dev.knotkt.substrate

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

class SubstrateDispatchNodeTest {

    @Serializable
    data class CampusSignalPublishedEvent(
        override val eventId: String,
        val postId: String,
        val rawBody: String,
        override val occurredAtEpochMillis: Long,
        override val eventType: String = TYPE,
    ) : SubstrateEvent {
        companion object {
            const val TYPE = "campus.signal.published"
        }
    }

    @Serializable
    data class UnhandledGhostEvent(
        override val eventId: String,
        override val occurredAtEpochMillis: Long,
        override val eventType: String = "campus.ghost.unregistered",
    ) : SubstrateEvent

    @Serializable
    data class SignalMetadataEnrichment(
        val category: String,
        val redactedPreview: String,
        val contactLeakDetected: Boolean,
    )

    @Test
    fun dispatchesEventsThroughJdbcOutboxWithDeterministicDrainNow() = runBlocking {
        val dbName = "knot_dispatch_${UUID.randomUUID().toString().replace("-", "")}"
        val jdbcUrl = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
        val outbox = JdbcOutboxStore(
            connectionProvider = { DriverManager.getConnection(jdbcUrl, "sa", "") },
        )

        val enrichmentsByPostId = ConcurrentHashMap<String, SignalMetadataEnrichment>()

        // Offline/no-key gateway proves zero-UI-intrusion deterministic fallback works out of the box
        DeepSeekKoogGateway(apiKey = null).use { gateway ->
            SubstrateDispatchNode(
                outboxStore = outbox,
                aiGateway = gateway,
                autoStartWorker = false,
            ).use { node ->
                node.register<CampusSignalPublishedEvent>(CampusSignalPublishedEvent.TYPE) { event, ctx ->
                    val hasLeak = ctx.redactor.containsPersonalContactLeak(event.rawBody)
                    val cleanText = ctx.redactor.scrub(event.rawBody)
                    val (enrichment, _) = ctx.ai.inferStructured(
                        json = ctx.json,
                        systemPrompt = "Enrich campus signal invisibly.",
                        userPrompt = cleanText,
                        schemaHint = """{"category":"string","redactedPreview":"string","contactLeakDetected":false}""",
                        fallback = {
                            SignalMetadataEnrichment(
                                category = "TEAM_RECRUIT",
                                redactedPreview = cleanText,
                                contactLeakDetected = hasLeak,
                            )
                        },
                    )
                    enrichmentsByPostId[event.postId] = enrichment
                }

                val persisted = node.publish(
                    CampusSignalPublishedEvent(
                        eventId = "evt-100",
                        postId = "post-100",
                        rawBody = "寻队友参加挑战杯，联系手机13800138000",
                        occurredAtEpochMillis = 1_766_200_000L,
                    ),
                )
                persisted.status shouldBe OutboxStatus.PENDING
                outbox.findById("evt-100")?.status shouldBe OutboxStatus.PENDING

                // Also publish an unregistered event to verify isolation & FAILED transition
                node.publish(
                    UnhandledGhostEvent(
                        eventId = "evt-ghost",
                        occurredAtEpochMillis = 1_766_200_001L,
                    ),
                )

                val processedCount = node.drainNow()
                processedCount shouldBe 1

                outbox.findById("evt-100")?.status shouldBe OutboxStatus.PROCESSED
                outbox.findById("evt-ghost")?.status shouldBe OutboxStatus.FAILED

                val enrichment = enrichmentsByPostId["post-100"]!!
                enrichment.category shouldBe "TEAM_RECRUIT"
                enrichment.contactLeakDetected shouldBe true
                enrichment.redactedPreview shouldBe "寻队友参加挑战杯，联系手机[REDACTED_PHONE]"
            }
        }
    }

    @Test
    fun backgroundWorkerAutomaticallyWakesAndProcessesPublishedEvents() = runBlocking {
        val outbox = InMemoryOutboxStore()
        val processedLatch = CompletableDeferred<String>()

        DeepSeekKoogGateway(apiKey = null).use { gateway ->
            SubstrateDispatchNode(
                outboxStore = outbox,
                aiGateway = gateway,
                autoStartWorker = true,
            ).use { node ->
                node.register<CampusSignalPublishedEvent>(CampusSignalPublishedEvent.TYPE) { event, _ ->
                    processedLatch.complete(event.postId)
                }

                node.publish(
                    CampusSignalPublishedEvent(
                        eventId = "evt-async-1",
                        postId = "post-async-1",
                        rawBody = "Library floor 4 quiet study group",
                        occurredAtEpochMillis = 1_766_300_000L,
                    ),
                )

                withTimeout(3_000L) {
                    processedLatch.await() shouldBe "post-async-1"
                }
                // Drain barrier guarantees markProcessed completed after handler returned
                node.drainNow()
                outbox.listByStatus(OutboxStatus.PROCESSED).map { it.id }.shouldContainExactly("evt-async-1")
            }
        }
    }
}
