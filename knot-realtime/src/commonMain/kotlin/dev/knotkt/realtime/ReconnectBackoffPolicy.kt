package dev.knotkt.realtime

/**
 * Pure deterministic exponential backoff calculator for WebSocket reconnection schedules.
 */
class ReconnectBackoffPolicy(
    val baseDelayMillis: Long = 500L,
    val maxDelayMillis: Long = 15_000L,
) {
    init {
        require(baseDelayMillis >= 0L) {
            "baseDelayMillis must be non-negative, got $baseDelayMillis"
        }
        require(maxDelayMillis >= baseDelayMillis) {
            "maxDelayMillis ($maxDelayMillis) must be >= baseDelayMillis ($baseDelayMillis)"
        }
    }

    /**
     * Computes `min(maxDelayMillis, baseDelayMillis * 2^max(0, attempt))` without integer overflow.
     */
    fun delayForAttempt(attempt: Int): Long {
        if (baseDelayMillis == 0L || attempt <= 0) {
            return baseDelayMillis.coerceAtMost(maxDelayMillis)
        }
        var current = baseDelayMillis
        val boundedSteps = attempt.coerceAtMost(62)
        repeat(boundedSteps) {
            if (current >= maxDelayMillis || current > maxDelayMillis / 2L) {
                return maxDelayMillis
            }
            current *= 2L
        }
        return current.coerceAtMost(maxDelayMillis)
    }
}
