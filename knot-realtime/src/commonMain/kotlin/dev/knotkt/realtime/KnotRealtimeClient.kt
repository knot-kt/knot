package dev.knotkt.realtime

import dev.knotkt.contracts.RealtimeFrame
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class RealtimeConnectionState {
    DISCONNECTED,
    CONNECTING,
    ONLINE,
    RECONNECTING,
}

object KnotRealtimeWire {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encode(frame: RealtimeFrame, serializerJson: Json = json): String =
        serializerJson.encodeToString(RealtimeFrame.serializer(), frame)

    fun decodeOrNull(rawJson: String, serializerJson: Json = json): RealtimeFrame? =
        runCatching {
            serializerJson.decodeFromString(RealtimeFrame.serializer(), rawJson)
        }.getOrNull()
}

interface KnotRealtimeSessionSender {
    suspend fun send(frame: RealtimeFrame)
    suspend fun sendText(rawJson: String)
}

/**
 * Multiplatform Ktor WebSocket realtime client with automatic exponential backoff reconnection,
 * reconnect outbox flush hook, and typed [RealtimeFrame] streams.
 */
class KnotRealtimeClient(
    private val httpClient: HttpClient,
    private val wsUrlProvider: () -> String,
    private val tokenProvider: () -> String?,
    private val backoffPolicy: ReconnectBackoffPolicy = ReconnectBackoffPolicy(),
    private val json: Json = KnotRealtimeWire.json,
) {
    private val _connectionState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
    val connectionState: StateFlow<RealtimeConnectionState> = _connectionState.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<RealtimeFrame.EventFrame>(extraBufferCapacity = 64)
    val incomingEvents: SharedFlow<RealtimeFrame.EventFrame> = _incomingEvents.asSharedFlow()

    private val _incomingAcks = MutableSharedFlow<RealtimeFrame.AckFrame>(extraBufferCapacity = 64)
    val incomingAcks: SharedFlow<RealtimeFrame.AckFrame> = _incomingAcks.asSharedFlow()

    private val _incomingPings = MutableSharedFlow<RealtimeFrame.PingFrame>(extraBufferCapacity = 16)
    val incomingPings: SharedFlow<RealtimeFrame.PingFrame> = _incomingPings.asSharedFlow()

    @Volatile
    private var connectionJob: Job? = null

    @Volatile
    private var activeSession: DefaultClientWebSocketSession? = null

    fun connectIn(
        scope: CoroutineScope,
        onConnectedFlush: suspend (KnotRealtimeSessionSender) -> Unit = {},
    ): Job {
        connectionJob?.cancel()
        val job = scope.launch {
            var reconnectAttempt = 0
            try {
                while (currentCoroutineContext().isActive) {
                    _connectionState.value = if (reconnectAttempt == 0) {
                        RealtimeConnectionState.CONNECTING
                    } else {
                        RealtimeConnectionState.RECONNECTING
                    }

                    val wsUrl = wsUrlProvider()
                    val token = tokenProvider()

                    try {
                        httpClient.webSocket(
                            urlString = wsUrl,
                            request = {
                                if (!token.isNullOrBlank()) {
                                    header(HttpHeaders.Authorization, "Bearer $token")
                                }
                            },
                        ) {
                            val session = this
                            activeSession = session
                            reconnectAttempt = 0
                            _connectionState.value = RealtimeConnectionState.ONLINE

                            val sender = SessionSenderImpl(session)
                            try {
                                coroutineScope {
                                    launch {
                                        onConnectedFlush(sender)
                                    }
                                    for (frame in session.incoming) {
                                        if (frame is Frame.Text) {
                                            dispatchIncomingText(frame.readText())
                                        }
                                    }
                                }
                            } finally {
                                if (activeSession === session) {
                                    activeSession = null
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        if (!currentCoroutineContext().isActive) {
                            throw cancelled
                        }
                    } catch (_: Throwable) {
                        if (!currentCoroutineContext().isActive) {
                            break
                        }
                    }

                    if (!currentCoroutineContext().isActive) {
                        break
                    }

                    val delayMillis = backoffPolicy.delayForAttempt(reconnectAttempt)
                    reconnectAttempt += 1
                    _connectionState.value = RealtimeConnectionState.RECONNECTING
                    delay(delayMillis)
                }
            } finally {
                activeSession = null
                _connectionState.value = RealtimeConnectionState.DISCONNECTED
            }
        }
        connectionJob = job
        return job
    }

    suspend fun send(frame: RealtimeFrame): Boolean {
        val session = activeSession ?: return false
        return runCatching {
            session.send(Frame.Text(KnotRealtimeWire.encode(frame, json)))
            true
        }.getOrElse { error ->
            if (error is CancellationException && !currentCoroutineContext().isActive) {
                throw error
            }
            false
        }
    }

    fun disconnect() {
        val sessionToClose = activeSession
        activeSession = null
        val jobToCancel = connectionJob
        connectionJob = null
        runCatching { sessionToClose?.outgoing?.close() }
        jobToCancel?.cancel()
        _connectionState.value = RealtimeConnectionState.DISCONNECTED
    }

    private suspend fun dispatchIncomingText(rawText: String) {
        when (val decoded = KnotRealtimeWire.decodeOrNull(rawText, json)) {
            is RealtimeFrame.EventFrame -> _incomingEvents.emit(decoded)
            is RealtimeFrame.AckFrame -> _incomingAcks.emit(decoded)
            is RealtimeFrame.PingFrame -> _incomingPings.emit(decoded)
            null -> Unit
        }
    }

    private inner class SessionSenderImpl(
        private val session: DefaultClientWebSocketSession,
    ) : KnotRealtimeSessionSender {
        override suspend fun send(frame: RealtimeFrame) {
            session.send(Frame.Text(KnotRealtimeWire.encode(frame, json)))
        }

        override suspend fun sendText(rawJson: String) {
            session.send(Frame.Text(rawJson))
        }
    }
}
