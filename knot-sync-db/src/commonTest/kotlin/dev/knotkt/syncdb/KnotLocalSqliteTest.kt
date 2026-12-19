package dev.knotkt.syncdb

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class KnotLocalSqliteTest {

    @Test
    fun entityCacheSupportsUpsertBatchReplaceSortAndDelete() = runTest {
        KnotLocalSqlite(":memory:").use { db ->
            db.invalidationVersion.value shouldBe 0L

            db.upsertEntity(
                namespace = "feed",
                entityId = "p1",
                sortKey = 100L,
                payloadJson = """{"id":"p1","title":"First"}""",
                now = 1_000L,
            )
            db.upsertEntity(
                namespace = "feed",
                entityId = "p2",
                sortKey = 200L,
                payloadJson = """{"id":"p2","title":"Second"}""",
                now = 1_100L,
            )
            db.upsertEntity(
                namespace = "feed",
                entityId = "p1",
                sortKey = 300L,
                payloadJson = """{"id":"p1","title":"First Updated"}""",
                now = 1_200L,
            )

            db.listEntitiesJson("feed").shouldContainExactly(
                """{"id":"p1","title":"First Updated"}""",
                """{"id":"p2","title":"Second"}""",
            )
            db.listEntitiesJson("feed", limit = 1).shouldContainExactly(
                """{"id":"p1","title":"First Updated"}""",
            )
            db.getEntityJson("feed", "p2") shouldBe """{"id":"p2","title":"Second"}"""

            // Batch merge without replacing namespace
            db.putAllEntities(
                namespace = "feed",
                items = listOf(
                    Triple("p3", 250L, """{"id":"p3"}"""),
                ),
                replaceNamespace = false,
                now = 1_300L,
            )
            db.listEntitiesJson("feed") shouldHaveSize 3

            // Batch replace entire namespace
            db.putAllEntities(
                namespace = "feed",
                items = listOf(
                    Triple("p10", 500L, """{"id":"p10"}"""),
                    Triple("p11", 400L, """{"id":"p11"}"""),
                ),
                replaceNamespace = true,
                now = 1_400L,
            )
            db.listEntitiesJson("feed").shouldContainExactly(
                """{"id":"p10"}""",
                """{"id":"p11"}""",
            )

            db.deleteEntity("feed", "p10")
            db.listEntitiesJson("feed").shouldContainExactly("""{"id":"p11"}""")
        }
    }

    @Test
    fun pendingOutboxLifecycleHandlesDeduplicationRetriesAndRemoval() = runTest {
        KnotLocalSqlite(":memory:").use { db ->
            db.enqueueOutbox(
                clientMutationId = "mut-1",
                kind = "CREATE_POST",
                payloadJson = """{"body":"hello"}""",
                now = 10_000L,
            )
            // Duplicate clientMutationId must be idempotently ignored
            db.enqueueOutbox(
                clientMutationId = "mut-1",
                kind = "CREATE_POST",
                payloadJson = """{"body":"tampered"}""",
                now = 10_500L,
            )
            db.enqueueOutbox(
                clientMutationId = "mut-2",
                kind = "TOGGLE_REACTION",
                payloadJson = """{"target":"p1"}""",
                now = 11_000L,
            )

            val initial = db.listPendingOutbox()
            initial shouldHaveSize 2
            initial[0].clientMutationId shouldBe "mut-1"
            initial[0].mutationKind shouldBe "CREATE_POST"
            initial[0].payloadJson shouldBe """{"body":"hello"}"""
            initial[0].attemptCount shouldBe 0
            initial[0].lastError shouldBe null
            initial[1].clientMutationId shouldBe "mut-2"

            db.markOutboxFailed("mut-1", "HTTP 503 Service Unavailable")
            db.markOutboxFailed("mut-1", "Socket timeout")

            val afterFailures = db.listPendingOutbox()
            afterFailures[0].attemptCount shouldBe 2
            afterFailures[0].lastError shouldBe "Socket timeout"

            db.removeOutbox("mut-1")
            db.listPendingOutbox().map { it.clientMutationId }.shouldContainExactly("mut-2")
        }
    }

    @Test
    fun draftsAndCursorsPersistUpdateAndDeleteCleanly() = runTest {
        KnotLocalSqlite(":memory:").use { db ->
            db.saveDraft(
                LocalDraftRecord(
                    draftId = "draft-a",
                    category = "TEAM_RECRUIT",
                    content = "Looking for Android Compose teammate",
                    metadataJson = """{"tags":["kotlin","compose"]}""",
                    updatedAt = 2_000L,
                ),
            )
            db.saveDraft(
                LocalDraftRecord(
                    draftId = "draft-b",
                    category = "RESOURCE_NOTE",
                    content = "Linear algebra cheatsheet",
                    updatedAt = 3_000L,
                ),
            )
            // Update draft-a to newer timestamp
            db.saveDraft(
                LocalDraftRecord(
                    draftId = "draft-a",
                    category = "TEAM_RECRUIT",
                    content = "Looking for 2 KMP teammates",
                    metadataJson = """{"tags":["kmp"]}""",
                    updatedAt = 4_000L,
                ),
            )

            val drafts = db.listDrafts()
            drafts.map { it.draftId }.shouldContainExactly("draft-a", "draft-b")
            drafts[0].content shouldBe "Looking for 2 KMP teammates"
            drafts[0].metadataJson shouldBe """{"tags":["kmp"]}"""

            db.deleteDraft("draft-b")
            db.listDrafts().map { it.draftId }.shouldContainExactly("draft-a")

            // Cursors
            db.getCursor("timeline:campus") shouldBe null
            db.setCursor("timeline:campus", "cur_001", now = 5_000L)
            db.getCursor("timeline:campus") shouldBe "cur_001"
            db.setCursor("timeline:campus", "cur_002", now = 6_000L)
            db.getCursor("timeline:campus") shouldBe "cur_002"
        }
    }

    @Test
    fun invalidationVersionDrivesReactiveOfflineFirstFlowsAndConcurrentWrites() = runTest {
        KnotLocalSqlite(":memory:").use { db ->
            val snapshots = ArrayList<List<String>>()
            val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                db.observeEntitiesJson("inbox", limit = 50).take(3).toList(snapshots)
            }

            db.upsertEntity("inbox", "m1", sortKey = 10L, payloadJson = """{"id":"m1"}""", now = 100L)
            db.upsertEntity("inbox", "m2", sortKey = 20L, payloadJson = """{"id":"m2"}""", now = 200L)
            collectorJob.join()

            snapshots shouldHaveSize 3
            snapshots[0] shouldBe emptyList()
            snapshots[1].shouldContainExactly("""{"id":"m1"}""")
            snapshots[2].shouldContainExactly("""{"id":"m2"}""", """{"id":"m1"}""")

            val versionBeforeReads = db.invalidationVersion.value
            db.listEntitiesJson("inbox")
            db.getCursor("missing")
            db.invalidationVersion.value shouldBe versionBeforeReads

            // Concurrent writes guarded by internal Mutex
            val jobs = (1..24).map { idx ->
                async(Dispatchers.Default) {
                    db.upsertEntity(
                        namespace = "concurrent",
                        entityId = "e-$idx",
                        sortKey = idx.toLong(),
                        payloadJson = """{"n":$idx}""",
                        now = 1_000L + idx,
                    )
                }
            }
            jobs.awaitAll()

            db.observeEntitiesJson("concurrent", limit = 50).first() shouldHaveSize 24
            db.invalidationVersion.value shouldBeGreaterThan versionBeforeReads
        }
    }
}
