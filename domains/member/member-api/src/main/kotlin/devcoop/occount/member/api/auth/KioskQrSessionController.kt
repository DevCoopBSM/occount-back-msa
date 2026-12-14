package devcoop.occount.member.api.auth

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.member.api.auth.dto.KioskQrSessionResponse
import devcoop.occount.member.api.auth.dto.KioskQrSessionStatusResponse
import devcoop.occount.member.application.usecase.kioskqr.ApproveKioskQrSessionUseCase
import devcoop.occount.member.application.usecase.kioskqr.CreateKioskQrSessionUseCase
import devcoop.occount.member.application.usecase.kioskqr.PollKioskQrSessionUseCase
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.util.UriComponentsBuilder

/**
 * 키오스크 QR 로그인. 키오스크가 세션을 발급·조회하고, 학생은 폰 웹에서 승인한다.
 * 승인 시 키오스크가 받는 토큰은 POST /auth/kiosk/login 과 같은 KIOSK_TOKEN 이다.
 */
@RestController
@RequestMapping("/auth/kiosk/qr-sessions")
class KioskQrSessionController(
    private val createKioskQrSessionUseCase: CreateKioskQrSessionUseCase,
    private val pollKioskQrSessionUseCase: PollKioskQrSessionUseCase,
    private val approveKioskQrSessionUseCase: ApproveKioskQrSessionUseCase,
    @Value("\${app.kiosk-qr.login-url}") private val kioskQrLoginUrl: String,
) {
    @PostMapping
    fun create(@RequestHeader(AuthHeaders.KIOSK_ID) kioskId: String): ResponseEntity<KioskQrSessionResponse> {
        val issued = createKioskQrSessionUseCase.create(kioskId)
        val response = KioskQrSessionResponse(
            sessionId = issued.sessionId,
            redemptionSecret = issued.redemptionSecret,
            qrUrl = UriComponentsBuilder.fromUriString(kioskQrLoginUrl)
                .queryParam("session", issued.sessionId)
                .build()
                .toUriString(),
            expiresAt = issued.expiresAt,
        )
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(response)
    }

    @GetMapping("/{sessionId}")
    fun poll(
        @RequestHeader(AuthHeaders.KIOSK_ID) kioskId: String,
        @RequestHeader(AuthHeaders.KIOSK_REDEMPTION_SECRET) redemptionSecret: String,
        @PathVariable sessionId: String,
    ): ResponseEntity<KioskQrSessionStatusResponse> {
        val result = pollKioskQrSessionUseCase.poll(kioskId, sessionId, redemptionSecret)
        val response = ResponseEntity.ok().cacheControl(CacheControl.noStore())
        result.kioskToken?.let { response.header(HttpHeaders.AUTHORIZATION, "Bearer $it") }
        return response.body(KioskQrSessionStatusResponse(status = result.status))
    }

    @PostMapping("/{sessionId}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun approve(@AuthUser principal: AuthPrincipal, @PathVariable sessionId: String) {
        approveKioskQrSessionUseCase.approve(principal.userId, sessionId)
    }
}
