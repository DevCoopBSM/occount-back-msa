package devcoop.occount.member.application.output

import devcoop.occount.member.application.kioskqr.KioskQrSession
import java.time.Instant

interface KioskQrSessionRepository {
    fun save(session: KioskQrSession): KioskQrSession
    fun findBySessionId(sessionId: String): KioskQrSession?

    /** 승인 대기 중이고 만료되지 않은 세션만 승인 처리한다. 동시 승인 중 하나만 true를 받는다. */
    fun approveIfPending(sessionId: String, userId: Long, now: Instant): Boolean

    /** 승인된 세션을 소모(삭제)한다. 동시 조회 중 하나만 true를 받아 토큰이 한 번만 발급된다. */
    fun consumeIfApproved(sessionId: String): Boolean

    fun deleteBySessionId(sessionId: String)
    fun deleteExpiredBefore(threshold: Instant)
}
