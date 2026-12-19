package dev.knotkt.substrate

import java.sql.Connection
import java.sql.SQLException
import java.util.concurrent.locks.ReentrantLock
import javax.sql.DataSource
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable

@Serializable
enum class OutboxStatus {
    PENDING,
    PROCESSED,
    FAILED,
}

@Serializable
data class OutboxEventRecord(
    val id: String,
    val eventType: String,
    val payloadJson: String,
    val status: OutboxStatus = OutboxStatus.PENDING,
    val attempts: Int = 0,
    val createdAtEpochMillis: Long,
)

interface TransactionalOutboxStore {
    fun append(record: OutboxEventRecord): Boolean

    fun claimPendingBatch(limit: Int = 32): List<OutboxEventRecord>

    fun markProcessed(eventId: String)

    fun markFailed(eventId: String, reason: String? = null)

    fun findById(eventId: String): OutboxEventRecord?

    fun listByStatus(status: OutboxStatus, limit: Int = 100): List<OutboxEventRecord>

    fun enqueue(
        id: String,
        eventType: String,
        payloadJson: String,
        createdAtEpochMillis: Long = System.currentTimeMillis(),
    ): OutboxEventRecord {
        val record = OutboxEventRecord(
            id = id,
            eventType = eventType,
            payloadJson = payloadJson,
            status = OutboxStatus.PENDING,
            attempts = 0,
            createdAtEpochMillis = createdAtEpochMillis,
        )
        append(record)
        return record
    }
}

/**
 * Fast thread-safe in-memory [TransactionalOutboxStore] for lightweight development nodes and tests.
 */
class InMemoryOutboxStore(
    private val leaseTimeoutMillis: Long = 30_000L,
    private val clockEpochMillis: () -> Long = { System.currentTimeMillis() },
) : TransactionalOutboxStore {
    private data class StoredEntry(
        val record: OutboxEventRecord,
        val claimedAtEpochMillis: Long? = null,
        val lastError: String? = null,
    )

    private val lock = ReentrantLock()
    private val entries = LinkedHashMap<String, StoredEntry>()

    override fun append(record: OutboxEventRecord): Boolean =
        lock.withLock {
            if (entries.containsKey(record.id)) {
                false
            } else {
                entries[record.id] = StoredEntry(record = record)
                true
            }
        }

    override fun claimPendingBatch(limit: Int): List<OutboxEventRecord> {
        require(limit >= 0) { "limit must be non-negative, got $limit" }
        if (limit == 0) return emptyList()
        return lock.withLock {
            val now = clockEpochMillis()
            val staleCutoff = now - leaseTimeoutMillis
            val candidates = entries.values
                .asSequence()
                .filter { entry ->
                    entry.record.status == OutboxStatus.PENDING &&
                        (entry.claimedAtEpochMillis == null || entry.claimedAtEpochMillis <= staleCutoff)
                }
                .sortedWith(
                    compareBy<StoredEntry> { it.record.createdAtEpochMillis }
                        .thenBy { it.record.id },
                )
                .take(limit)
                .toList()

            candidates.map { candidate ->
                val updated = candidate.record.copy(attempts = candidate.record.attempts + 1)
                entries[updated.id] = candidate.copy(
                    record = updated,
                    claimedAtEpochMillis = now,
                )
                updated
            }
        }
    }

    override fun markProcessed(eventId: String) {
        lock.withLock {
            val existing = entries[eventId] ?: return
            entries[eventId] = existing.copy(
                record = existing.record.copy(status = OutboxStatus.PROCESSED),
                claimedAtEpochMillis = null,
            )
        }
    }

    override fun markFailed(eventId: String, reason: String?) {
        lock.withLock {
            val existing = entries[eventId] ?: return
            entries[eventId] = existing.copy(
                record = existing.record.copy(status = OutboxStatus.FAILED),
                claimedAtEpochMillis = null,
                lastError = reason,
            )
        }
    }

    override fun findById(eventId: String): OutboxEventRecord? =
        lock.withLock { entries[eventId]?.record }

    override fun listByStatus(status: OutboxStatus, limit: Int): List<OutboxEventRecord> =
        lock.withLock {
            entries.values
                .asSequence()
                .map { it.record }
                .filter { it.status == status }
                .sortedWith(compareBy<OutboxEventRecord> { it.createdAtEpochMillis }.thenBy { it.id })
                .take(limit)
                .toList()
        }
}

