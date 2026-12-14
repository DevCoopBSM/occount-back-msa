package devcoop.occount.member.application.usecase.kioskqr

import devcoop.occount.member.application.exception.KioskQrInvalidKioskIdException
import devcoop.occount.member.application.exception.KioskQrSessionAlreadyApprovedException
import devcoop.occount.member.application.exception.KioskQrSessionExpiredException
import devcoop.occount.member.application.exception.KioskQrSessionNotFoundException
import devcoop.occount.member.application.exception.UserNotFoundException
import devcoop.occount.member.application.kioskqr.KioskQrSession
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import devcoop.occount.member.application.output.KioskQrSessionRepository
import devcoop.occount.member.application.output.TokenGenerator
import devcoop.occount.member.application.support.FakeKioskQrSessionRepository
import devcoop.occount.member.application.support.FakeTokenGenerator
import devcoop.occount.member.application.support.FakeUserRepository
import devcoop.occount.member.application.support.kioskQrSession
import devcoop.occount.member.application.support.userFixture
import java.time.Instant
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("키오스크 QR 로그인 유스케이스 단위 테스트")
class KioskQrSessionUseCaseTest {
    private val userRepository = FakeUserRepository(initialUsers = listOf(userFixture(id = 1L)))

    private fun poll(repository: FakeKioskQrSessionRepository) =
        PollKioskQrSessionUseCase(repository, userRepository, FakeTokenGenerator())

    private fun approve(repository: FakeKioskQrSessionRepository) =
        ApproveKioskQrSessionUseCase(repository, userRepository)

    @Test
    @DisplayName("세션 발급 시 키오스크에 묶인 60초 만료의 PENDING 세션을 만들고 오래 만료된 세션을 정리한다")
    fun `create issues pending session bound to kiosk`() {
        val stale = kioskQrSession(sessionId = "stale", expiresAt = Instant.now().minusSeconds(3600))
        val repository = FakeKioskQrSessionRepository(listOf(stale))

        val issued = CreateKioskQrSessionUseCase(repository).create(kioskId = "7")

        val saved = repository.findBySessionId(issued.sessionId)!!
        assertEquals("7", saved.kioskId)
        assertEquals(KioskQrSessionStatus.PENDING, saved.status)
        assertEquals(KioskQrSession.TTL_SECONDS, saved.expiresAt.epochSecond - saved.createdAt.epochSecond)
        assertTrue(issued.sessionId.length >= 32)
        assertEquals(32, Base64.getUrlDecoder().decode(issued.redemptionSecret).size)
        assertTrue(issued.redemptionSecret != issued.sessionId)
        assertEquals(KioskQrSession.digestRedemptionSecret(issued.redemptionSecret), saved.redemptionSecretDigest)
        assertTrue(issued.redemptionSecret != saved.redemptionSecretDigest)
        assertNull(repository.findBySessionId("stale"))
    }

    @Test
    @DisplayName("세션 ID는 매번 다르게 발급된다")
    fun `create issues unique session ids`() {
        val useCase = CreateKioskQrSessionUseCase(FakeKioskQrSessionRepository())
        val issued = (1..50).map { useCase.create("1") }
        assertEquals(50, issued.map { it.sessionId }.toSet().size)
        assertEquals(50, issued.map { it.redemptionSecret }.toSet().size)
    }

