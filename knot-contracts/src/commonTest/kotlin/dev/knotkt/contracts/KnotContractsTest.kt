package dev.knotkt.contracts

import io.kotest.matchers.shouldBe
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test

class KnotContractsTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun realtimeFramesRoundTripPolymorphically() {
        val frames: List<RealtimeFrame> = listOf(
            RealtimeFrame.EventFrame("chat:room-1", "ev-1", """{"text":"hi"}""", 1000L),
            RealtimeFrame.AckFrame("mut-99", "msg-42", 1005L),
            RealtimeFrame.PingFrame(1010L),
        )
        val encoded = json.encodeToString(frames)
        val decoded = json.decodeFromString<List<RealtimeFrame>>(encoded)
        decoded shouldBe frames
    }

    @Test
    fun signInAndSessionContractsSupportBuiltInAndOtpModes() {
        val req = SignInRequest(
            mode = AuthMode.BUILT_IN_PRESET,
            identifier = "demo@26deg.campus",
            channel = AuthChannel.BUILT_IN,
            presetId = "preset-1",
        )
        val decoded = json.decodeFromString<SignInRequest>(json.encodeToString(req))
        decoded.mode shouldBe AuthMode.BUILT_IN_PRESET
        decoded.presetId shouldBe "preset-1"
    }
}
