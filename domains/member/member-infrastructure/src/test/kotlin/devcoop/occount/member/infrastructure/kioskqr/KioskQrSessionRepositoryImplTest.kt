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
import java.time.Instant

@DataJpaTest
@DisplayName("키오스크 QR 세션 저장소 JPA 테스트")
class KioskQrSessionRepositoryImplTest @Autowired constructor(
    kioskQrSessionJpaRepository: KioskQrSessionJpaRepository,
) {
    private val repository = KioskQrSessionRepositoryImpl(kioskQrSessionJpaRepository)

    @Test
    @DisplayName("대기 중 세션만 한 번 승인되고, 승인된 세션은 한 번만 소모된다")
    fun `approve and consume only once`() {
        val now = Instant.now()
        repository.save(KioskQrSession.issue(sessionId = "s1", kioskId = "1", now = now))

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
    @DisplayName("만료된 세션은 승인되지 않고, 대기 중 세션은 소모되지 않는다")
    fun `expired session cannot be approved and pending cannot be consumed`() {
        val issuedAt = Instant.now().minusSeconds(120)
        repository.save(KioskQrSession.issue(sessionId = "s2", kioskId = "1", now = issuedAt))

        assertFalse(repository.approveIfPending("s2", userId = 10L, now = Instant.now()))
        assertFalse(repository.consumeIfApproved("s2"))
        assertEquals(KioskQrSessionStatus.PENDING, repository.findBySessionId("s2")!!.status)
    }

    @Test
    @DisplayName("기준 시각 이전에 만료된 세션만 정리한다")
    fun `delete expired before threshold`() {
        val now = Instant.now()
        repository.save(KioskQrSession.issue(sessionId = "old", kioskId = "1", now = now.minusSeconds(3600)))
        repository.save(KioskQrSession.issue(sessionId = "fresh", kioskId = "1", now = now))

        repository.deleteExpiredBefore(now.minusSeconds(300))

        assertNull(repository.findBySessionId("old"))
        assertEquals("fresh", repository.findBySessionId("fresh")!!.sessionId)
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [KioskQrSessionJpaEntity::class])
@EnableJpaRepositories(basePackageClasses = [KioskQrSessionJpaRepository::class])
class KioskQrSessionRepositoryImplTestConfig