    @Test
    @DisplayName("승인 전이면 PENDING을 돌려주고 토큰은 없다")
    fun `poll returns pending`() {
        val repository = FakeKioskQrSessionRepository(listOf(kioskQrSession()))

        val result = poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.PENDING, result.status)
        assertNull(result.kioskToken)
    }

    @Test
    @DisplayName("다른 키오스크가 조회하면 404로 처리한다")
    fun `poll from another kiosk is not found`() {
        val repository = FakeKioskQrSessionRepository(listOf(kioskQrSession(kioskId = "1")))

        assertFailsWith<KioskQrSessionNotFoundException> {
            poll(repository).poll(kioskId = "2", sessionId = "session-1", redemptionSecret = "fixture-secret")
        }
    }

    @Test
    @DisplayName("승인된 세션은 키오스크 토큰을 한 번만 내려주고 이후 조회는 404다")
    fun `poll returns kiosk token once after approval`() {
        val repository = FakeKioskQrSessionRepository(listOf(kioskQrSession()))
        approve(repository).approve(userId = 1L, sessionId = "session-1")

        val first = poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.APPROVED, first.status)
        assertEquals("kiosk-1-ROLE_USER", first.kioskToken)
        assertFailsWith<KioskQrSessionNotFoundException> {
            poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")
        }
    }

    @Test
    @DisplayName("만료된 세션은 EXPIRED를 돌려주고 삭제한다")
    fun `poll returns expired and deletes session`() {
        val repository = FakeKioskQrSessionRepository(
            listOf(kioskQrSession(expiresAt = Instant.now().minusSeconds(1))),
        )

        val result = poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.EXPIRED, result.status)
        assertNull(repository.findBySessionId("session-1"))
    }

    @Test
    @DisplayName("만료 직전에 승인된 세션은 유예 시간 안에 토큰을 받을 수 있다")
    fun `approved session is redeemable within grace period`() {
        val repository = FakeKioskQrSessionRepository(
            listOf(
                kioskQrSession(
                    status = KioskQrSessionStatus.APPROVED,
                    approvedUserId = 1L,
                    expiresAt = Instant.now().minusSeconds(5),
                ),
            ),
        )

        val result = poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.APPROVED, result.status)
    }

    @Test
    @DisplayName("유예 시간까지 지난 승인 세션은 EXPIRED다")
    fun `approved session past grace period is expired`() {
        val repository = FakeKioskQrSessionRepository(
            listOf(
                kioskQrSession(
                    status = KioskQrSessionStatus.APPROVED,
                    approvedUserId = 1L,
                    expiresAt = Instant.now().minusSeconds(KioskQrSession.APPROVED_REDEEM_GRACE_SECONDS + 5),
                ),
            ),
        )

        val result = poll(repository).poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.EXPIRED, result.status)
        assertNull(result.kioskToken)
    }

    @Test
    @DisplayName("없는 세션을 승인하면 404 예외")
    fun `approve unknown session`() {
        assertFailsWith<KioskQrSessionNotFoundException> {
            approve(FakeKioskQrSessionRepository()).approve(userId = 1L, sessionId = "nope")
        }
    }

    @Test
    @DisplayName("이미 승인된 세션을 다시 승인하면 409 예외")
    fun `approve twice`() {
        val repository = FakeKioskQrSessionRepository(listOf(kioskQrSession()))
        approve(repository).approve(userId = 1L, sessionId = "session-1")

        assertFailsWith<KioskQrSessionAlreadyApprovedException> {
            approve(repository).approve(userId = 1L, sessionId = "session-1")
        }
    }

    @Test
    @DisplayName("만료된 세션을 승인하면 409 예외")
    fun `approve expired session`() {
        val repository = FakeKioskQrSessionRepository(
            listOf(kioskQrSession(expiresAt = Instant.now().minusSeconds(1))),
        )

        assertFailsWith<KioskQrSessionExpiredException> {
            approve(repository).approve(userId = 1L, sessionId = "session-1")
        }
    }

    @Test
    @DisplayName("존재하지 않는 회원이면 승인하지 않는다")
    fun `approve with unknown user`() {
        val repository = FakeKioskQrSessionRepository(listOf(kioskQrSession()))

        assertFailsWith<UserNotFoundException> {
            approve(repository).approve(userId = 99L, sessionId = "session-1")
        }
        assertEquals(KioskQrSessionStatus.PENDING, repository.findBySessionId("session-1")!!.status)
    }

    @Test
    @DisplayName("비어 있거나 64자를 넘는 키오스크 ID로는 세션을 발급하지 않는다")
    fun `create rejects invalid kiosk id`() {
        val repository = FakeKioskQrSessionRepository()
        val useCase = CreateKioskQrSessionUseCase(repository)

        assertFailsWith<KioskQrInvalidKioskIdException> { useCase.create("") }
        assertFailsWith<KioskQrInvalidKioskIdException> { useCase.create("   ") }
        assertFailsWith<KioskQrInvalidKioskIdException> { useCase.create("k".repeat(65)) }
        assertTrue(repository.all().isEmpty())

        useCase.create("k".repeat(64))
        assertEquals(1, repository.all().size)
    }

    @Test
    @DisplayName("만료로 판단한 직후 승인이 끼어들면 세션을 지우지 않고 토큰을 내려준다")
    fun `poll does not delete session approved right after expiry check`() {
        val expiresAt = Instant.now().minusMillis(1)
        val store = FakeKioskQrSessionRepository(
            listOf(kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L, expiresAt = expiresAt)),
        )
        // 조회 시점에는 아직 승인 전(만료된 PENDING)으로 보였던 상황을 재현한다.
        var firstRead = true
        val repository = object : KioskQrSessionRepository by store {
            override fun findBySessionId(sessionId: String): KioskQrSession? {
                if (firstRead) {
                    firstRead = false
                    return kioskQrSession(expiresAt = expiresAt)
                }
                return store.findBySessionId(sessionId)
            }
        }

        val result = PollKioskQrSessionUseCase(repository, userRepository, FakeTokenGenerator())
            .poll(kioskId = "1", sessionId = "session-1", redemptionSecret = "fixture-secret")

        assertEquals(KioskQrSessionStatus.APPROVED, result.status)
        assertTrue(result.kioskToken != null)
        assertNull(store.findBySessionId("session-1"))
    }

    @Test
    fun `wrong secret cannot observe or mutate any session state`() {
        for (session in listOf(
            kioskQrSession(),
            kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L),
            kioskQrSession(expiresAt = Instant.now().minusSeconds(1)),
        )) {
            val store = FakeKioskQrSessionRepository(listOf(session))
            for (wrong in listOf("", session.sessionId, session.redemptionSecretDigest)) {
                assertFailsWith<KioskQrSessionNotFoundException> {
                    poll(store).poll(session.kioskId, session.sessionId, wrong)
                }
                assertEquals(session, store.findBySessionId(session.sessionId))
            }
        }
    }

    @Test
    fun `lookup and signing failures leave approval available for retry`() {
        val approved = kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L)
        val store = FakeKioskQrSessionRepository(listOf(approved))
        val failingSigner = object : TokenGenerator by FakeTokenGenerator() {
            override fun createKioskToken(userId: Long, role: String): String = error("signing unavailable")
        }
        assertFailsWith<UserNotFoundException> {
            PollKioskQrSessionUseCase(store, FakeUserRepository(), failingSigner).poll("1", "session-1", "fixture-secret")
        }
        assertEquals(approved, store.findBySessionId("session-1"))
        assertFailsWith<IllegalStateException> {
            PollKioskQrSessionUseCase(store, userRepository, failingSigner).poll("1", "session-1", "fixture-secret")
        }
        assertEquals(approved, store.findBySessionId("session-1"))
        assertEquals("kiosk-1-ROLE_USER", poll(store).poll("1", "session-1", "fixture-secret").kioskToken)
    }

    @Test
    fun `losing consume discards prepared token`() {
        val store = FakeKioskQrSessionRepository(listOf(kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L)))
        val calls = mutableListOf<String>()
        val repository = object : KioskQrSessionRepository by store {
            override fun consumeIfApproved(sessionId: String): Boolean {
                calls += "consume"
                return false
            }
        }
        val signer = object : TokenGenerator by FakeTokenGenerator() {
            override fun createKioskToken(userId: Long, role: String): String {
                calls += "sign"
                return "discarded-token"
            }
        }
        assertFailsWith<KioskQrSessionNotFoundException> {
            PollKioskQrSessionUseCase(repository, userRepository, signer).poll("1", "session-1", "fixture-secret")
        }
        assertEquals(listOf("sign", "consume"), calls)
    }
}
