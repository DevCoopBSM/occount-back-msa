package devcoop.occount.member.application.usecase.kioskqr

import devcoop.occount.member.application.exception.KioskQrSessionNotFoundException
import devcoop.occount.member.application.exception.UserNotFoundException
import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import devcoop.occount.member.application.output.KioskQrSessionRepository
import devcoop.occount.member.application.output.TokenGenerator
import devcoop.occount.member.application.output.UserRepository
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * 키오스크 QR 로그인 2단계: 키오스크가 1초 간격으로 세션 상태를 조회한다.
 * 승인된 세션은 조회 시점에 소모되며, 이때 한 번만 키오스크 토큰을 내려준다.
 */
@Service
class PollKioskQrSessionUseCase(
    private val kioskQrSessionRepository: KioskQrSessionRepository,
    private val userRepository: UserRepository,
    private val tokenGenerator: TokenGenerator,
) {
    fun poll(kioskId: String, sessionId: String, redemptionSecret: String): KioskQrSessionPollResult {
        val session = findAuthorized(kioskId, sessionId, redemptionSecret)

        val now = Instant.now()
        if (session.isRedeemable(now)) {
            return redeem(session)
        }

        if (session.isStale(now)) {
            if (kioskQrSessionRepository.deleteIfStale(sessionId, now)) {
                return KioskQrSessionPollResult(status = KioskQrSessionStatus.EXPIRED)
            }
            // 만료로 판단한 직후 승인이 끼어들어 삭제되지 않았다면 최신 상태로 한 번 더 판단한다.
            val latest = findAuthorized(kioskId, sessionId, redemptionSecret)
            if (latest.isRedeemable(now)) {
                return redeem(latest)
            }
        }

        return KioskQrSessionPollResult(status = KioskQrSessionStatus.PENDING)
    }

    private fun findAuthorized(kioskId: String, sessionId: String, redemptionSecret: String): KioskQrSession =
        kioskQrSessionRepository.findBySessionId(sessionId)
            ?.takeIf { it.isIssuedBy(kioskId) && it.acceptsRedemptionSecret(redemptionSecret) }
            ?: throw KioskQrSessionNotFoundException()

    private fun redeem(session: KioskQrSession): KioskQrSessionPollResult {
        val user = userRepository.findById(requireNotNull(session.approvedUserId))
            ?: throw UserNotFoundException()
        val token = tokenGenerator.createKioskToken(user.getId(), user.getRole().name)
        // 동시 조회 중 소모에 성공한 한 요청만 토큰을 받는다.
        if (!kioskQrSessionRepository.consumeIfApproved(session.sessionId)) {
            throw KioskQrSessionNotFoundException()
        }
        return KioskQrSessionPollResult(
            status = KioskQrSessionStatus.APPROVED,
            kioskToken = token,
        )
    }
}

data class KioskQrSessionPollResult(
    val status: KioskQrSessionStatus,
    val kioskToken: String? = null,
)
