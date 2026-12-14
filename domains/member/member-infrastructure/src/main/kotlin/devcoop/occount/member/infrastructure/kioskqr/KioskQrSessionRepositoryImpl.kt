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

    override fun deleteBySessionId(sessionId: String) {
        kioskQrSessionJpaRepository.deleteById(sessionId)
    }

    override fun deleteExpiredBefore(threshold: Instant) {
        kioskQrSessionJpaRepository.deleteExpiredBefore(threshold)
    }

    private fun KioskQrSession.toEntity() = KioskQrSessionJpaEntity(
        sessionId = sessionId,
        kioskId = kioskId,
        status = status,
        approvedUserId = approvedUserId,
        expiresAt = expiresAt,
        createdAt = createdAt,
    )

    private fun KioskQrSessionJpaEntity.toDomain() = KioskQrSession(
        sessionId = sessionId,
        kioskId = kioskId,
        status = status,
        approvedUserId = approvedUserId,
        expiresAt = expiresAt,
        createdAt = createdAt,
    )
}
