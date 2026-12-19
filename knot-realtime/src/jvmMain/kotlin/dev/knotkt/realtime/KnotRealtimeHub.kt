package dev.knotkt.realtime

import dev.knotkt.contracts.RealtimeFrame
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json

/**
 * Thread-safe Ktor Server WebSocket fan-out hub managing per-user and per-topic sessions
 * with automatic eviction of closed or broken sessions.
 */
class KnotRealtimeHub(
    private val json: Json = KnotRealtimeWire.json,
) {
    private val userSessions = ConcurrentHashMap<String, MutableSet<WebSocketSession>>()
    private val topicSubscribers = ConcurrentHashMap<String, MutableSet<WebSocketSession>>()

    fun registerUserSession(
        userId: String,
        session: WebSocketSession,
    ) {
        require(userId.isNotBlank()) { "userId must not be blank" }
        userSessions.compute(userId) { _, existing ->
            val set = existing ?: ConcurrentHashMap.newKeySet()
            set.add(session)
            set
        }
    }

    fun unregisterUserSession(
        userId: String,
        session: WebSocketSession,
    ) {
        userSessions.computeIfPresent(userId) { _, set ->
            set.remove(session)
            if (set.isEmpty()) null else set
        }
    }

    fun subscribeTopic(
        topic: String,
        session: WebSocketSession,
    ) {
        require(topic.isNotBlank()) { "topic must not be blank" }
        topicSubscribers.compute(topic) { _, existing ->
            val set = existing ?: ConcurrentHashMap.newKeySet()
            set.add(session)
            set
        }
    }

    fun unsubscribeTopic(
        topic: String,
        session: WebSocketSession,
    ) {
        topicSubscribers.computeIfPresent(topic) { _, set ->
            set.remove(session)
            if (set.isEmpty()) null else set
        }
    }

    fun unregisterSessionAll(session: WebSocketSession) {
        for (userId in userSessions.keys.toList()) {
            unregisterUserSession(userId, session)
        }
        for (topic in topicSubscribers.keys.toList()) {
            unsubscribeTopic(topic, session)
        }
    }

    suspend fun broadcastToTopic(
        topic: String,
        frame: RealtimeFrame,
    ): Int {
        val sessionsSnapshot = topicSubscribers[topic]?.toList() ?: return 0
        if (sessionsSnapshot.isEmpty()) return 0
        val encoded = KnotRealtimeWire.encode(frame, json)
        var delivered = 0

        for (session in sessionsSnapshot) {
            if (deliverOrDetermineDead(session, encoded)) {
                delivered += 1
            } else {
                unsubscribeTopic(topic, session)
                evictDeadUserReferences(session)
            }
        }
        return delivered
    }

    suspend fun sendToUser(
        userId: String,
        frame: RealtimeFrame,
    ): Int {
        val sessionsSnapshot = userSessions[userId]?.toList() ?: return 0
        if (sessionsSnapshot.isEmpty()) return 0
        val encoded = KnotRealtimeWire.encode(frame, json)
        var delivered = 0

        for (session in sessionsSnapshot) {
            if (deliverOrDetermineDead(session, encoded)) {
                delivered += 1
            } else {
                unregisterUserSession(userId, session)
                evictDeadTopicReferences(session)
            }
        }
        return delivered
    }

    fun activeUserSessionCount(userId: String): Int =
        userSessions[userId]?.size ?: 0

    fun topicSubscriberCount(topic: String): Int =
        topicSubscribers[topic]?.size ?: 0

    private suspend fun deliverOrDetermineDead(
        session: WebSocketSession,
        encodedPayload: String,
    ): Boolean {
        if (!session.isActive) {
            return false
        }
        return try {
            session.send(Frame.Text(encodedPayload))
            true
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) {
                throw cancelled
            }
            // Target peer session was cancelled/closed, not the caller coroutine
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun evictDeadUserReferences(deadSession: WebSocketSession) {
        for (userId in userSessions.keys.toList()) {
            unregisterUserSession(userId, deadSession)
        }
    }

    private fun evictDeadTopicReferences(deadSession: WebSocketSession) {
        for (topic in topicSubscribers.keys.toList()) {
            unsubscribeTopic(topic, deadSession)
        }
    }
}
