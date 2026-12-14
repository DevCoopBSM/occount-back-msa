package devcoop.occount.member.application.usecase.kioskqr

import devcoop.occount.member.application.exception.KioskQrSessionAlreadyApprovedException
import devcoop.occount.member.application.exception.KioskQrSessionExpiredException
import devcoop.occount.member.application.exception.KioskQrSessionNotFoundException
import devcoop.occount.member.application.exception.UserNotFoundException
import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.output.KioskQrSessionRepository
import devcoop.occount.member.application.output.UserRepository
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * 키오스크 QR 로그인 3단계: 폰 웹에서 로그인한 회원이 키오스크 세션을 승인한다.
 * 승인은 조건부 update 한 번이라 트랜잭션을 두지 않으며, 동시 승인 중 하나만 성공한다.
 */
@Service
class ApproveKioskQrSessionUseCase(
    private val kioskQrSessionRepository: KioskQrSessionRepository,
    private val userRepository: UserRepository,
) {
    fun approve(userId: Long, sessionId: String) {
        val session = kioskQrSessionRepository.findBySessionId(sessionId)
            ?: throw KioskQrSessionNotFoundException()
        val now = Instant.now()
        rejectIfNotApprovable(session, now)

        userRepository.findById(userId) ?: throw UserNotFoundException()

        if (!kioskQrSessionRepository.approveIfPending(sessionId, userId, now)) {
            // 조회 이후 다른 승인/만료/소모가 끼어든 경우: 최신 상태 기준으로 사유를 돌려준다.
            val latest = kioskQrSessionRepository.findBySessionId(sessionId)
                ?: throw KioskQrSessionNotFoundException()
            rejectIfNotApprovable(latest, Instant.now())
            throw KioskQrSessionAlreadyApprovedException()
        }
    }

    private fun rejectIfNotApprovable(session: KioskQrSession, now: Instant) {
        if (session.isApproved()) {
            throw KioskQrSessionAlreadyApprovedException()
        }
        if (session.isExpired(now)) {
            throw KioskQrSessionExpiredException()
        }
    }
}
