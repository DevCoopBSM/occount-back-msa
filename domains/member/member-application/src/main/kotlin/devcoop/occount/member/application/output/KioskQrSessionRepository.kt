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

    /**
     * 더 이상 쓸 수 없는 세션만 삭제한다: 승인 대기로 만료됐거나, 승인 후 유예까지 지난 세션.
     * 조회와 승인이 동시에 일어나도 방금 승인된 세션은 지우지 않는다. 삭제했으면 true.
     */
    fun deleteIfStale(sessionId: String, now: Instant): Boolean
    fun deleteExpiredBefore(threshold: Instant)
}
