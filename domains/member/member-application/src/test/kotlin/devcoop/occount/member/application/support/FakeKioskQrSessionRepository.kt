package devcoop.occount.member.application.support

import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import devcoop.occount.member.application.output.KioskQrSessionRepository
import java.time.Instant

class FakeKioskQrSessionRepository(
    initialSessions: List<KioskQrSession> = emptyList(),
) : KioskQrSessionRepository {
    private val sessionsById = linkedMapOf<String, KioskQrSession>().apply {
        initialSessions.forEach { put(it.sessionId, it) }
    }

    override fun save(session: KioskQrSession): KioskQrSession {
        sessionsById[session.sessionId] = session
        return session
    }

    override fun findBySessionId(sessionId: String): KioskQrSession? = sessionsById[sessionId]

    override fun approveIfPending(sessionId: String, userId: Long, now: Instant): Boolean {
        val session = sessionsById[sessionId] ?: return false
        if (session.status != KioskQrSessionStatus.PENDING || now.isAfter(session.expiresAt)) {
            return false
        }
        sessionsById[sessionId] = session.copy(status = KioskQrSessionStatus.APPROVED, approvedUserId = userId)
        return true
    }

    override fun consumeIfApproved(sessionId: String): Boolean {
        val session = sessionsById[sessionId] ?: return false
        if (session.status != KioskQrSessionStatus.APPROVED) {
            return false
        }
        sessionsById.remove(sessionId)
        return true
    }

    override fun deleteIfStale(sessionId: String, now: Instant): Boolean {
        val session = sessionsById[sessionId] ?: return false
        if (!session.isStale(now)) {
            return false
        }
        sessionsById.remove(sessionId)
        return true
    }

    override fun deleteExpiredBefore(threshold: Instant) {
        sessionsById.values.removeIf { it.expiresAt.isBefore(threshold) }
    }

    fun all(): List<KioskQrSession> = sessionsById.values.toList()
}

fun kioskQrSession(
    sessionId: String = "session-1",
    kioskId: String = "1",
    status: KioskQrSessionStatus = KioskQrSessionStatus.PENDING,
    approvedUserId: Long? = null,
    expiresAt: Instant = Instant.now().plusSeconds(KioskQrSession.TTL_SECONDS),
): KioskQrSession = KioskQrSession(
    sessionId = sessionId,
    kioskId = kioskId,
    redemptionSecretDigest = KioskQrSession.digestRedemptionSecret("fixture-secret"),
    status = status,
    approvedUserId = approvedUserId,
    expiresAt = expiresAt,
    createdAt = Instant.now(),
)
