package dev.knotkt.syncdb

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Multiplatform offline-first SQLite substrate powered by [BundledSQLiteDriver].
 *
 * All reads and writes are serialized through a coroutine [Mutex] for safe concurrent access
 * across coroutines and threads, and every state-mutating write bumps [invalidationVersion]
 * so repositories can expose reactive offline-first [Flow] pipelines.
 */
class KnotLocalSqlite(
    private val dbPath: String = ":memory:",
) : AutoCloseable {
    private val mutex = Mutex()
    private val connection: SQLiteConnection = BundledSQLiteDriver().open(dbPath)

    @Volatile
    private var closed: Boolean = false

    private val _invalidationVersion = MutableStateFlow(0L)
    val invalidationVersion: StateFlow<Long> = _invalidationVersion.asStateFlow()

    init {
        initializeSchema()
    }

    private fun initializeSchema() {
        if (dbPath != ":memory:") {
            connection.prepare("PRAGMA journal_mode = WAL").use { it.step() }
        }
        connection.prepare("PRAGMA busy_timeout = 5000").use { it.step() }
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS knot_entity_cache (
                namespace TEXT NOT NULL,
                entity_id TEXT NOT NULL,
                sort_key INTEGER NOT NULL,
                payload_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY(namespace, entity_id)
            )
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE INDEX IF NOT EXISTS idx_knot_entity_cache_ns_sort
            ON knot_entity_cache(namespace, sort_key DESC)
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS knot_pending_outbox (
                client_mutation_id TEXT PRIMARY KEY,
                mutation_kind TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                attempt_count INTEGER NOT NULL DEFAULT 0,
                last_error TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS knot_local_drafts (
                draft_id TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                content TEXT NOT NULL,
                metadata_json TEXT NOT NULL DEFAULT '{}',
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS knot_sync_cursors (
                stream_key TEXT PRIMARY KEY,
                cursor_token TEXT NOT NULL,
                synced_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    fun <T> observeQuery(block: suspend (KnotLocalSqlite) -> T): Flow<T> =
        invalidationVersion.map { block(this) }

    fun observeEntitiesJson(namespace: String, limit: Int = 100): Flow<List<String>> =
        observeQuery { db -> db.listEntitiesJson(namespace = namespace, limit = limit) }

    suspend fun upsertEntity(
        namespace: String,
        entityId: String,
        sortKey: Long,
        payloadJson: String,
        now: Long,
    ) {
        withConnection(mutates = true) { conn ->
            upsertEntityInternal(conn, namespace, entityId, sortKey, payloadJson, now)
        }
    }

    suspend fun putAllEntities(
        namespace: String,
        items: List<Triple<String, Long, String>>,
        replaceNamespace: Boolean = false,
        now: Long,
    ) {
        withConnection(mutates = true) { conn ->
            conn.inImmediateTransaction {
                if (replaceNamespace) {
                    conn.prepare("DELETE FROM knot_entity_cache WHERE namespace = ?").use { stmt ->
                        stmt.bindText(1, namespace)
                        stmt.step()
                    }
                }
                for ((entityId, sortKey, payloadJson) in items) {
                    upsertEntityInternal(conn, namespace, entityId, sortKey, payloadJson, now)
                }
            }
        }
    }

    suspend fun listEntitiesJson(
        namespace: String,
        limit: Int = 100,
    ): List<String> {
        require(limit >= 0) { "limit must be non-negative, got $limit" }
        if (limit == 0) return emptyList()
        return withConnection(mutates = false) { conn ->
            conn.prepare(
                """
                SELECT payload_json
                FROM knot_entity_cache
                WHERE namespace = ?
                ORDER BY sort_key DESC, entity_id ASC
                LIMIT ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, namespace)
                stmt.bindLong(2, limit.toLong())
                val results = ArrayList<String>()
                while (stmt.step()) {
                    results.add(stmt.getText(0))
                }
                results
            }
        }
    }

    suspend fun getEntityJson(
        namespace: String,
        entityId: String,
    ): String? =
        withConnection(mutates = false) { conn ->
            conn.prepare(
                """
                SELECT payload_json
                FROM knot_entity_cache
                WHERE namespace = ? AND entity_id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, namespace)
                stmt.bindText(2, entityId)
                if (stmt.step()) stmt.getText(0) else null
            }
        }

    suspend fun deleteEntity(
        namespace: String,
        entityId: String,
    ) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                "DELETE FROM knot_entity_cache WHERE namespace = ? AND entity_id = ?",
            ).use { stmt ->
                stmt.bindText(1, namespace)
                stmt.bindText(2, entityId)
                stmt.step()
            }
        }
    }

    suspend fun enqueueOutbox(
        clientMutationId: String,
        kind: String,
        payloadJson: String,
        now: Long,
    ) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                """
                INSERT INTO knot_pending_outbox (
                    client_mutation_id,
                    mutation_kind,
                    payload_json,
                    attempt_count,
                    last_error,
                    created_at
                ) VALUES (?, ?, ?, 0, NULL, ?)
                ON CONFLICT(client_mutation_id) DO NOTHING
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, clientMutationId)
                stmt.bindText(2, kind)
                stmt.bindText(3, payloadJson)
                stmt.bindLong(4, now)
                stmt.step()
            }
        }
    }

    suspend fun listPendingOutbox(): List<PendingOutboxRecord> =
        withConnection(mutates = false) { conn ->
            conn.prepare(
                """
                SELECT
                    client_mutation_id,
                    mutation_kind,
                    payload_json,
                    attempt_count,
                    last_error,
                    created_at
                FROM knot_pending_outbox
                ORDER BY created_at ASC, rowid ASC
                """.trimIndent(),
            ).use { stmt ->
                val records = ArrayList<PendingOutboxRecord>()
                while (stmt.step()) {
                    records.add(
                        PendingOutboxRecord(
                            clientMutationId = stmt.getText(0),
                            mutationKind = stmt.getText(1),
                            payloadJson = stmt.getText(2),
                            attemptCount = stmt.getLong(3).toInt(),
                            lastError = if (stmt.isNull(4)) null else stmt.getText(4),
                            createdAt = stmt.getLong(5),
                        ),
                    )
                }
                records
            }
        }

    suspend fun markOutboxFailed(
        clientMutationId: String,
        error: String,
    ) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                """
                UPDATE knot_pending_outbox
                SET attempt_count = attempt_count + 1,
                    last_error = ?
                WHERE client_mutation_id = ?
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, error)
                stmt.bindText(2, clientMutationId)
                stmt.step()
            }
        }
    }

    suspend fun removeOutbox(clientMutationId: String) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                "DELETE FROM knot_pending_outbox WHERE client_mutation_id = ?",
            ).use { stmt ->
                stmt.bindText(1, clientMutationId)
                stmt.step()
            }
        }
    }

    suspend fun saveDraft(draft: LocalDraftRecord) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                """
                INSERT INTO knot_local_drafts (
                    draft_id,
                    category,
                    content,
                    metadata_json,
                    updated_at
                ) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(draft_id) DO UPDATE SET
                    category = excluded.category,
                    content = excluded.content,
                    metadata_json = excluded.metadata_json,
                    updated_at = excluded.updated_at
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, draft.draftId)
                stmt.bindText(2, draft.category)
                stmt.bindText(3, draft.content)
                stmt.bindText(4, draft.metadataJson)
                stmt.bindLong(5, draft.updatedAt)
                stmt.step()
            }
        }
    }

    suspend fun listDrafts(): List<LocalDraftRecord> =
        withConnection(mutates = false) { conn ->
            conn.prepare(
                """
                SELECT draft_id, category, content, metadata_json, updated_at
                FROM knot_local_drafts
                ORDER BY updated_at DESC, draft_id ASC
                """.trimIndent(),
            ).use { stmt ->
                val drafts = ArrayList<LocalDraftRecord>()
                while (stmt.step()) {
                    drafts.add(
                        LocalDraftRecord(
                            draftId = stmt.getText(0),
                            category = stmt.getText(1),
                            content = stmt.getText(2),
                            metadataJson = stmt.getText(3),
                            updatedAt = stmt.getLong(4),
                        ),
                    )
                }
                drafts
            }
        }

    suspend fun deleteDraft(draftId: String) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                "DELETE FROM knot_local_drafts WHERE draft_id = ?",
            ).use { stmt ->
                stmt.bindText(1, draftId)
                stmt.step()
            }
        }
    }

    suspend fun getCursor(streamKey: String): String? =
        withConnection(mutates = false) { conn ->
            conn.prepare(
                "SELECT cursor_token FROM knot_sync_cursors WHERE stream_key = ?",
            ).use { stmt ->
                stmt.bindText(1, streamKey)
                if (stmt.step()) stmt.getText(0) else null
            }
        }

    suspend fun setCursor(
        streamKey: String,
        cursor: String,
        now: Long,
    ) {
        withConnection(mutates = true) { conn ->
            conn.prepare(
                """
                INSERT INTO knot_sync_cursors (stream_key, cursor_token, synced_at)
                VALUES (?, ?, ?)
                ON CONFLICT(stream_key) DO UPDATE SET
                    cursor_token = excluded.cursor_token,
                    synced_at = excluded.synced_at
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindText(1, streamKey)
                stmt.bindText(2, cursor)
                stmt.bindLong(3, now)
                stmt.step()
            }
        }
    }

    override fun close() {
        if (!closed) {
            closed = true
            connection.close()
        }
    }

    private fun upsertEntityInternal(
        conn: SQLiteConnection,
        namespace: String,
        entityId: String,
        sortKey: Long,
        payloadJson: String,
        now: Long,
    ) {
        conn.prepare(
            """
            INSERT INTO knot_entity_cache (
                namespace,
                entity_id,
                sort_key,
                payload_json,
                updated_at
            ) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(namespace, entity_id) DO UPDATE SET
                sort_key = excluded.sort_key,
                payload_json = excluded.payload_json,
                updated_at = excluded.updated_at
            """.trimIndent(),
        ).use { stmt ->
            stmt.bindText(1, namespace)
            stmt.bindText(2, entityId)
            stmt.bindLong(3, sortKey)
            stmt.bindText(4, payloadJson)
            stmt.bindLong(5, now)
            stmt.step()
        }
    }

    private suspend inline fun <T> withConnection(
        mutates: Boolean,
        crossinline block: (SQLiteConnection) -> T,
    ): T {
        val result = mutex.withLock {
            check(!closed) { "KnotLocalSqlite($dbPath) is already closed" }
            block(connection)
        }
        if (mutates) {
            _invalidationVersion.update { current -> current + 1L }
        }
        return result
    }

    private inline fun <T> SQLiteConnection.inImmediateTransaction(block: () -> T): T {
        execSQL("BEGIN IMMEDIATE TRANSACTION")
        return try {
            val value = block()
            execSQL("COMMIT")
            value
        } catch (error: Throwable) {
            runCatching {
                if (inTransaction()) {
                    execSQL("ROLLBACK")
                }
            }
            throw error
        }
    }
}
