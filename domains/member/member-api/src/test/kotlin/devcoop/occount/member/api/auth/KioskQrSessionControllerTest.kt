package devcoop.occount.member.api.auth

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.member.api.support.FakeKioskQrSessionRepository
import devcoop.occount.member.api.support.FakeTokenGenerator
import devcoop.occount.member.api.support.FakeUserRepository
import devcoop.occount.member.api.support.kioskQrSession
import devcoop.occount.member.api.support.mockMvc
import devcoop.occount.member.api.support.userFixture
import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import devcoop.occount.member.application.usecase.kioskqr.ApproveKioskQrSessionUseCase
import devcoop.occount.member.application.usecase.kioskqr.CreateKioskQrSessionUseCase
import devcoop.occount.member.application.usecase.kioskqr.PollKioskQrSessionUseCase
import org.hamcrest.Matchers.matchesPattern
import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import kotlin.test.assertEquals

@DisplayName("KioskQrSessionController 웹 테스트")
class KioskQrSessionControllerTest {
    private val repository = FakeKioskQrSessionRepository()
    private val userRepository = FakeUserRepository(initialUsers = listOf(userFixture(id = 1L)))
    private val mockMvc = mockMvc(
        KioskQrSessionController(
            createKioskQrSessionUseCase = CreateKioskQrSessionUseCase(repository),
            pollKioskQrSessionUseCase = PollKioskQrSessionUseCase(repository, userRepository, FakeTokenGenerator()),
            approveKioskQrSessionUseCase = ApproveKioskQrSessionUseCase(repository, userRepository),
            kioskQrLoginUrl = "https://occount.test/kiosk-login",
        ),
    )

    @Test
    @DisplayName("세션 발급은 201과 session_id, qr_url, ISO-8601 expires_at을 돌려준다")
    fun `create returns session info`() {
        val result = mockMvc.perform(post("/auth/kiosk/qr-sessions").header(AuthHeaders.KIOSK_ID, "1"))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.session_id").isString)
            .andExpect(jsonPath("$.redemption_secret", matchesPattern("[A-Za-z0-9_-]{43}")))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.expires_at", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
            .andReturn()

        val body = result.response.contentAsString
        val id = JsonPath.read<String>(body, "$.session_id")
        val secret = JsonPath.read<String>(body, "$.redemption_secret")
        assertEquals("https://occount.test/kiosk-login?session=$id", JsonPath.read<String>(body, "$.qr_url"))
        mockMvc.perform(get("/auth/kiosk/qr-sessions/$id").header(AuthHeaders.KIOSK_ID, "1")
            .header(AuthHeaders.KIOSK_REDEMPTION_SECRET, secret))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.redemption_secret").doesNotExist())

        assertEquals("1", repository.all().single().kioskId)
    }

    @Test
    @DisplayName("X-Kiosk-Id 헤더 없이 발급하면 400")
    fun `create without kiosk id`() {
        mockMvc.perform(post("/auth/kiosk/qr-sessions")).andExpect(status().isBadRequest)
    }

    @Test
    @DisplayName("X-Kiosk-Id가 비어 있거나 64자를 넘으면 400")
    fun `create with invalid kiosk id`() {
        mockMvc.perform(post("/auth/kiosk/qr-sessions").header(AuthHeaders.KIOSK_ID, " "))
            .andExpect(status().isBadRequest)
        mockMvc.perform(post("/auth/kiosk/qr-sessions").header(AuthHeaders.KIOSK_ID, "k".repeat(65)))
            .andExpect(status().isBadRequest)
    }

    @Test
    @DisplayName("승인 전 조회는 PENDING이고 Authorization 헤더가 없다")
    fun `poll pending`() {
        repository.save(kioskQrSession())

        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "1").header(AuthHeaders.KIOSK_REDEMPTION_SECRET, "fixture-secret"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
    }

    @Test
    fun `missing or incorrect secret cannot read an approved session`() {
        repository.save(kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L))
        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "1"))
            .andExpect(status().isBadRequest)
            .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "1")
            .header(AuthHeaders.KIOSK_REDEMPTION_SECRET, "wrong"))
            .andExpect(status().isNotFound)
            .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
        assertEquals(KioskQrSessionStatus.APPROVED, repository.all().single().status)
    }

    @Test
    @DisplayName("다른 키오스크의 조회는 404")
    fun `poll from another kiosk`() {
        repository.save(kioskQrSession(kioskId = "1"))

        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "2").header(AuthHeaders.KIOSK_REDEMPTION_SECRET, "fixture-secret"))
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("폰에서 승인하면 204, 키오스크 조회는 APPROVED와 Bearer 토큰 헤더, 다음 조회는 404")
    fun `approve then poll`() {
        repository.save(kioskQrSession())

        mockMvc.perform(
            post("/auth/kiosk/qr-sessions/session-1/approve").header(AuthHeaders.AUTHENTICATED_USER_ID, "1"),
        ).andExpect(status().isNoContent)

        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "1").header(AuthHeaders.KIOSK_REDEMPTION_SECRET, "fixture-secret"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(header().string(HttpHeaders.AUTHORIZATION, "Bearer kiosk-1-ROLE_USER"))

        mockMvc.perform(get("/auth/kiosk/qr-sessions/session-1").header(AuthHeaders.KIOSK_ID, "1").header(AuthHeaders.KIOSK_REDEMPTION_SECRET, "fixture-secret"))
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("이미 승인된 세션 재승인은 409")
    fun `approve twice`() {
        repository.save(kioskQrSession(status = KioskQrSessionStatus.APPROVED, approvedUserId = 1L))

        mockMvc.perform(
            post("/auth/kiosk/qr-sessions/session-1/approve").header(AuthHeaders.AUTHENTICATED_USER_ID, "1"),
        ).andExpect(status().isConflict)
    }

    @Test
    @DisplayName("만료된 세션 승인은 409, 없는 세션 승인은 404")
    fun `approve expired or unknown`() {
        repository.save(kioskQrSession(expiresAt = Instant.now().minusSeconds(1)))

        mockMvc.perform(
            post("/auth/kiosk/qr-sessions/session-1/approve").header(AuthHeaders.AUTHENTICATED_USER_ID, "1"),
        ).andExpect(status().isConflict)
        mockMvc.perform(
            post("/auth/kiosk/qr-sessions/unknown/approve").header(AuthHeaders.AUTHENTICATED_USER_ID, "1"),
        ).andExpect(status().isNotFound)
    }
}
