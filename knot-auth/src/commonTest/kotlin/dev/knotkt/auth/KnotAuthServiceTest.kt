package dev.knotkt.auth

import dev.knotkt.contracts.AuthChannel
import dev.knotkt.contracts.AuthMode
import dev.knotkt.contracts.BuiltInAccountSpec
import dev.knotkt.contracts.RequestOtpRequest
import dev.knotkt.contracts.SignInRequest
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class KnotAuthServiceTest {
    private val preset = BuiltInAccountSpec(
        presetId = "demo-main",
        identifier = "demo@26deg.campus",
        displayName = "松江夜航船",
        avatarLabel = "航",
        tagline = "Built-in account",
    )

    @Test
    fun builtInAccountSignsInImmediatelyAndRevokesCleanly() {
        var now = 1_000_000L
        val auth = KnotAuthService(builtInAccounts = listOf(preset), clock = { now })

        val result = auth.signIn(
            SignInRequest(
                mode = AuthMode.BUILT_IN_PRESET,
                identifier = preset.identifier,
                channel = AuthChannel.BUILT_IN,
                presetId = preset.presetId,
            ),
        )
        val session = (result as KnotAuthResult.Success).value
        session.isBuiltIn shouldBe true
        session.displayName shouldBe "松江夜航船"

        auth.authenticateBearer("Bearer ${session.accessToken}").shouldNotBeNull().userId shouldBe session.userId
        auth.signOut(session.accessToken)
        auth.authenticateBearer(session.accessToken).shouldBeNull()
    }

    @Test
    fun otpAndDirectPhoneOrEmailLoginEnforceAttemptsAndSupportEmail() {
        var now = 5_000_000L
        val auth = KnotAuthService(builtInAccounts = listOf(preset), clock = { now })

        val otpRes = auth.requestOtp(RequestOtpRequest("student@sues.edu.cn", AuthChannel.EMAIL))
        (otpRes as KnotAuthResult.Success).value.previewCode shouldBe "123456"

        val bad = auth.signIn(
            SignInRequest(
                mode = AuthMode.OTP_CODE,
                identifier = "student@sues.edu.cn",
                channel = AuthChannel.EMAIL,
                secretOrCode = "000000",
            ),
        )
        (bad as KnotAuthResult.Failure).code shouldBe "OTP_INVALID"

        val good = auth.signIn(
            SignInRequest(
                mode = AuthMode.OTP_CODE,
                identifier = "student@sues.edu.cn",
                channel = AuthChannel.EMAIL,
                secretOrCode = "123456",
            ),
        )
        (good as KnotAuthResult.Success).value.channel shouldBe AuthChannel.EMAIL

        val direct = auth.signIn(
            SignInRequest(
                mode = AuthMode.DIRECT_ACCOUNT,
                identifier = "13800262026",
                channel = AuthChannel.PHONE,
                secretOrCode = "pass26",
            ),
        )
        (direct as KnotAuthResult.Success).value.displayName shouldBe "同学·2026"
    }
}
