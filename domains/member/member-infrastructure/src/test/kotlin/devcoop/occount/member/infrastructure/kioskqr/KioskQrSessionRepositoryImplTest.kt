package devcoop.occount.member.infrastructure.kioskqr

import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@DataJpaTest
@DisplayName("키오스크 QR 세션 저장소 JPA 테스트")
class KioskQrSessionRepositoryImplTest @Autowired constructor(
    private val kioskQrSessionJpaRepository: KioskQrSessionJpaRepository,
    transactionManager: PlatformTransactionManager,
) {
    private val repository = KioskQrSessionRepositoryImpl(kioskQrSessionJpaRepository)
    private val transaction = TransactionTemplate(transactionManager)

    private fun issueSession(sessionId: String, now: Instant) = KioskQrSession.issue(
        sessionId = sessionId,
        kioskId = "1",
        redemptionSecretDigest = KioskQrSession.digestRedemptionSecret("fixture"),
        now = now,
    )

    @Test
    @DisplayName("대기 중 세션만 한 번 승인되고, 승인된 세션은 한 번만 소모된다")
    fun `approve and consume only once`() {
        val now = Instant.now()
        repository.save(issueSession("s1", now))

        assertTrue(repository.approveIfPending("s1", userId = 10L, now = now))
        assertFalse(repository.approveIfPending("s1", userId = 11L, now = now))

        val approved = repository.findBySessionId("s1")!!
        assertEquals(KioskQrSessionStatus.APPROVED, approved.status)
        assertEquals(10L, approved.approvedUserId)

        assertTrue(repository.consumeIfApproved("s1"))
        assertFalse(repository.consumeIfApproved("s1"))
        assertNull(repository.findBySessionId("s1"))
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("두 트랜잭션이 같은 승인 세션을 동시에 소모하면 하나만 성공한다")
    fun `only one concurrent consumer wins`() {
        val sessionId = "concurrent-consume"
        val now = Instant.now()
        transaction.executeWithoutResult {
            repository.save(issueSession(sessionId, now))
            assertTrue(repository.approveIfPending(sessionId, userId = 10L, now = now))
        }

        val ready = CyclicBarrier(2)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val contenders = List(2) {
                workers.submit<Boolean> {
                    transaction.execute {
                        assertEquals(KioskQrSessionStatus.APPROVED, repository.findBySessionId(sessionId)?.status)
                        ready.await(10, TimeUnit.SECONDS)
                        repository.consumeIfApproved(sessionId)
                    }!!
                }
            }
            val results = contenders.map { it.get(20, TimeUnit.SECONDS) }
            assertEquals(setOf(true, false), results.toSet())
            assertNull(repository.findBySessionId(sessionId))
        } finally {
            workers.shutdownNow()
            kioskQrSessionJpaRepository.deleteById(sessionId)
        }
    }

    @Test
    @DisplayName("만료된 세션은 승인되지 않고, 대기 중 세션은 소모되지 않는다")
    fun `expired session cannot be approved and pending cannot be consumed`() {
        val issuedAt = Instant.now().minusSeconds(120)
        repository.save(issueSession("s2", issuedAt))

        assertFalse(repository.approveIfPending("s2", userId = 10L, now = Instant.now()))
        assertFalse(repository.consumeIfApproved("s2"))
        assertEquals(KioskQrSessionStatus.PENDING, repository.findBySessionId("s2")!!.status)
    }

    @Test
    @DisplayName("기준 시각 이전에 만료된 세션만 정리한다")
    fun `delete expired before threshold`() {
        val now = Instant.now()
        repository.save(issueSession("old", now.minusSeconds(3600)))
        repository.save(issueSession("fresh", now))

        repository.deleteExpiredBefore(now.minusSeconds(300))

        assertNull(repository.findBySessionId("old"))
        assertEquals("fresh", repository.findBySessionId("fresh")!!.sessionId)
    }

    @Test
    @DisplayName("쓸 수 없는 세션만 지우고, 만료 직전에 승인돼 유예 중인 세션과 대기 중 세션은 남긴다")
    fun `delete if stale keeps approved session within grace`() {
        val now = Instant.now()
        val expired = now.minusSeconds(KioskQrSession.TTL_SECONDS + 1)
        repository.save(issueSession("pending-expired", expired))
        repository.save(issueSession("pending-live", now))
        repository.save(issueSession("approved-grace", expired))
        repository.save(
            issueSession("approved-old", now.minusSeconds(3600)),
        )
        assertTrue(repository.approveIfPending("approved-grace", userId = 10L, now = expired))
        assertTrue(repository.approveIfPending("approved-old", userId = 10L, now = now.minusSeconds(3600)))

        assertTrue(repository.deleteIfStale("pending-expired", now))
        assertFalse(repository.deleteIfStale("pending-live", now))
        assertFalse(repository.deleteIfStale("approved-grace", now))
        assertTrue(repository.deleteIfStale("approved-old", now))

        assertNull(repository.findBySessionId("pending-expired"))
        assertEquals(KioskQrSessionStatus.PENDING, repository.findBySessionId("pending-live")!!.status)
        assertEquals(KioskQrSessionStatus.APPROVED, repository.findBySessionId("approved-grace")!!.status)
        assertNull(repository.findBySessionId("approved-old"))
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [KioskQrSessionJpaEntity::class])
@EnableJpaRepositories(basePackageClasses = [KioskQrSessionJpaRepository::class])
class KioskQrSessionRepositoryImplTestConfig
