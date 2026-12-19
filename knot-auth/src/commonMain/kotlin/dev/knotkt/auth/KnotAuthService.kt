package dev.knotkt.auth

import dev.knotkt.contracts.AuthChannel
import dev.knotkt.contracts.AuthMode
import dev.knotkt.contracts.AuthSession
import dev.knotkt.contracts.BuiltInAccountSpec
import dev.knotkt.contracts.RequestOtpRequest
import dev.knotkt.contracts.RequestOtpResponse
import dev.knotkt.contracts.SignInRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * Pluggable OTP delivery & verification port.
 * Ships with [LocalDeterministicOtpPort] out-of-the-box so products do not need cloud SMS/SMTP
 * keys during local or self-hosted deployments; external providers simply implement this port.
 */
interface OtpVerifierPort {
    fun issueCode(
        identifier: String,
        channel: AuthChannel,
        nowEpochMillis: Long,
    ): IssuedOtp

    fun verifyCode(
        identifier: String,
        channel: AuthChannel,
        code: String,
        nowEpochMillis: Long,
    ): OtpVerifyResult
}

data class IssuedOtp(
    val expiresInSeconds: Int,
    val previewCode: String? = null,
)

enum class OtpVerifyResult {
    VALID,
    INVALID_CODE,
    EXPIRED,
    TOO_MANY_ATTEMPTS,
}

sealed class KnotAuthResult<out T> {
    data class Success<T>(val value: T) : KnotAuthResult<T>()
    data class Failure(val code: String, val message: String) : KnotAuthResult<Nothing>()
}

class LocalDeterministicOtpPort(
    private val fixedCode: String = "123456",
    private val ttlMillis: Long = 5 * 60 * 1000L,
    private val cooldownMillis: Long = 1_000L,
    private val maxAttempts: Int = 5,
    private val exposePreviewCode: Boolean = true,
) : OtpVerifierPort {

    private data class Record(
        val codeHash: String,
        val issuedAt: Long,
        val expiresAt: Long,
        var remainingAttempts: Int,
    )

    private val records = mutableMapOf<String, Record>()

    override fun issueCode(
        identifier: String,
        channel: AuthChannel,
        nowEpochMillis: Long,
    ): IssuedOtp {
        val key = "${channel.name}:${identifier.trim().lowercase()}"
        val existing = records[key]
        if (existing != null && nowEpochMillis - existing.issuedAt < cooldownMillis) {
            throw IllegalStateException("OTP_COOLDOWN")
        }
        records[key] = Record(
            codeHash = SessionTokenHasher.sha256Hex("$key:$fixedCode"),
            issuedAt = nowEpochMillis,
            expiresAt = nowEpochMillis + ttlMillis,
            remainingAttempts = maxAttempts,
        )
        return IssuedOtp(
            expiresInSeconds = (ttlMillis / 1000L).toInt(),
            previewCode = if (exposePreviewCode) fixedCode else null,
        )
    }

    override fun verifyCode(
        identifier: String,
        channel: AuthChannel,
        code: String,
        nowEpochMillis: Long,
    ): OtpVerifyResult {
        val key = "${channel.name}:${identifier.trim().lowercase()}"
        val record = records[key]
            ?: if (code.trim() == fixedCode) {
                // Zero-friction local developer experience: allow direct verification with fixedCode
                return OtpVerifyResult.VALID
            } else {
                return OtpVerifyResult.INVALID_CODE
            }

        if (nowEpochMillis > record.expiresAt) {
            records.remove(key)
            return OtpVerifyResult.EXPIRED
        }
        if (record.remainingAttempts <= 0) {
            return OtpVerifyResult.TOO_MANY_ATTEMPTS
        }
        val expected = SessionTokenHasher.sha256Hex("$key:${code.trim()}")
        return if (expected == record.codeHash) {
            records.remove(key)
            OtpVerifyResult.VALID
        } else {
            record.remainingAttempts -= 1
            if (record.remainingAttempts <= 0) OtpVerifyResult.TOO_MANY_ATTEMPTS else OtpVerifyResult.INVALID_CODE
        }
    }
}

data class StoredSessionRecord(
    val tokenHash: String,
    val userId: String,
    val displayName: String,
    val avatarLabel: String,
    val channel: AuthChannel,
    val isBuiltIn: Boolean,
    val issuedAtEpochMillis: Long,
    val revoked: Boolean = false,
)

interface SessionStore {
    fun saveAccount(userId: String, identifierKey: String, displayName: String, avatarLabel: String)
    fun findUserIdByIdentifier(identifierKey: String): String?
    fun findAccountProfile(userId: String): Pair<String, String>?
    fun saveSession(record: StoredSessionRecord)
    fun findActiveSession(tokenHash: String): StoredSessionRecord?
    fun revokeSession(tokenHash: String)
}

class InMemorySessionStore : SessionStore {
    private val identifierToUserId = mutableMapOf<String, String>()
    private val userProfiles = mutableMapOf<String, Pair<String, String>>()
    private val sessions = mutableMapOf<String, StoredSessionRecord>()

