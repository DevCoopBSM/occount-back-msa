package devcoop.occount.member.infrastructure.kioskqr

import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import devcoop.occount.member.application.output.KioskQrSessionRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class KioskQrSessionRepositoryImpl(
    private val kioskQrSessionJpaRepository: KioskQrSessionJpaRepository,
) : KioskQrSessionRepository {

    override fun save(session: KioskQrSession): KioskQrSession {
        return kioskQrSessionJpaRepository.save(session.toEntity()).toDomain()
    }

    override fun findBySessionId(sessionId: String): KioskQrSession? {
        return kioskQrSessionJpaRepository.findById(sessionId).orElse(null)?.toDomain()
    }

    override fun approveIfPending(sessionId: String, userId: Long, now: Instant): Boolean {
        return kioskQrSessionJpaRepository.approveIfPending(
            sessionId = sessionId,
            userId = userId,
            now = now,
            pending = KioskQrSessionStatus.PENDING,
            approved = KioskQrSessionStatus.APPROVED,
        ) == 1
    }

    override fun consumeIfApproved(sessionId: String): Boolean {
        return kioskQrSessionJpaRepository.deleteIfApproved(
            sessionId = sessionId,
            approved = KioskQrSessionStatus.APPROVED,
        ) == 1
    }

    override fun deleteIfStale(sessionId: String, now: Instant): Boolean {
        return kioskQrSessionJpaRepository.deleteIfStale(
            sessionId = sessionId,
            now = now,
            approvedExpiredBefore = now.minusSeconds(KioskQrSession.APPROVED_REDEEM_GRACE_SECONDS),
            pending = KioskQrSessionStatus.PENDING,
            approved = KioskQrSessionStatus.APPROVED,
        ) == 1
    }

    override fun deleteExpiredBefore(threshold: Instant) {
        kioskQrSessionJpaRepository.deleteExpiredBefore(threshold)
    }

    private fun KioskQrSession.toEntity() = KioskQrSessionJpaEntity(
        sessionId = sessionId,
        kioskId = kioskId,
        redemptionSecretDigest = redemptionSecretDigest,
        status = status,
        approvedUserId = approvedUserId,
        expiresAt = expiresAt,
        createdAt = createdAt,
    )

    private fun KioskQrSessionJpaEntity.toDomain() = KioskQrSession(
        sessionId = sessionId,
        kioskId = kioskId,
        redemptionSecretDigest = redemptionSecretDigest,
        status = status,
        approvedUserId = approvedUserId,
        expiresAt = expiresAt,
        createdAt = createdAt,
    )
}
