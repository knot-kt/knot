package dev.knotkt.examples.pulse

import dev.knotkt.contracts.AuthChannel
import dev.knotkt.contracts.AuthMode
import dev.knotkt.contracts.AuthSession
import dev.knotkt.contracts.NodeHealth
import dev.knotkt.contracts.SignInRequest
import dev.knotkt.substrate.OutboxStatus
import dev.knotkt.syncdb.KnotLocalSqlite
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class PulseMinimalProductTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `health endpoint reports pulse-minimal service`() = testApplication {
        val runtime = PulseRuntime(autoStartWorker = false)
        application { configurePulseServer(runtime) }
        val client = createClient { install(ContentNegotiation) { json(json) } }

        val health = client.get("/health").body<NodeHealth>()
        health.status shouldBe "ok"
        health.service shouldBe "pulse-minimal"
        runtime.close()
    }

    @Test
    fun `creator built-in preset sign-in succeeds via KnotAuthService`() = testApplication {
        val runtime = PulseRuntime(autoStartWorker = false)
        application { configurePulseServer(runtime) }
        val client = createClient { install(ContentNegotiation) { json(json) } }

        val response = client.post("/auth/signin") {
            contentType(ContentType.Application.Json)
            setBody(
                SignInRequest(
                    mode = AuthMode.BUILT_IN_PRESET,
                    identifier = PulseBuiltInAccounts.MAKER.identifier,
                    channel = AuthChannel.BUILT_IN,
                    presetId = PulseBuiltInAccounts.MAKER.presetId,
                ),
            )
        }
        response.status shouldBe HttpStatusCode.OK
        val session = response.body<AuthSession>()
        session.displayName shouldBe "KotlinMaker"
        session.isBuiltIn shouldBe true
        runtime.close()
    }

    @Test
    fun `launch creation is idempotent on duplicate clientMutationId`() = testApplication {
        val runtime = PulseRuntime(autoStartWorker = false)
        application { configurePulseServer(runtime) }
        val client = createClient { install(ContentNegotiation) { json(json) } }

        val session = client.post("/auth/signin") {
            contentType(ContentType.Application.Json)
            setBody(
                SignInRequest(
                    mode = AuthMode.BUILT_IN_PRESET,
                    identifier = PulseBuiltInAccounts.MAKER.identifier,
                    channel = AuthChannel.BUILT_IN,
                    presetId = PulseBuiltInAccounts.MAKER.presetId,
                ),
            )
        }.body<AuthSession>()

        val request = CreateLaunchRequest(
            clientMutationId = "mut-pulse-001",
            productName = "SnapNotes",
            tagline = "Fast offline notes built with Kotlin and SQLite",
            changelog = "Added Compose Material 3 Expressive editor",
        )

        val first = client.post("/launches") {
            header(HttpHeaders.Authorization, "Bearer ${session.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body<LaunchPost>()

        val second = client.post("/launches") {
            header(HttpHeaders.Authorization, "Bearer ${session.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body<LaunchPost>()

        first.id shouldBe second.id
        client.get("/launches").body<List<LaunchPost>>() shouldHaveSize 1
        runtime.close()
    }

    @Test
    fun `SubstrateDispatchNode enriches launch tech tags asynchronously via drainNow`() = runTest {
        val runtime = PulseRuntime(autoStartWorker = false)
        val created = runtime.publishLaunch(
            handle = "KotlinMaker",
            ownerId = "builtin-pulse-maker",
            request = CreateLaunchRequest(
                clientMutationId = "mut-tag-1",
                productName = "KtorFlow",
                tagline = "Visual workflow runner with Kotlin, Compose, and Ktor",
                changelog = "Initial AI pipeline integration using SQLite",
            ),
        )
        created.techTags shouldBe emptyList()

        val processed = runtime.dispatchNode.drainNow()
        processed shouldBe 1

        val enriched = runtime.getLaunch(created.id)!!
        enriched.techTags.shouldContainAll("Kotlin", "Compose", "Ktor", "AI", "SQLite")
        runtime.outboxStore.findById("evt-${created.id}")?.status shouldBe OutboxStatus.PROCESSED
        runtime.close()
    }

    @Test
    fun `launch descriptions scrub PII before persistence and dispatch`() = runTest {
        val runtime = PulseRuntime(autoStartWorker = false)
        val created = runtime.publishLaunch(
            handle = "KotlinMaker",
            ownerId = "builtin-pulse-maker",
            request = CreateLaunchRequest(
                clientMutationId = "mut-pii-1",
                productName = "PrivacyDesk",
                tagline = "Reach me at 13812345678 for beta access",
                changelog = "Support email founder@example.com removed from logs",
            ),
        )
        created.tagline shouldNotContain "13812345678"
        created.changelog shouldNotContain "founder@example.com"
        runtime.close()
    }

    @Test
    fun `launches cache cleanly inside KnotLocalSqlite for offline-first reading`() = runTest {
        val db = KnotLocalSqlite(":memory:")
        val post = LaunchPost(
            id = "launch-local-1",
            handle = "KotlinMaker",
            productName = "PulseReader",
            tagline = "Zero-distraction changelog reader",
            changelog = "v1.0 with SQLite sync",
            techTags = listOf("Kotlin", "SQLite"),
            createdAtEpochMillis = 1_766_100_000_000L,
        )
        db.upsertEntity(
            namespace = "pulse_launches",
            entityId = post.id,
            sortKey = post.createdAtEpochMillis,
            payloadJson = json.encodeToString(post),
            now = post.createdAtEpochMillis,
        )
        val cached = db.listEntitiesJson("pulse_launches")
            .map { json.decodeFromString<LaunchPost>(it) }

        cached shouldHaveSize 1
        cached.first().productName shouldBe "PulseReader"
        cached.first().techTags.shouldContainAll("Kotlin", "SQLite")
        db.close()
    }
}