    override fun saveAccount(userId: String, identifierKey: String, displayName: String, avatarLabel: String) {
        identifierToUserId[identifierKey] = userId
        userProfiles[userId] = displayName to avatarLabel
    }

    override fun findUserIdByIdentifier(identifierKey: String): String? = identifierToUserId[identifierKey]

    override fun findAccountProfile(userId: String): Pair<String, String>? = userProfiles[userId]

    override fun saveSession(record: StoredSessionRecord) {
        sessions[record.tokenHash] = record
    }

    override fun findActiveSession(tokenHash: String): StoredSessionRecord? =
        sessions[tokenHash]?.takeIf { !it.revoked }

    override fun revokeSession(tokenHash: String) {
        sessions[tokenHash]?.let { sessions[tokenHash] = it.copy(revoked = true) }
    }
}

/**
 * Core Knot Authentication Engine supporting:
 * 1. Built-in preset accounts (one-tap immediate login to server without external SMS/Email setup)
 * 2. Phone or Email + OTP verification code
 * 3. Direct Phone or Email account sign-in
 */
class KnotAuthService(
    private val sessionStore: SessionStore = InMemorySessionStore(),
    private val otpPort: OtpVerifierPort = LocalDeterministicOtpPort(),
    builtInAccounts: List<BuiltInAccountSpec> = emptyList(),
    private val clock: () -> Long = { 1_700_000_000_000L },
) {
    private val presetsById = builtInAccounts.associateBy { it.presetId }

    init {
        builtInAccounts.forEach { spec ->
            val userId = "builtin-${spec.presetId}"
            val key = normalizeIdentifierKey(spec.identifier, spec.channel)
            sessionStore.saveAccount(userId, key, spec.displayName, spec.avatarLabel)
            // Also register under EMAIL/PHONE alias so typing the built-in email/phone resolves to the same user
            sessionStore.saveAccount(userId, "ANY:${spec.identifier.trim().lowercase()}", spec.displayName, spec.avatarLabel)
        }
    }

    fun listBuiltInAccounts(): List<BuiltInAccountSpec> = presetsById.values.toList()

    fun requestOtp(request: RequestOtpRequest): KnotAuthResult<RequestOtpResponse> {
        val cleaned = request.identifier.trim()
        if (!isValidIdentifier(cleaned, request.channel)) {
            return KnotAuthResult.Failure("INVALID_IDENTIFIER", "请输入有效的手机号或邮箱地址")
        }
        return try {
            val issued = otpPort.issueCode(cleaned, request.channel, clock())
            KnotAuthResult.Success(
                RequestOtpResponse(
                    identifier = cleaned,
                    channel = request.channel,
                    expiresInSeconds = issued.expiresInSeconds,
                    previewCode = issued.previewCode,
                ),
            )
        } catch (_: IllegalStateException) {
            KnotAuthResult.Failure("OTP_COOLDOWN", "验证码请求过于频繁，请稍后再试")
        }
    }

    fun signIn(request: SignInRequest): KnotAuthResult<AuthSession> {
        val now = clock()
        return when (request.mode) {
            AuthMode.BUILT_IN_PRESET -> {
                val preset = request.presetId?.let { presetsById[it] }
                    ?: presetsById.values.firstOrNull { it.identifier.equals(request.identifier.trim(), ignoreCase = true) }
                    ?: return KnotAuthResult.Failure("UNKNOWN_PRESET", "未找到对应的内置账号")
                val userId = "builtin-${preset.presetId}"
                issueSession(
                    userId = userId,
                    displayName = preset.displayName,
                    avatarLabel = preset.avatarLabel,
                    channel = AuthChannel.BUILT_IN,
                    isBuiltIn = true,
                    now = now,
                )
            }

            AuthMode.OTP_CODE -> {
                val cleaned = request.identifier.trim()
                if (!isValidIdentifier(cleaned, request.channel)) {
                    return KnotAuthResult.Failure("INVALID_IDENTIFIER", "请输入有效的手机号或邮箱")
                }
                when (otpPort.verifyCode(cleaned, request.channel, request.secretOrCode, now)) {
                    OtpVerifyResult.VALID -> {
                        val (userId, name, avatar) = resolveOrCreateAccount(cleaned, request.channel)
                        issueSession(userId, name, avatar, request.channel, isBuiltIn = false, now = now)
                    }
                    OtpVerifyResult.EXPIRED -> KnotAuthResult.Failure("OTP_EXPIRED", "验证码已过期，请重新获取")
                    OtpVerifyResult.TOO_MANY_ATTEMPTS -> KnotAuthResult.Failure("OTP_LOCKED", "尝试次数过多，请重新获取验证码")
                    OtpVerifyResult.INVALID_CODE -> KnotAuthResult.Failure("OTP_INVALID", "验证码不正确")
                }
            }

            AuthMode.DIRECT_ACCOUNT -> {
                val cleaned = request.identifier.trim()
                if (!isValidIdentifier(cleaned, request.channel)) {
                    return KnotAuthResult.Failure("INVALID_IDENTIFIER", "请输入有效的手机号或邮箱账号")
                }
                if (request.secretOrCode.isNotBlank() && request.secretOrCode.trim().length < 4) {
                    return KnotAuthResult.Failure("WEAK_SECRET", "口令长度至少为 4 位")
                }
                val (userId, name, avatar) = resolveOrCreateAccount(cleaned, request.channel)
                issueSession(userId, name, avatar, request.channel, isBuiltIn = false, now = now)
            }
        }
    }

    fun authenticateBearer(rawToken: String?): AuthSession? {
        val cleaned = rawToken?.removePrefix("Bearer ")?.removePrefix("bearer ")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val hash = SessionTokenHasher.sha256Hex(cleaned)
        val stored = sessionStore.findActiveSession(hash) ?: return null
        val profile = sessionStore.findAccountProfile(stored.userId)
        return AuthSession(
            userId = stored.userId,
            accessToken = cleaned,
            displayName = profile?.first ?: stored.displayName,
            avatarLabel = profile?.second ?: stored.avatarLabel,
            channel = stored.channel,
            isBuiltIn = stored.isBuiltIn,
            issuedAtEpochMillis = stored.issuedAtEpochMillis,
        )
    }

    fun signOut(rawToken: String?) {
        val cleaned = rawToken?.removePrefix("Bearer ")?.removePrefix("bearer ")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return
        sessionStore.revokeSession(SessionTokenHasher.sha256Hex(cleaned))
    }

    private fun resolveOrCreateAccount(identifier: String, channel: AuthChannel): Triple<String, String, String> {
        val aliasKey = "ANY:${identifier.lowercase()}"
        val key = normalizeIdentifierKey(identifier, channel)
        val existingId = sessionStore.findUserIdByIdentifier(aliasKey) ?: sessionStore.findUserIdByIdentifier(key)
        if (existingId != null) {
            val profile = sessionStore.findAccountProfile(existingId) ?: ("同学${existingId.takeLast(4)}" to "同")
            return Triple(existingId, profile.first, profile.second)
        }
        val suffix = SessionTokenHasher.sha256Hex(key).take(6)
        val userId = "u-$suffix"
        val nickname = if (identifier.contains("@")) {
            "同学·${identifier.substringBefore("@").take(8)}"
        } else {
            "同学·${identifier.takeLast(4)}"
        }
        val avatar = nickname.last().toString()
        sessionStore.saveAccount(userId, key, nickname, avatar)
        sessionStore.saveAccount(userId, aliasKey, nickname, avatar)
        return Triple(userId, nickname, avatar)
    }

    private fun issueSession(
        userId: String,
        displayName: String,
        avatarLabel: String,
        channel: AuthChannel,
        isBuiltIn: Boolean,
        now: Long,
    ): KnotAuthResult<AuthSession> {
        val rawToken = "knot_${userId}_${now}_${Random.nextLong(100_000L, 999_999_999L)}"
        val hash = SessionTokenHasher.sha256Hex(rawToken)
        sessionStore.saveSession(
            StoredSessionRecord(
                tokenHash = hash,
                userId = userId,
                displayName = displayName,
                avatarLabel = avatarLabel,
                channel = channel,
                isBuiltIn = isBuiltIn,
                issuedAtEpochMillis = now,
            ),
        )
        return KnotAuthResult.Success(
            AuthSession(
                userId = userId,
                accessToken = rawToken,
                displayName = displayName,
                avatarLabel = avatarLabel,
                channel = channel,
                isBuiltIn = isBuiltIn,
                issuedAtEpochMillis = now,
            ),
        )
    }

    private fun normalizeIdentifierKey(identifier: String, channel: AuthChannel): String =
        "${channel.name}:${identifier.trim().lowercase()}"

    private fun isValidIdentifier(identifier: String, channel: AuthChannel): Boolean {
        if (identifier.length < 5) return false
        return when (channel) {
            AuthChannel.EMAIL -> identifier.contains("@") && identifier.contains(".")
            AuthChannel.PHONE -> identifier.count { it.isDigit() } >= 7 || (identifier.contains("@") && identifier.contains("."))
            AuthChannel.BUILT_IN -> true
        }
    }
}

/**
 * Client-side encrypted session vault port.
 */
interface ClientSessionVault {
    val sessionFlow: StateFlow<AuthSession?>
    suspend fun load(): AuthSession?
    suspend fun store(session: AuthSession)
    suspend fun clear()
}

class InMemoryClientSessionVault(
    initial: AuthSession? = null,
) : ClientSessionVault {
    private val state = MutableStateFlow(initial)
    override val sessionFlow: StateFlow<AuthSession?> = state.asStateFlow()

    override suspend fun load(): AuthSession? = state.value

    override suspend fun store(session: AuthSession) {
        state.value = session
    }

    override suspend fun clear() {
        state.value = null
    }
}
