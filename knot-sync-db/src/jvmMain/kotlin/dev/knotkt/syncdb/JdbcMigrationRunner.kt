package dev.knotkt.syncdb

import java.sql.Connection
import javax.sql.DataSource

data class JdbcMigrationStep(
    val version: Int,
    val name: String,
    val sql: String,
) {
    init {
        require(version > 0) { "Migration version must be positive, got $version" }
        require(name.isNotBlank()) { "Migration name must not be blank for version $version" }
        require(sql.isNotBlank()) { "Migration SQL must not be blank for version $version ($name)" }
    }
}

/**
 * Transactional, idempotent server-side JDBC schema migration runner compatible with
 * PostgreSQL and H2 (`MODE=PostgreSQL`).
 */
class JdbcMigrationRunner(
    private val connectionProvider: () -> Connection,
    private val clockEpochMillis: () -> Long = { System.currentTimeMillis() },
) {
    constructor(
        dataSource: DataSource,
        clockEpochMillis: () -> Long = { System.currentTimeMillis() },
    ) : this(
        connectionProvider = { dataSource.connection },
        clockEpochMillis = clockEpochMillis,
    )

    fun migrate(vararg steps: JdbcMigrationStep): List<Int> = migrate(steps.toList())

    fun migrate(steps: List<JdbcMigrationStep>): List<Int> {
        val duplicateVersions = steps
            .groupBy { it.version }
            .filterValues { it.size > 1 }
            .keys
        require(duplicateVersions.isEmpty()) {
            "Duplicate migration versions detected: $duplicateVersions"
        }

        val orderedSteps = steps.sortedBy { it.version }

        return connectionProvider().use { conn ->
            ensureMigrationsTable(conn)
            val alreadyApplied = queryAppliedMigrations(conn)
            val newlyApplied = ArrayList<Int>()

            for (step in orderedSteps) {
                val existingName = alreadyApplied[step.version]
                if (existingName != null) {
                    require(existingName == step.name) {
                        "Migration version ${step.version} already applied with name '$existingName', " +
                            "cannot apply mismatched name '${step.name}'"
                    }
                    continue
                }

                applySingleStepTransactionally(conn, step)
                newlyApplied.add(step.version)
            }
            newlyApplied
        }
    }

    fun appliedVersions(): Set<Int> =
        connectionProvider().use { conn ->
            ensureMigrationsTable(conn)
            queryAppliedMigrations(conn).keys
        }

    private fun ensureMigrationsTable(conn: Connection) {
        conn.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS knot_schema_migrations (
                    version INT PRIMARY KEY,
                    name VARCHAR(255) NOT NULL,
                    applied_at BIGINT NOT NULL
                )
                """.trimIndent(),
            )
        }
    }

    private fun queryAppliedMigrations(conn: Connection): Map<Int, String> {
        conn.createStatement().use { stmt ->
            stmt.executeQuery(
                "SELECT version, name FROM knot_schema_migrations ORDER BY version ASC",
            ).use { rs ->
                val result = LinkedHashMap<Int, String>()
                while (rs.next()) {
                    result[rs.getInt(1)] = rs.getString(2)
                }
                return result
            }
        }
    }

    private fun applySingleStepTransactionally(
        conn: Connection,
        step: JdbcMigrationStep,
    ) {
        val previousAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            val statements = splitSqlStatements(step.sql)
            for (statementSql in statements) {
                conn.createStatement().use { stmt ->
                    stmt.execute(statementSql)
                }
            }
            conn.prepareStatement(
                "INSERT INTO knot_schema_migrations (version, name, applied_at) VALUES (?, ?, ?)",
            ).use { ps ->
                ps.setInt(1, step.version)
                ps.setString(2, step.name)
                ps.setLong(3, clockEpochMillis())
                ps.executeUpdate()
            }
            conn.commit()
        } catch (error: Throwable) {
            runCatching { conn.rollback() }
            throw error
        } finally {
            runCatching { conn.autoCommit = previousAutoCommit }
        }
    }

    companion object {
        /**
         * Splits a migration script into individual SQL statements on top-level semicolons while
         * preserving semicolons inside single/double-quoted literals, dollar-quoted blocks, and comments.
         */
        internal fun splitSqlStatements(script: String): List<String> {
            val statements = ArrayList<String>()
            val current = StringBuilder()
            var i = 0
            var inSingleQuote = false
            var inDoubleQuote = false
            var inLineComment = false
            var inBlockComment = false

            while (i < script.length) {
                val c = script[i]
                val next = if (i + 1 < script.length) script[i + 1] else '\u0000'

                when {
                    inLineComment -> {
                        if (c == '\n') {
                            inLineComment = false
                            current.append(c)
                        }
                        i++
                    }

                    inBlockComment -> {
                        if (c == '*' && next == '/') {
                            inBlockComment = false
                            i += 2
                        } else {
                            i++
                        }
                    }

                    inSingleQuote -> {
                        current.append(c)
                        if (c == '\'' && next == '\'') {
                            current.append(next)
                            i += 2
                        } else {
                            if (c == '\'') inSingleQuote = false
                            i++
                        }
                    }

                    inDoubleQuote -> {
                        current.append(c)
                        if (c == '"') inDoubleQuote = false
                        i++
                    }

                    c == '-' && next == '-' -> {
                        inLineComment = true
                        i += 2
                    }

                    c == '/' && next == '*' -> {
                        inBlockComment = true
                        i += 2
                    }

                    c == '\'' -> {
                        inSingleQuote = true
                        current.append(c)
                        i++
                    }

                    c == '"' -> {
                        inDoubleQuote = true
                        current.append(c)
                        i++
                    }

                    c == ';' -> {
                        val trimmed = current.toString().trim()
                        if (trimmed.isNotEmpty()) {
                            statements.add(trimmed)
                        }
                        current.setLength(0)
                        i++
                    }

                    else -> {
                        current.append(c)
                        i++
                    }
                }
            }

            val trailing = current.toString().trim()
            if (trailing.isNotEmpty()) {
                statements.add(trailing)
            }
            return statements
        }
    }
}
