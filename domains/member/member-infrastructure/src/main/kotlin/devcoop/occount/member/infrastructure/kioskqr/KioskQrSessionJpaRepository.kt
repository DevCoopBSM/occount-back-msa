package devcoop.occount.member.infrastructure.kioskqr

import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface KioskQrSessionJpaRepository : JpaRepository<KioskQrSessionJpaEntity, String> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(
        """
            UPDATE KioskQrSessionJpaEntity s
               SET s.status = :approved, s.approvedUserId = :userId
             WHERE s.sessionId = :sessionId
               AND s.status = :pending
               AND s.expiresAt >= :now
        """,
    )
    fun approveIfPending(
        @Param("sessionId") sessionId: String,
        @Param("userId") userId: Long,
        @Param("now") now: Instant,
        @Param("pending") pending: KioskQrSessionStatus,
        @Param("approved") approved: KioskQrSessionStatus,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("DELETE FROM KioskQrSessionJpaEntity s WHERE s.sessionId = :sessionId AND s.status = :approved")
    fun deleteIfApproved(
        @Param("sessionId") sessionId: String,
        @Param("approved") approved: KioskQrSessionStatus,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(
        """
            DELETE FROM KioskQrSessionJpaEntity s
             WHERE s.sessionId = :sessionId
               AND ((s.status = :pending AND s.expiresAt < :now)
                 OR (s.status = :approved AND s.expiresAt < :approvedExpiredBefore))
        """,
    )
    fun deleteIfStale(
        @Param("sessionId") sessionId: String,
        @Param("now") now: Instant,
        @Param("approvedExpiredBefore") approvedExpiredBefore: Instant,
        @Param("pending") pending: KioskQrSessionStatus,
        @Param("approved") approved: KioskQrSessionStatus,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("DELETE FROM KioskQrSessionJpaEntity s WHERE s.expiresAt < :threshold")
    fun deleteExpiredBefore(@Param("threshold") threshold: Instant): Int
}