/**
 * JDBC-backed [TransactionalOutboxStore] compatible with PostgreSQL and H2 (`MODE=PostgreSQL`).
 * Auto-initializes `knot_outbox_events` and claims pending work batches transactionally.
 */
class JdbcOutboxStore(
    private val connectionProvider: () -> Connection,
    private val leaseTimeoutMillis: Long = 30_000L,
    private val clockEpochMillis: () -> Long = { System.currentTimeMillis() },
) : TransactionalOutboxStore {

    constructor(
        dataSource: DataSource,
        leaseTimeoutMillis: Long = 30_000L,
        clockEpochMillis: () -> Long = { System.currentTimeMillis() },
    ) : this(
        connectionProvider = { dataSource.connection },
        leaseTimeoutMillis = leaseTimeoutMillis,
        clockEpochMillis = clockEpochMillis,
    )

    init {
        initializeSchema()
    }

    private fun initializeSchema() {
        connectionProvider().use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS knot_outbox_events (
                        id VARCHAR(128) PRIMARY KEY,
                        event_type VARCHAR(128) NOT NULL,
                        payload_json TEXT NOT NULL,
                        status VARCHAR(32) NOT NULL,
                        attempts INT NOT NULL DEFAULT 0,
                        last_error TEXT,
                        claimed_at BIGINT,
                        created_at BIGINT NOT NULL
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_knot_outbox_status_created
                    ON knot_outbox_events(status, created_at)
                    """.trimIndent(),
                )
            }
        }
    }

    override fun append(record: OutboxEventRecord): Boolean =
        connectionProvider().use { conn ->
            inTransaction(conn) {
                val alreadyExists = conn.prepareStatement(
                    "SELECT 1 FROM knot_outbox_events WHERE id = ?",
                ).use { ps ->
                    ps.setString(1, record.id)
                    ps.executeQuery().use { rs -> rs.next() }
                }
                if (alreadyExists) {
                    return@inTransaction false
                }
                try {
                    conn.prepareStatement(
                        """
                        INSERT INTO knot_outbox_events (
                            id,
                            event_type,
                            payload_json,
                            status,
                            attempts,
                            last_error,
                            claimed_at,
                            created_at
                        ) VALUES (?, ?, ?, ?, ?, NULL, NULL, ?)
                        """.trimIndent(),
                    ).use { ps ->
                        ps.setString(1, record.id)
                        ps.setString(2, record.eventType)
                        ps.setString(3, record.payloadJson)
                        ps.setString(4, record.status.name)
                        ps.setInt(5, record.attempts)
                        ps.setLong(6, record.createdAtEpochMillis)
                        ps.executeUpdate() == 1
                    }
                } catch (e: SQLException) {
                    if (e.sqlState == "23505") {
                        false
                    } else {
                        throw e
                    }
                }
            }
        }

    override fun claimPendingBatch(limit: Int): List<OutboxEventRecord> {
        require(limit >= 0) { "limit must be non-negative, got $limit" }
        if (limit == 0) return emptyList()

        return connectionProvider().use { conn ->
            inTransaction(conn) {
                val now = clockEpochMillis()
                val staleCutoff = now - leaseTimeoutMillis
                val candidates = ArrayList<OutboxEventRecord>()

                conn.prepareStatement(
                    """
                    SELECT id, event_type, payload_json, status, attempts, created_at
                    FROM knot_outbox_events
                    WHERE status = ?
                      AND (claimed_at IS NULL OR claimed_at <= ?)
                    ORDER BY created_at ASC, id ASC
                    LIMIT ?
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, OutboxStatus.PENDING.name)
                    ps.setLong(2, staleCutoff)
                    ps.setInt(3, limit)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            candidates.add(
                                OutboxEventRecord(
                                    id = rs.getString(1),
                                    eventType = rs.getString(2),
                                    payloadJson = rs.getString(3),
                                    status = OutboxStatus.valueOf(rs.getString(4)),
                                    attempts = rs.getInt(5),
                                    createdAtEpochMillis = rs.getLong(6),
                                ),
                            )
                        }
                    }
                }

                if (candidates.isEmpty()) {
                    return@inTransaction emptyList()
                }

                val claimed = ArrayList<OutboxEventRecord>(candidates.size)
                conn.prepareStatement(
                    """
                    UPDATE knot_outbox_events
                    SET attempts = attempts + 1,
                        claimed_at = ?
                    WHERE id = ?
                      AND status = ?
                      AND (claimed_at IS NULL OR claimed_at <= ?)
                    """.trimIndent(),
                ).use { updatePs ->
                    for (candidate in candidates) {
                        updatePs.setLong(1, now)
                        updatePs.setString(2, candidate.id)
                        updatePs.setString(3, OutboxStatus.PENDING.name)
                        updatePs.setLong(4, staleCutoff)
                        if (updatePs.executeUpdate() == 1) {
                            claimed.add(candidate.copy(attempts = candidate.attempts + 1))
                        }
                    }
                }
                claimed
            }
        }
    }

    override fun markProcessed(eventId: String) {
        connectionProvider().use { conn ->
            conn.prepareStatement(
                """
                UPDATE knot_outbox_events
                SET status = ?,
                    claimed_at = NULL
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, OutboxStatus.PROCESSED.name)
                ps.setString(2, eventId)
                ps.executeUpdate()
            }
        }
    }

    override fun markFailed(eventId: String, reason: String?) {
        connectionProvider().use { conn ->
            conn.prepareStatement(
                """
                UPDATE knot_outbox_events
                SET status = ?,
                    last_error = ?,
                    claimed_at = NULL
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, OutboxStatus.FAILED.name)
                ps.setString(2, reason)
                ps.setString(3, eventId)
                ps.executeUpdate()
            }
        }
    }

    override fun findById(eventId: String): OutboxEventRecord? =
        connectionProvider().use { conn ->
            conn.prepareStatement(
                """
                SELECT id, event_type, payload_json, status, attempts, created_at
                FROM knot_outbox_events
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, eventId)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) {
                        null
                    } else {
                        OutboxEventRecord(
                            id = rs.getString(1),
                            eventType = rs.getString(2),
                            payloadJson = rs.getString(3),
                            status = OutboxStatus.valueOf(rs.getString(4)),
                            attempts = rs.getInt(5),
                            createdAtEpochMillis = rs.getLong(6),
                        )
                    }
                }
            }
        }

    override fun listByStatus(status: OutboxStatus, limit: Int): List<OutboxEventRecord> =
        connectionProvider().use { conn ->
            conn.prepareStatement(
                """
                SELECT id, event_type, payload_json, status, attempts, created_at
                FROM knot_outbox_events
                WHERE status = ?
                ORDER BY created_at ASC, id ASC
                LIMIT ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, status.name)
                ps.setInt(2, limit)
                ps.executeQuery().use { rs ->
                    val rows = ArrayList<OutboxEventRecord>()
                    while (rs.next()) {
                        rows.add(
                            OutboxEventRecord(
                                id = rs.getString(1),
                                eventType = rs.getString(2),
                                payloadJson = rs.getString(3),
                                status = OutboxStatus.valueOf(rs.getString(4)),
                                attempts = rs.getInt(5),
                                createdAtEpochMillis = rs.getLong(6),
                            ),
                        )
                    }
                    rows
                }
            }
        }

    private inline fun <T> inTransaction(
        conn: Connection,
        block: () -> T,
    ): T {
        val previousAutoCommit = conn.autoCommit
        conn.autoCommit = false
        return try {
            val result = block()
            conn.commit()
            result
        } catch (error: Throwable) {
            runCatching { conn.rollback() }
            throw error
        } finally {
            runCatching { conn.autoCommit = previousAutoCommit }
        }
    }
}
