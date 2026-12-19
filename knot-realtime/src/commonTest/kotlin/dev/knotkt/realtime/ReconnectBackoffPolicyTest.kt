package dev.knotkt.realtime

import dev.knotkt.contracts.RealtimeFrame
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class ReconnectBackoffPolicyTest {

    @Test
    fun calculatesDeterministicExponentialScheduleAndCapsAtMaxDelay() {
        val policy = ReconnectBackoffPolicy(baseDelayMillis = 500L, maxDelayMillis = 15_000L)

        policy.delayForAttempt(-3) shouldBe 500L
        policy.delayForAttempt(0) shouldBe 500L
        policy.delayForAttempt(1) shouldBe 1_000L
        policy.delayForAttempt(2) shouldBe 2_000L
        policy.delayForAttempt(3) shouldBe 4_000L
        policy.delayForAttempt(4) shouldBe 8_000L
        policy.delayForAttempt(5) shouldBe 15_000L
        policy.delayForAttempt(6) shouldBe 15_000L
        policy.delayForAttempt(Int.MAX_VALUE) shouldBe 15_000L
    }

    @Test
    fun prevents64BitOverflowAndValidatesBounds() {
        val hugePolicy = ReconnectBackoffPolicy(
            baseDelayMillis = Long.MAX_VALUE / 3L,
            maxDelayMillis = Long.MAX_VALUE - 10L,
        )
        hugePolicy.delayForAttempt(1) shouldBe (Long.MAX_VALUE / 3L) * 2L
        hugePolicy.delayForAttempt(2) shouldBe Long.MAX_VALUE - 10L
        hugePolicy.delayForAttempt(500) shouldBe Long.MAX_VALUE - 10L

        val zeroPolicy = ReconnectBackoffPolicy(baseDelayMillis = 0L, maxDelayMillis = 1_000L)
        zeroPolicy.delayForAttempt(0) shouldBe 0L
        zeroPolicy.delayForAttempt(10) shouldBe 0L

        shouldThrow<IllegalArgumentException> {
            ReconnectBackoffPolicy(baseDelayMillis = -1L, maxDelayMillis = 1_000L)
        }
        shouldThrow<IllegalArgumentException> {
            ReconnectBackoffPolicy(baseDelayMillis = 2_000L, maxDelayMillis = 1_000L)
        }
    }

    @Test
    fun wireEncodesAndDecodesAllRealtimeFrameVariants() {
        val event = RealtimeFrame.EventFrame(
            topic = "campus:feed",
            eventId = "evt-1",
            payloadJson = """{"postId":"p1"}""",
            createdAtEpochMillis = 1_766_000_001L,
        )
        val ack = RealtimeFrame.AckFrame(
            clientMutationId = "mut-1",
            serverEntityId = "srv-99",
            acceptedAtEpochMillis = 1_766_000_002L,
        )
        val ping = RealtimeFrame.PingFrame(epochMillis = 1_766_000_003L)

        KnotRealtimeWire.decodeOrNull(KnotRealtimeWire.encode(event)) shouldBe event
        KnotRealtimeWire.decodeOrNull(KnotRealtimeWire.encode(ack)) shouldBe ack
        KnotRealtimeWire.decodeOrNull(KnotRealtimeWire.encode(ping)) shouldBe ping
        KnotRealtimeWire.decodeOrNull("{not-valid-json") shouldBe null
    }
}
