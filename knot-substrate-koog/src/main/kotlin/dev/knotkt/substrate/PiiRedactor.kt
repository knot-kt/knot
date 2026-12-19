package dev.knotkt.substrate

/**
 * Mandatory pre-egress privacy scrubber preventing campus personal identifiers,
 * phone numbers, email addresses, student IDs, and bearer/session tokens from ever
 * leaving the server node toward external LLM APIs.
 */
open class PiiRedactor {

    /**
     * Scrubs sensitive tokens, email addresses, 11-digit Mainland China mobile numbers,
     * and 9-12 digit student IDs in deterministic precedence order.
     */
    fun scrub(text: String): String {
        if (text.isEmpty()) return text
        var current = BEARER_TOKEN_REGEX.replace(text, REDACTED_TOKEN)
        current = KNOT_TOKEN_REGEX.replace(current, REDACTED_TOKEN)
        current = EMAIL_REGEX.replace(current, REDACTED_EMAIL)
        current = CN_MOBILE_REGEX.replace(current, REDACTED_PHONE)
        current = STUDENT_ID_REGEX.replace(current, REDACTED_ID)
        return current
    }

    /**
     * Detects whether [text] contains unredacted personal contact coordinates,
     * campus student identifiers, auth tokens, or explicit messaging handles.
     */
    fun containsPersonalContactLeak(text: String): Boolean {
        if (text.isBlank()) return false
        return BEARER_TOKEN_REGEX.containsMatchIn(text) ||
            KNOT_TOKEN_REGEX.containsMatchIn(text) ||
            EMAIL_REGEX.containsMatchIn(text) ||
            CN_MOBILE_REGEX.containsMatchIn(text) ||
            STUDENT_ID_REGEX.containsMatchIn(text) ||
            SOCIAL_HANDLE_LEAK_REGEX.containsMatchIn(text)
    }

    companion object Default : PiiRedactor() {
        const val REDACTED_PHONE = "[REDACTED_PHONE]"
        const val REDACTED_EMAIL = "[REDACTED_EMAIL]"
        const val REDACTED_ID = "[REDACTED_ID]"
        const val REDACTED_TOKEN = "[REDACTED_TOKEN]"

        private val BEARER_TOKEN_REGEX = Regex(
            pattern = """(?i)\bBearer\s+[A-Za-z0-9._~+/=-]{4,}""",
        )

        private val KNOT_TOKEN_REGEX = Regex(
            pattern = """(?<![A-Za-z0-9])knot_[A-Za-z0-9._~+/=-]{4,}""",
        )

        private val EMAIL_REGEX = Regex(
            pattern = """[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""",
        )

        /**
         * Matches 11-digit Mainland China mobile numbers (`1[3-9]\d{9}`), including optional `+86`
         * country prefix and optional single space/hyphen grouping (`138-1234-5678`), while
         * avoiding partial matches inside longer numeric timestamps.
         */
        private val CN_MOBILE_REGEX = Regex(
            pattern = """(?<!\d)(?:\+?86[-\s]?)?1[3-9]\d(?:[-\s]?\d{4}){2}(?!\d)""",
        )

        /**
         * Matches 9-12 digit campus student IDs while leaving 13-digit epoch-millisecond
         * timestamps and shorter numbers (room numbers, years, course codes) untouched.
         */
        private val STUDENT_ID_REGEX = Regex(
            pattern = """(?<!\d)\d{9,12}(?!\d)""",
        )

        private val SOCIAL_HANDLE_LEAK_REGEX = Regex(
            pattern = """(?i)(?:微信号?|vx|v信|wechat|qq号?)\s*[:：=]\s*[A-Za-z0-9_-]{5,24}""",
        )
    }
}
