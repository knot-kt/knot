package dev.knotkt.realtime

import dev.knotkt.contracts.RealtimeFrame
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.http.HttpHeaders
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets as ServerWebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class KnotRealtimeRoundTripTest {

    @Test
    fun realtimeHubAndClientDeliverEventAndAckFramesRoundTrip() = testApplication {
        val hub = KnotRealtimeHub()
        val observedAuthHeader = CompletableDeferred<String?>()
        val serverRegistered = CompletableDeferred<Unit>()

        application {
            install(ServerWebSockets)
            routing {
                webSocket("/ws/knot") {
                    val authHeader = call.request.headers[HttpHeaders.Authorization]
                    if (!observedAuthHeader.isCompleted) {
                        observedAuthHeader.complete(authHeader)
                    }
                    val userId = authHeader?.removePrefix("Bearer ")?.trim() ?: "anonymous"
                    hub.registerUserSession(userId, this)
                    hub.subscribeTopic("campus:feed", this)
                    if (!serverRegistered.isCompleted) {
                        serverRegistered.complete(Unit)
                    }

                    try {
                        for (incomingFrame in incoming) {
                            if (incomingFrame is Frame.Text) {
                                val decoded = KnotRealtimeWire.decodeOrNull(incomingFrame.readText())
                                if (decoded is RealtimeFrame.EventFrame && decoded.topic == "client:outbox") {
                                    hub.sendToUser(
                                        userId = userId,
                                        frame = RealtimeFrame.AckFrame(
                                            clientMutationId = decoded.eventId,
                                            serverEntityId = "post_srv_777",
                                            acceptedAtEpochMillis = 1_766_100_500L,
                                        ),
                                    )
                                }
                            }
                        }
                    } finally {
                        hub.unregisterSessionAll(this)
                    }
                }
            }
        }

        val wsHttpClient = createClient {
            install(ClientWebSockets)
        }

        val client = KnotRealtimeClient(
            httpClient = wsHttpClient,
            wsUrlProvider = { "ws://localhost/ws/knot" },
            tokenProvider = { "knot_test_user_42" },
            backoffPolicy = ReconnectBackoffPolicy(baseDelayMillis = 25L, maxDelayMillis = 100L),
        )

        val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val receivedAck = CompletableDeferred<RealtimeFrame.AckFrame>()
            val receivedEvent = CompletableDeferred<RealtimeFrame.EventFrame>()

            clientScope.launch {
                receivedAck.complete(client.incomingAcks.first())
            }
            clientScope.launch {
                receivedEvent.complete(client.incomingEvents.first())
            }

            client.connectIn(
                scope = clientScope,
                onConnectedFlush = { sender ->
                    sender.send(
                        RealtimeFrame.EventFrame(
                            topic = "client:outbox",
                            eventId = "mut_client_001",
                            payloadJson = """{"title":"Hello SUES"}""",
                            createdAtEpochMillis = 1_766_100_000L,
                        ),
                    )
                },
            )

            withTimeout(5_000L) {
                client.connectionState.first { it == RealtimeConnectionState.ONLINE } shouldBe RealtimeConnectionState.ONLINE
                serverRegistered.await()
                observedAuthHeader.await() shouldBe "Bearer knot_test_user_42"

                val ack = receivedAck.await()
                ack.clientMutationId shouldBe "mut_client_001"
                ack.serverEntityId shouldBe "post_srv_777"

                val delivered = hub.broadcastToTopic(
                    topic = "campus:feed",
                    frame = RealtimeFrame.EventFrame(
                        topic = "campus:feed",
                        eventId = "evt_feed_99",
                        payloadJson = """{"headline":"Robotics Lab Open Day"}""",
                        createdAtEpochMillis = 1_766_100_999L,
                    ),
                )
                delivered shouldBe 1

                val event = receivedEvent.await()
                event.topic shouldBe "campus:feed"
                event.eventId shouldBe "evt_feed_99"
                event.payloadJson shouldBe """{"headline":"Robotics Lab Open Day"}"""
            }

            client.disconnect()
            client.connectionState.value shouldBe RealtimeConnectionState.DISCONNECTED
        } finally {
            clientScope.cancel()
        }
    }

    @Test
    fun hubEvictsDeadSessionsGracefullyDuringBroadcastAndDirectSend() = testApplication {
        val hub = KnotRealtimeHub()
        val deadJob = Job().apply { cancel() }
        val closedChannel = Channel<Frame>().apply { close() }

        val deadSession = object : WebSocketSession {
            override val coroutineContext: CoroutineContext = deadJob
            override val incoming: ReceiveChannel<Frame> = closedChannel
            override val outgoing: SendChannel<Frame> = closedChannel
            override var masking: Boolean = false
            override var maxFrameSize: Long = Long.MAX_VALUE
            override val extensions: List<io.ktor.websocket.WebSocketExtension<*>> = emptyList()
            override suspend fun flush() = Unit
            @Deprecated("Deprecated in WebSocketSession")
            override fun terminate() = Unit
        }

        hub.registerUserSession("u-dead", deadSession)
        hub.subscribeTopic("room:general", deadSession)
        hub.activeUserSessionCount("u-dead") shouldBe 1
        hub.topicSubscriberCount("room:general") shouldBe 1

        val delivered = hub.broadcastToTopic(
            topic = "room:general",
            frame = RealtimeFrame.PingFrame(epochMillis = 123L),
        )
        delivered shouldBe 0
        hub.topicSubscriberCount("room:general") shouldBe 0
        hub.activeUserSessionCount("u-dead") shouldBe 0
    }
}
