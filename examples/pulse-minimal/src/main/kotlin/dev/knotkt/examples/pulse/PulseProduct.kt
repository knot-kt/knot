package dev.knotkt.examples.pulse

import dev.knotkt.auth.KnotAuthResult
import dev.knotkt.auth.KnotAuthService
import dev.knotkt.contracts.AuthChannel
import dev.knotkt.contracts.BuiltInAccountSpec
import dev.knotkt.contracts.KnotApiError
import dev.knotkt.contracts.NodeHealth
import dev.knotkt.contracts.RealtimeFrame
import dev.knotkt.contracts.SignInRequest
import dev.knotkt.realtime.KnotRealtimeHub
import dev.knotkt.substrate.DeepSeekKoogGateway
import dev.knotkt.substrate.InMemoryOutboxStore
import dev.knotkt.substrate.PiiRedactor
import dev.knotkt.substrate.SubstrateAiGateway
import dev.knotkt.substrate.SubstrateContext
import dev.knotkt.substrate.SubstrateDispatchNode
import dev.knotkt.substrate.SubstrateEvent
import dev.knotkt.substrate.SubstrateHandler
import dev.knotkt.substrate.inferStructured
import dev.knotkt.syncdb.IdempotencyLedger
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object PulseBuiltInAccounts {
    val MAKER = BuiltInAccountSpec(
        presetId = "pulse-maker",
        identifier = "maker@pulse.dev",
        channel = AuthChannel.BUILT_IN,
        displayName = "KotlinMaker",
        avatarLabel = "K",
        tagline = "Indie maker shipping Kotlin Multiplatform apps",
    )

    val ALL: List<BuiltInAccountSpec> = listOf(MAKER)
}

@Serializable
data class LaunchPost(
    val id: String,
    val handle: String,
    val productName: String,
    val tagline: String,
    val changelog: String,
    val techTags: List<String> = emptyList(),
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class CreateLaunchRequest(
    val clientMutationId: String = UUID.randomUUID().toString(),
    val productName: String,
    val tagline: String,
    val changelog: String,
)

@Serializable
data class LaunchPublishedEvent(
    override val eventId: String,
    override val occurredAtEpochMillis: Long,
    val launchId: String,
    val productName: String,
    val tagline: String,
    val changelog: String,
) : SubstrateEvent {
    override val eventType: String = EVENT_TYPE

    companion object {
        const val EVENT_TYPE = "pulse.launch.published"
    }
}

@Serializable
data class TechTagSchema(
    val techTags: List<String>,
)

class LaunchTechTaggerHandler(
    private val onTagged: suspend (launchId: String, tags: List<String>) -> Unit,
) : SubstrateHandler<LaunchPublishedEvent> {

    override suspend fun handle(
        event: LaunchPublishedEvent,
        context: SubstrateContext,
    ) {
        val rawText = "${event.productName} ${event.tagline} ${event.changelog}"
        val scrubbed = context.redactor.scrub(rawText)
        val (schema, _) = context.ai.inferStructured<TechTagSchema>(
            json = context.json,
            systemPrompt = "Extract up to 5 concise software tech stack tags for an indie maker product launch.",
            userPrompt = scrubbed,
            schemaHint = """{"techTags":["Kotlin","Compose","Ktor"]}""",
            fallback = { TechTagSchema(techTags = extractDeterministicTechTags(scrubbed)) },
        )
        val normalized = schema.techTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)
        onTagged(event.launchId, normalized)
    }

    companion object {
        private val KNOWN_TAGS = listOf(
            "kotlin" to "Kotlin",
            "compose" to "Compose",
            "ktor" to "Ktor",
            "sqlite" to "SQLite",
            "postgres" to "PostgreSQL",
            "koog" to "Koog",
            "ai" to "AI",
            "llm" to "LLM",
            "kmp" to "KMP",
            "multiplatform" to "KMP",
            "android" to "Android",
        )

        fun extractDeterministicTechTags(text: String): List<String> {
            val lower = text.lowercase()
            val matched = KNOWN_TAGS
                .filter { (keyword, _) -> lower.contains(keyword) }
                .map { (_, label) -> label }
                .distinct()
                .take(5)
            return if (matched.isNotEmpty()) matched else listOf("Indie")
        }
    }
}

