package dev.knotkt.syncdb

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import org.h2.jdbcx.JdbcDataSource

class JdbcMigrationRunnerTest {

    private fun createH2DataSource(): JdbcDataSource {
        val dbName = "knot_mig_${UUID.randomUUID().toString().replace("-", "")}"
        return JdbcDataSource().apply {
            setURL("jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
            user = "sa"
            password = ""
        }
    }

    @Test
    fun appliesOrderedMultiStepMigrationsIdempotently() {
        val dataSource = createH2DataSource()
        val runner = JdbcMigrationRunner(dataSource = dataSource, clockEpochMillis = { 1_766_000_000_000L })

        val step2 = JdbcMigrationStep(
            version = 2,
            name = "create_posts_and_seed_default_tag",
            sql = """
                -- Create posts table with foreign key
                CREATE TABLE posts (
                    id VARCHAR(64) PRIMARY KEY,
                    author_id VARCHAR(64) NOT NULL REFERENCES users(id),
                    body TEXT NOT NULL
                );
                INSERT INTO users (id, handle) VALUES ('u_system', 'system;admin');
            """.trimIndent(),
        )
        val step1 = JdbcMigrationStep(
            version = 1,
            name = "create_users_table",
            sql = """
                /* Initial user schema */
                CREATE TABLE users (
                    id VARCHAR(64) PRIMARY KEY,
                    handle VARCHAR(128) NOT NULL
                );
            """.trimIndent(),
        )

        // Intentionally passed out-of-order (step2, step1) to verify version ordering
        val firstRun = runner.migrate(listOf(step2, step1))
        firstRun.shouldContainExactly(1, 2)
        runner.appliedVersions() shouldBe setOf(1, 2)

        // Second run with same steps must be a no-op
        val secondRun = runner.migrate(step1, step2)
        secondRun shouldBe emptyList()

        // Third run with incremental step 3 applies only version 3
        val step3 = JdbcMigrationStep(
            version = 3,
            name = "insert_first_post",
            sql = "INSERT INTO posts (id, author_id, body) VALUES ('p_1', 'u_system', 'Hello; World!')",
        )
        val thirdRun = runner.migrate(step1, step2, step3)
        thirdRun.shouldContainExactly(3)
        runner.appliedVersions() shouldBe setOf(1, 2, 3)

        dataSource.connection.use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT handle FROM users WHERE id = 'u_system'").use { rs ->
                    rs.next() shouldBe true
                    rs.getString(1) shouldBe "system;admin"
                }
                stmt.executeQuery("SELECT body FROM posts WHERE id = 'p_1'").use { rs ->
                    rs.next() shouldBe true
                    rs.getString(1) shouldBe "Hello; World!"
                }
            }
        }
    }

    @Test
    fun rollsBackFailedMigrationStepTransactionally() {
        val dbUrl = "jdbc:h2:mem:knot_rollback_${UUID.randomUUID().toString().replace("-", "")};MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
        val runner = JdbcMigrationRunner(connectionProvider = { DriverManager.getConnection(dbUrl, "sa", "") })

        val step1 = JdbcMigrationStep(
            version = 1,
            name = "create_ledger",
            sql = "CREATE TABLE ledger (id INT PRIMARY KEY, note VARCHAR(64) NOT NULL);",
        )
        val brokenStep2 = JdbcMigrationStep(
            version = 2,
            name = "broken_multi_statement",
            sql = """
                INSERT INTO ledger (id, note) VALUES (1, 'should_rollback');
                INSERT INTO non_existent_table_xyz (id) VALUES (999);
            """.trimIndent(),
        )

        shouldThrow<Exception> {
            runner.migrate(step1, brokenStep2)
        }

        // Step 1 committed, broken Step 2 rolled back completely
        runner.appliedVersions() shouldBe setOf(1)
        DriverManager.getConnection(dbUrl, "sa", "").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT COUNT(*) FROM ledger").use { rs ->
                    rs.next() shouldBe true
                    rs.getInt(1) shouldBe 0
                }
            }
        }
    }

    @Test
    fun idempotencyLedgerDeduplicatesConcurrentlyIsolatesScopesAndEvictsLru() {
        val ledger = IdempotencyLedger(maxSize = 3)
        val computeCount = AtomicInteger(0)

        // Concurrent single-flight deduplication
        val pool = Executors.newFixedThreadPool(8)
        val startGate = CountDownLatch(1)
        try {
            val tasks = (1..16).map {
                Callable {
                    startGate.await()
                    ledger.getOrPut("user-1", "mut-abc") {
                        Thread.sleep(25)
                        val seq = computeCount.incrementAndGet()
                        """{"seq":$seq}"""
                    }
                }
            }
            val futures = tasks.map { pool.submit(it) }
            startGate.countDown()
            val results = futures.map { it.get() }
            results.distinct().shouldContainExactly("""{"seq":1}""")
            computeCount.get() shouldBe 1
        } finally {
            pool.shutdownNow()
        }

        // Different scopeKey with identical clientMutationId must not collide
        val otherUserResponse = ledger.getOrPut("user-2", "mut-abc") { """{"user":2}""" }
        otherUserResponse shouldBe """{"user":2}"""

        // Failed computation is not cached
        shouldThrow<IllegalStateException> {
            ledger.getOrPut("user-1", "mut-fail") { error("transient DB glitch") }
        }
        ledger.getOrPut("user-1", "mut-fail") { """{"recovered":true}""" } shouldBe """{"recovered":true}"""

        // Access ("user-1", "mut-abc") to make it MRU, then insert 4th entry to evict LRU ("user-2", "mut-abc")
        ledger.get("user-1", "mut-abc") shouldBe """{"seq":1}"""
        ledger.getOrPut("user-3", "mut-xyz") { """{"user":3}""" }
        ledger.size() shouldBe 3
        ledger.get("user-2", "mut-abc") shouldBe null
        ledger.get("user-1", "mut-abc") shouldBe """{"seq":1}"""
    }
}
