package dev.knotkt.substrate

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test

class JdbcOutboxStoreTest {

    @Test
    fun persistsClaimsMarksProcessedFailedAndRecoversExpiredLeasesOnH2Postgres() {
        val dbName = "knot_outbox_${UUID.randomUUID().toString().replace("-", "")}"
        val jdbcUrl = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
        val fakeClock = AtomicLong(1_000_000L)

        val store = JdbcOutboxStore(
            connectionProvider = { DriverManager.getConnection(jdbcUrl, "sa", "") },
            leaseTimeoutMillis = 5_000L,
            clockEpochMillis = { fakeClock.get() },
        )

        val e1 = OutboxEventRecord(
            id = "evt-1",
            eventType = "post.published",
            payloadJson = """{"postId":"p1"}""",
            status = OutboxStatus.PENDING,
            attempts = 0,
            createdAtEpochMillis = 100L,
        )
        val e2 = OutboxEventRecord(
            id = "evt-2",
            eventType = "post.published",
            payloadJson = """{"postId":"p2"}""",
            status = OutboxStatus.PENDING,
            attempts = 0,
            createdAtEpochMillis = 200L,
        )

        store.append(e1) shouldBe true
        // Idempotent duplicate insert rejected cleanly
        store.append(e1) shouldBe false
        store.append(e2) shouldBe true

        val claimedFirst = store.claimPendingBatch(limit = 10)
        claimedFirst.map { it.id }.shouldContainExactly("evt-1", "evt-2")
        claimedFirst.map { it.attempts }.shouldContainExactly(1, 1)

        // Immediate second claim sees empty batch while lease is active
        store.claimPendingBatch(limit = 10) shouldBe emptyList()

        store.markProcessed("evt-1")
        store.findById("evt-1")?.status shouldBe OutboxStatus.PROCESSED

        // Advance clock past lease timeout so unacknowledged evt-2 becomes claimable again
        fakeClock.addAndGet(6_000L)
        val reclaimed = store.claimPendingBatch(limit = 10)
        reclaimed shouldHaveSize 1
        reclaimed[0].id shouldBe "evt-2"
        reclaimed[0].attempts shouldBe 2

        store.markFailed("evt-2", reason = "Downstream handler validation error")
        store.findById("evt-2")?.status shouldBe OutboxStatus.FAILED

        store.listByStatus(OutboxStatus.PROCESSED).map { it.id }.shouldContainExactly("evt-1")
        store.listByStatus(OutboxStatus.FAILED).map { it.id }.shouldContainExactly("evt-2")
        store.listByStatus(OutboxStatus.PENDING) shouldBe emptyList()
    }
}