class PulseRuntime(
    val authService: KnotAuthService = KnotAuthService(
        builtInAccounts = PulseBuiltInAccounts.ALL,
        clock = { System.currentTimeMillis() },
    ),
    val realtimeHub: KnotRealtimeHub = KnotRealtimeHub(),
    val idempotencyLedger: IdempotencyLedger = IdempotencyLedger(),
    aiGateway: SubstrateAiGateway = DeepSeekKoogGateway(apiKey = null),
    autoStartWorker: Boolean = false,
) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val launchesById = ConcurrentHashMap<String, LaunchPost>()
    private val launchOrder = CopyOnWriteArrayList<String>()

    val outboxStore = InMemoryOutboxStore()
    val dispatchNode = SubstrateDispatchNode(
        outboxStore = outboxStore,
        aiGateway = aiGateway,
        redactor = PiiRedactor,
        autoStartWorker = autoStartWorker,
    )

    init {
        dispatchNode.register(
            eventType = LaunchPublishedEvent.EVENT_TYPE,
            handler = LaunchTechTaggerHandler { launchId, tags ->
                val current = launchesById[launchId] ?: return@LaunchTechTaggerHandler
                val updated = current.copy(techTags = tags)
                launchesById[launchId] = updated
                realtimeHub.broadcastToTopic(
                    topic = "pulse.launches",
                    frame = RealtimeFrame.EventFrame(
                        topic = "pulse.launches",
                        eventId = "tag-$launchId",
                        payloadJson = json.encodeToString(updated),
                        createdAtEpochMillis = System.currentTimeMillis(),
                    ),
                )
            },
        )
    }

    fun listLaunches(): List<LaunchPost> =
        launchOrder.mapNotNull { launchesById[it] }

    fun getLaunch(id: String): LaunchPost? = launchesById[id]

    fun publishLaunch(
        handle: String,
        ownerId: String,
        request: CreateLaunchRequest,
    ): LaunchPost {
        val rawResponse = idempotencyLedger.getOrPut(
            scopeKey = "pulse-launch:$ownerId",
            clientMutationId = request.clientMutationId,
        ) {
            val id = "launch-${UUID.randomUUID().toString().take(8)}"
            val now = System.currentTimeMillis()
            val cleanTagline = PiiRedactor.scrub(request.tagline.trim())
            val cleanChangelog = PiiRedactor.scrub(request.changelog.trim())
            val post = LaunchPost(
                id = id,
                handle = handle,
                productName = request.productName.trim(),
                tagline = cleanTagline,
                changelog = cleanChangelog,
                techTags = emptyList(),
                createdAtEpochMillis = now,
            )
            launchesById[id] = post
            launchOrder.add(0, id)

            dispatchNode.publish(
                LaunchPublishedEvent(
                    eventId = "evt-$id",
                    occurredAtEpochMillis = now,
                    launchId = id,
                    productName = post.productName,
                    tagline = cleanTagline,
                    changelog = cleanChangelog,
                ),
            )
            json.encodeToString(post)
        }
        return json.decodeFromString<LaunchPost>(rawResponse)
    }

    override fun close() {
        dispatchNode.close()
    }
}

fun Application.configurePulseServer(runtime: PulseRuntime = PulseRuntime()) {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    install(ContentNegotiation) {
        json(json)
    }

    routing {
        get("/health") {
            call.respond(
                NodeHealth(
                    status = "ok",
                    service = "pulse-minimal",
                    version = "1.0.0",
                    substrateMode = "ready",
                ),
            )
        }

        post("/auth/signin") {
            val request = call.receive<SignInRequest>()
            when (val result = runtime.authService.signIn(request)) {
                is KnotAuthResult.Success -> call.respond(result.value)
                is KnotAuthResult.Failure -> call.respond(
                    HttpStatusCode.BadRequest,
                    KnotApiError(result.code, result.message),
                )
            }
        }

        get("/launches") {
            call.respond(runtime.listLaunches())
        }

        post("/launches") {
            val session = runtime.authService.authenticateBearer(
                call.request.headers[HttpHeaders.Authorization],
            )
            if (session == null) {
                call.respond(
                    HttpStatusCode.Unauthorized,
                    KnotApiError("UNAUTHORIZED", "Missing or invalid Bearer token"),
                )
                return@post
            }
            val request = call.receive<CreateLaunchRequest>()
            val created = runtime.publishLaunch(
                handle = session.displayName,
                ownerId = session.userId,
                request = request,
            )
            call.respond(HttpStatusCode.Created, created)
        }
    }
}
