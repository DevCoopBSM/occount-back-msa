package devcoop.occount.member.application.usecase.kioskqr

import devcoop.occount.member.application.exception.KioskQrInvalidKioskIdException
import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.output.KioskQrSessionRepository
import org.springframework.stereotype.Service
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64

/**
 * 키오스크 QR 로그인 1단계: 키오스크에 묶인 짧은 수명의 세션을 발급한다.
 * 만료 정리 delete와 신규 insert는 원자성이 필요 없어 트랜잭션을 두지 않는다(저장소 규칙).
 */
@Service
class CreateKioskQrSessionUseCase(
    private val kioskQrSessionRepository: KioskQrSessionRepository,
) {
    private val secureRandom = SecureRandom()

    fun create(kioskId: String): KioskQrSessionIssued {
        if (!KioskQrSession.isValidKioskId(kioskId)) {
            throw KioskQrInvalidKioskIdException()
        }
        val now = Instant.now()
        // 만료 직후 조회에는 EXPIRED를 돌려줄 수 있도록 여유를 두고 오래된 세션만 정리한다.
        kioskQrSessionRepository.deleteExpiredBefore(now.minusSeconds(CLEANUP_RETENTION_SECONDS))

        val redemptionSecret = generateRandomValue()
        val session = kioskQrSessionRepository.save(
            KioskQrSession.issue(
                sessionId = generateRandomValue(),
                kioskId = kioskId,
                redemptionSecretDigest = KioskQrSession.digestRedemptionSecret(redemptionSecret),
                now = now,
            ),
        )
        return KioskQrSessionIssued(session.sessionId, redemptionSecret, session.expiresAt)
    }

    private fun generateRandomValue(): String {
        val bytes = ByteArray(RANDOM_BYTE_LENGTH)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        // 256bit 난수 (UUID v4의 122bit보다 강함)
        private const val RANDOM_BYTE_LENGTH = 32
        private const val CLEANUP_RETENTION_SECONDS = 5 * 60L
    }
}

class KioskQrSessionIssued(
    val sessionId: String,
    val redemptionSecret: String,
    val expiresAt: Instant,
)
