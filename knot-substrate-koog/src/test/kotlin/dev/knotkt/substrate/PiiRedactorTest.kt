package dev.knotkt.substrate

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlin.test.Test

class PiiRedactorTest {

    @Test
    fun scrubsPhonesEmailsStudentIdsAndTokensInPrecedenceOrder() {
        val raw = """
            同学你好，我的学号是021117222（队友学号202610098712），
            手机号13812345678，备用电话 +86 159-8765-4321，
            邮箱 021117222@sues.edu.cn，
            调试凭证 Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.1234567890
            以及会话 knot_sess_13900001111_xyz。
            活动时间 2026 年，教室 302，时间戳 1766147585123。
        """.trimIndent()

        val scrubbed = PiiRedactor.scrub(raw)

        scrubbed shouldNotContain "021117222"
        scrubbed shouldNotContain "202610098712"
        scrubbed shouldNotContain "13812345678"
        scrubbed shouldNotContain "159-8765-4321"
        scrubbed shouldNotContain "sues.edu.cn"
        scrubbed shouldNotContain "eyJhbGciOiJIUzI1NiJ9"
        scrubbed shouldNotContain "knot_sess_"

        scrubbed shouldContain PiiRedactor.REDACTED_ID
        scrubbed shouldContain PiiRedactor.REDACTED_PHONE
        scrubbed shouldContain PiiRedactor.REDACTED_EMAIL
        scrubbed shouldContain PiiRedactor.REDACTED_TOKEN

        // Non-PII numbers (4-digit year, 3-digit room, 13-digit epoch millis) remain intact
        scrubbed shouldContain "2026"
        scrubbed shouldContain "302"
        scrubbed shouldContain "1766147585123"

        // Scrubbed output no longer triggers leak detector
        PiiRedactor.containsPersonalContactLeak(scrubbed) shouldBe false
    }

    @Test
    fun detectsPersonalContactLeaksAccurately() {
        PiiRedactor.containsPersonalContactLeak("Looking for 2 KMP teammates in Room 405 at 14:30") shouldBe false
        PiiRedactor.containsPersonalContactLeak("Call me at 13911223344 after class") shouldBe true
        PiiRedactor.containsPersonalContactLeak("Send slides to student@sues.edu.cn") shouldBe true
        PiiRedactor.containsPersonalContactLeak("My student ID is 021117222") shouldBe true
        PiiRedactor.containsPersonalContactLeak("Token knot_live_abcdef12345") shouldBe true
        PiiRedactor.containsPersonalContactLeak("感兴趣加 vx: sues_maker_26") shouldBe true
    }
}
